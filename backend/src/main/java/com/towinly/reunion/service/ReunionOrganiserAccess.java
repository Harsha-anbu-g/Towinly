package com.towinly.reunion.service;

import com.towinly.block.repository.UserBlockRepository;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.ReunionStep;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.persistence.AdvisoryLocking;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.reunion.repository.ReunionRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.UUID;

/**
 * Who may plan a reunion for an elder right now: an active family member or a fully
 * trusted helper, with no block between the two. Asked on every organiser action, and
 * again the moment a block, an ended friendship or an unlinking could change the answer.
 */
@Component
@RequiredArgsConstructor
public class ReunionOrganiserAccess {

    private static final List<ReunionStep> BEFORE_THE_DAY = List.of(ReunionStep.FINDING, ReunionStep.PLAN);

    private final ReunionRepository reunionRepository;
    private final ConnectionRepository connectionRepository;
    private final FamilyLinkRepository familyLinkRepository;
    private final UserBlockRepository blockRepository;

    public boolean mayOrganise(UUID elderId, UUID personId) {
        if (blockRepository.existsBetween(elderId, personId)) return false;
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
        if (!mayOrganise(a, b)) reunionRepository.releaseOrganiser(a, b, ReunionStep.ORGANISER, BEFORE_THE_DAY);
        if (!mayOrganise(b, a)) reunionRepository.releaseOrganiser(b, a, ReunionStep.ORGANISER, BEFORE_THE_DAY);
    }

    @Transactional
    public void releaseEverywhere(UUID personId) {
        reunionRepository.releaseOrganiserEverywhere(personId, ReunionStep.ORGANISER, BEFORE_THE_DAY);
    }
}
