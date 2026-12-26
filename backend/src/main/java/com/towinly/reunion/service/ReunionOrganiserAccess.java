package com.towinly.reunion.service;

import com.towinly.block.repository.UserBlockRepository;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.ReunionStep;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.persistence.AdvisoryLocking;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.notification.service.ExpoPushService;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.reunion.entity.Reunion;
import com.towinly.reunion.repository.ReunionRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Who may plan a reunion for an elder right now: an active family member or a fully
 * trusted helper who is not suspended, with no block between the two. Asked on every organiser action, and
 * again the moment a block, an ended friendship or an unlinking could change the answer.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ReunionOrganiserAccess {

    private static final List<ReunionStep> BEFORE_THE_DAY = List.of(ReunionStep.FINDING, ReunionStep.PLAN);

    private final ReunionRepository reunionRepository;
    private final ConnectionRepository connectionRepository;
    private final FamilyLinkRepository familyLinkRepository;
    private final UserBlockRepository blockRepository;
    private final UserRepository userRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final ExpoPushService expoPushService;

    public boolean mayOrganise(UUID elderId, UUID personId) {
        if (blockRepository.existsBetween(elderId, personId) || isSuspended(personId)) return false;
        boolean family = familyLinkRepository.findByElderIdAndFamilyUserId(elderId, personId)
                .filter(l -> l.getStatus() == FamilyLinkStatus.ACTIVE)
                .isPresent();
        return family || connectionRepository.findAllBetweenUsers(elderId, personId).stream()
                .filter(c -> ConnectionType.earnsTrust(c.getType()))
                .filter(c -> c.getStatus() == ConnectionStatus.ACTIVE || c.getStatus() == ConnectionStatus.PAUSED)
                .anyMatch(c -> c.getCurrentTrustLevel() == TrustLevel.TRUSTED);
    }

    /**
     * Choosing an organiser, blocking, ending a friendship, unlinking and deleting an account
     * wait for each other when they touch the same person, so none misses the other. Call it
     * first in the transaction: the fixed order only prevents a deadlock when no row is held yet.
     */
    public void holdPeople(Collection<UUID> people) {
        people.stream().map(id -> AdvisoryLocking.key("person", id)).distinct().sorted()
                .forEach(reunionRepository::lockUntilCommit);
    }

    /** Hands open plans back to "Who plans", in both directions, when the pair no longer qualifies. Hold both people first. */
    @Transactional
    public void releaseIfNoLongerAllowed(UUID a, UUID b) {
        if (!mayOrganise(a, b)) release(a, b);
        if (!mayOrganise(b, a)) release(b, a);
    }

    @Transactional
    public void releaseEverywhere(UUID personId) {
        List<Reunion> left = reunionRepository.findOrganisedForUpdate(personId, BEFORE_THE_DAY);
        reunionRepository.releaseOrganiserEverywhere(personId, ReunionStep.ORGANISER, BEFORE_THE_DAY);
        left.forEach(r -> tellElder(r, r.getOrganiser()));
    }

    /** Silent when the elder did it, and when a block stands between the two: nobody is told of a block. */
    void tellElder(Reunion r, User leaving) {
        UUID elderId = r.getElder().getId();
        if (isAskedBy(elderId) || blockRepository.existsBetween(elderId, leaving.getId())) return;
        String name = DisplayNameResolver.resolve(elderProfileRepository, helperProfileRepository, leaving);
        try {
            expoPushService.sendToUser(elderId, "Your organiser stepped down",
                    name + " can no longer plan the reunion. Please choose someone else.",
                    Map.of("type", "reunion", "reunionId", r.getId().toString()));
        } catch (RuntimeException e) {
            log.warn("Reunion push to {} failed: {}", elderId, e.getMessage());
        }
    }

    private void release(UUID elderId, UUID organiserId) {
        List<Reunion> left = reunionRepository.findOrganisedForUpdate(elderId, organiserId, BEFORE_THE_DAY);
        reunionRepository.releaseOrganiser(elderId, organiserId, ReunionStep.ORGANISER, BEFORE_THE_DAY);
        left.forEach(r -> tellElder(r, r.getOrganiser()));
    }

    private boolean isSuspended(UUID personId) {
        return userRepository.findById(personId).filter(u -> Boolean.FALSE.equals(u.getIsActive())).isPresent();
    }

    private static boolean isAskedBy(UUID personId) {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        return auth != null && personId.toString().equals(auth.getName());
    }
}
