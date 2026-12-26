package com.towinly.family.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.common.service.MemberDay;
import com.towinly.common.service.S3Service;
import com.towinly.common.service.TrustScoreService;
import com.towinly.connection.entity.Connection;
import com.towinly.block.service.BlockService;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.family.dto.FamilyJourneyResponse;
import com.towinly.family.dto.FamilyJourneyResponse.ElderJourney;
import com.towinly.family.dto.FamilyJourneyResponse.SharedHelper;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.streak.repository.UserStreakRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Step 2: read-only composition of the parent's trust journey for linked
 * family. Locked rules (2026-07-18 plan):
 *  - a connection appears iff status ACTIVE and shared_with_family — private
 *    friendships are entirely absent, never greyed or counted;
 *  - a parent the caller has blocked (in either direction) is absent entirely;
 *    a block hides the two people it stands between and nobody else, so a helper
 *    the caller blocked STAYS on the card: this payload is the family's oversight
 *    of the parent's home, never a contact list, and a helper who blocks the
 *    daughter must not be able to switch off her view of who is in that home;
 *  - no phone/email/social details ever cross to family;
 *  - check-in + open-needs are elder-level (like SOS) and ignore share switches;
 *  - PENDING/REVOKED family links contribute nothing.
 */
@Service
@RequiredArgsConstructor
public class FamilyJourneyService {

    private final FamilyLinkRepository familyLinkRepository;
    private final ConnectionRepository connectionRepository;
    private final UserStreakRepository streakRepository;
    private final NeedRepository needRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final S3Service s3Service;
    private final BlockService blockService;

    @Transactional(readOnly = true)
    public FamilyJourneyResponse getJourney(UUID callerId) {
        // A parent this caller and their family member have blocked each other from
        // drops out whole: name, photo, check-in, open requests and helper roster all
        // go, because those two are the pair the block stands between. Asked once for
        // the whole page, never once per row. Nothing else is subtracted here.
        Set<UUID> hidden = blockService.hiddenFor(callerId);
        List<User> elders = familyLinkRepository
                .findByFamilyUserIdAndStatus(callerId, FamilyLinkStatus.ACTIVE).stream()
                .map(FamilyLink::getElder)
                .filter(elder -> !hidden.contains(elder.getId()))
                .toList();
        // Deliberately not block-filtered. A helper who blocks the family member is
        // still in the parent's home, and dropping them here printed a false
        // "nothing shared" on the very screen the family watches over that home with.
        // Cutting contact between those two is right; cutting this view is not.
        Map<UUID, List<Connection>> shared = new HashMap<>();
        elders.forEach(elder -> shared.put(elder.getId(), connectionRepository
                .findByUserAndStatus(elder.getId(), ConnectionStatus.ACTIVE).stream()
                .filter(c -> Boolean.TRUE.equals(c.getSharedWithFamily()))
                .toList()));
        Faces faces = facesOf(Stream.concat(elders.stream(), elders.stream()
                .flatMap(elder -> shared.get(elder.getId()).stream().map(c -> c.getOtherUser(elder.getId()))))
                .toList());
        return FamilyJourneyResponse.builder()
                .elders(elders.stream().map(e -> toElderJourney(e, shared.get(e.getId()), faces)).toList())
                .build();
    }

    private ElderJourney toElderJourney(User elder, List<Connection> shared, Faces faces) {
        LocalDate lastCheckin = streakRepository.findByUserId(elder.getId())
                .map(s -> s.getLastCheckinDate())
                .orElse(null);
        boolean checkedInToday = lastCheckin != null && !lastCheckin.isBefore(MemberDay.today(elder));

        // The parent's OPEN help requests, read-only for family (no applicant data).
        List<FamilyJourneyResponse.OpenNeed> openNeeds = needRepository
                .findByElderIdAndStatusOrderByCreatedAtDesc(elder.getId(), NeedStatus.OPEN).stream()
                .map(n -> FamilyJourneyResponse.OpenNeed.builder()
                        .id(n.getId())
                        .title(n.getTitle())
                        .category(n.getCategory() == null ? null : n.getCategory().name())
                        .description(n.getDescription())
                        .createdAt(n.getCreatedAt())
                        .build())
                .toList();

        List<SharedHelper> sharedHelpers = shared.stream()
                .map(c -> toSharedHelper(c, elder.getId(), faces))
                .toList();

        return ElderJourney.builder()
                .elderId(elder.getId())
                .elderName(faces.names().get(elder.getId()))
                .elderPhotoUrl(faces.photoUrls().get(elder.getId()))
                .checkedInToday(checkedInToday)
                .lastCheckinDate(lastCheckin)
                .openNeedsCount(openNeeds.size())
                .openNeeds(openNeeds)
                .sharedHelpers(sharedHelpers)
                .build();
    }

    private SharedHelper toSharedHelper(Connection connection, UUID elderId, Faces faces) {
        User helper = connection.getOtherUser(elderId);
        TrustLevel level = connection.getCurrentTrustLevel();
        int score = helper.getTrustScore() == null ? 0
                : (int) Math.round(helper.getTrustScore());
        return SharedHelper.builder()
                .helperUserId(helper.getId())
                .connectionId(connection.getId())
                .helperName(faces.names().get(helper.getId()))
                .helperPhotoUrl(faces.photoUrls().get(helper.getId()))
                .trustScore(score)
                .tier(TrustScoreService.tierFor(score))
                .stageIndex(level.getValue())
                .stageLabel(stageLabel(level))
                .currentTrustLevel(level.name())
                .readyToMeet(level == TrustLevel.FIRST_MEET)
                .waitingForHelper(connection.isConfirmedByUser(elderId))
                .build();
    }

    /** The exact ladder words the elder sees (frontend TrustJourney stages). */
    private String stageLabel(TrustLevel level) {
        switch (level) {
            case MESSAGING:  return "Messaging";
            case PHONE_CALL: return "Phone Ready";
            case VIDEO_CALL: return "Video Ready";
            case VERIFIED:   return "Social Media";
            case FIRST_MEET: return "Ready to Meet";
            case TRUSTED:    return "Fully Trusted";
            case DISCOVERED:
            default:         return "Just Connected";
        }
    }

    private record Faces(Map<UUID, String> names, Map<UUID, String> photoUrls) {}

    /** Everybody's name and photo in a few queries, never one lookup per person. */
    private Faces facesOf(List<User> people) {
        if (people.isEmpty()) return new Faces(Map.of(), Map.of());
        Set<UUID> ids = people.stream().map(User::getId).collect(Collectors.toSet());
        // The elder profile is read last, so its photo wins when a person has both.
        Map<UUID, String> photos = new HashMap<>();
        Stream.of(helperProfileRepository.findProfileCardsByUserIds(ids), elderProfileRepository.findProfileCardsByUserIds(ids))
                .flatMap(List::stream)
                .filter(card -> card[2] != null)
                .forEach(card -> photos.put((UUID) card[0], (String) card[2]));
        photos.values().removeIf(String::isBlank);
        photos.replaceAll((id, photo) -> s3Service.presignedUrl(photo));
        return new Faces(DisplayNameResolver.resolveAll(elderProfileRepository, helperProfileRepository, people), photos);
    }
}
