package com.towinly.common.service;

import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.profile.entity.ElderProfile;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.review.repository.ReviewRepository;
import com.towinly.trust.dto.TrustScoreBreakdownResponse;
import com.towinly.trust.dto.TrustScoreBreakdownResponse.*;
import jakarta.persistence.EntityManager;
import jakarta.persistence.LockModeType;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Trust score v3 — per-customer model.
 *
 * Every active customer relationship is worth up to 15 whole points:
 *   • Rooting  0–7  — one point per trust stage reached with that customer.
 *   • Review   0–5  — one point per star the customer gives you (latest review).
 *   • Helpers/BOTH/FAMILY: Profile 0–3 (three groups), counted for every customer.
 *   • Elders: Profile 0–2 (two groups) + Family 0–1 (flat point once any family
 *     member is linked), both counted for every customer.
 *
 * Total trust score = the sum across all customers.
 *
 * Rule 4 (2026-11-15): a relationship counts only once the elder has ended a help
 * between the two people. Its rooting points come from the step banked at that
 * moment (Connection.bankedTrustLevel), not the live step; before the first
 * finished help the relationship adds nothing, profile and family points included.
 * A member's own profile and family points still count once.
 */
@Service
@RequiredArgsConstructor
public class TrustScoreService {

    public static final int ROOTING_MAX  = 7;
    public static final int REVIEW_MAX   = 5;
    /** Helpers, BOTH and FAMILY roles keep the original three profile groups. */
    public static final int PROFILE_MAX  = 3;
    /** Elders: profile shrinks to two groups; family connected is the third point. */
    public static final int PROFILE_MAX_ELDER = 2;
    /** Elders: one flat point once any family member is linked — never more. */
    public static final int FAMILY_POINT = 1;
    public static final int CUSTOMER_MAX = ROOTING_MAX + REVIEW_MAX + PROFILE_MAX; // 15 both ways
    /** The scoring rule a stored score was computed under. 4 = a friendship counts once a help is finished. */
    public static final int CURRENT_VERSION = 4;

    private final UserRepository userRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final ReviewRepository reviewRepository;
    private final ConnectionRepository connectionRepository;
    private final S3Service s3Service;
    private final FamilyLinkRepository familyLinkRepository;
    private final BlockService blockService;
    private final EntityManager entityManager;

    /**
     * Holds the person's row until the save is final, so two changes to one score wait for each
     * other. Call it last in the transaction, and recalculateAll for more than one person.
     */
    @Transactional
    public void recalculate(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
        entityManager.flush();
        entityManager.refresh(user, LockModeType.PESSIMISTIC_WRITE);

        int profilePoints = calculateProfilePoints(user);
        int familyPoints  = familyPoints(user);
        List<Connection> friendships = activeFriendships(userId);
        Map<UUID, Integer> reviewByCustomer = latestRatingByReviewer(userId);

        // Profile + family always count once so new users get immediate feedback.
        int total = profilePoints + familyPoints;
        for (Connection c : friendships) {
            // No finished help between the two yet: the friendship adds nothing.
            if (!counts(c)) continue;
            UUID customerId = c.getOtherUser(userId).getId();
            int rooting = rootingPoints(c.getBankedTrustLevel());
            int review  = Math.min(reviewByCustomer.getOrDefault(customerId, 0), REVIEW_MAX);
            total += rooting + review + profilePoints + familyPoints;
        }

        user.setTrustScore((double) total);
        user.setTrustScoreVersion(CURRENT_VERSION);
        userRepository.save(user);
    }

    /** Always in the same order, so two people's scores can be refreshed at once without waiting for each other. */
    @Transactional
    public void recalculateAll(UUID... userIds) {
        Arrays.stream(userIds).distinct().sorted().forEach(this::recalculate);
    }

    /** Read just the profile checklist without loading friendships or reviews. */
    @Transactional(readOnly = true)
    public List<ProfileGroup> getProfileGroups(UUID userId) {
        return buildProfileGroups(userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId)));
    }

    @Transactional(readOnly = true)
    public TrustScoreBreakdownResponse getMyScoreBreakdown(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));

        List<ProfileGroup> profileGroups = buildProfileGroups(user);
        int profilePoints = completedGroups(profileGroups);
        Map<UUID, Integer> reviewByCustomer = latestRatingByReviewer(userId);

        int familyPoints = familyPoints(user);
        int profileMax   = profileMaxFor(user);
        boolean isElder  = user.getRole() == UserRole.ELDER;

        List<CustomerCard> cards = new ArrayList<>();
        int total = profilePoints + familyPoints;

        List<Connection> friendships = activeFriendships(userId);
        Set<UUID> hidden = blockService.hiddenFor(userId);
        Faces faces = facesOf(friendships.stream().map(c -> c.getOtherUser(userId).getId())
                .filter(id -> !hidden.contains(id)).toList());

        for (Connection c : friendships) {
            User customer = c.getOtherUser(userId);
            // No finished help between the two yet: the card shows the ladder but no points.
            boolean counted = counts(c);
            int rooting = counted ? rootingPoints(c.getBankedTrustLevel()) : 0;
            int review  = counted ? Math.min(reviewByCustomer.getOrDefault(customer.getId(), 0), REVIEW_MAX) : 0;
            int profile = counted ? profilePoints : 0;
            int family  = counted ? familyPoints : 0;
            int cardTotal = rooting + review + profile + family;
            total += cardTotal;
            // The total stays true. Only the card of somebody hidden from this person goes.
            if (hidden.contains(customer.getId())) continue;

            cards.add(CustomerCard.builder()
                    .connectionId(c.getId())
                    .customerId(customer.getId())
                    .customerName(displayName(customer, faces))
                    .customerPhotoUrl(photoUrl(customer, faces))
                    .currentStageLabel(stageLabel(c.getCurrentTrustLevel()))
                    .stageIndex(c.getCurrentTrustLevel().getValue())
                    .counted(counted)
                    .rooting(rooting).rootingMax(ROOTING_MAX)
                    .review(review).reviewMax(REVIEW_MAX).hasReview(review > 0)
                    .profile(profile).profileMax(profileMax)
                    .family(family).familyMax(isElder ? FAMILY_POINT : 0)
                    .total(cardTotal).totalMax(CUSTOMER_MAX)
                    .build());
        }

        // Most points first — completed customers float to the top.
        cards.sort((a, b) -> Integer.compare(b.getTotal(), a.getTotal()));

        return TrustScoreBreakdownResponse.builder()
                .totalScore((double) total)
                .tier(tierFor(total))
                .maxPerCustomer(CUSTOMER_MAX)
                .profile(ProfileSection.builder()
                        .earned(profilePoints)
                        .max(profileMax)
                        .groups(profileGroups)
                        .build())
                .family(isElder
                        ? FamilySection.builder().earned(familyPoints).max(FAMILY_POINT).build()
                        : null)
                .customers(cards)
                .build();
    }

    // ── Scoring helpers ──────────────────────────────────────────────────────

    /**
     * Family connected — one flat point, role ELDER only (user decision
     * 2026-07-18): 1 point whether one or five family members are linked, and
     * it repeats in every customer block exactly like profile points do.
     * HELPER, BOTH and FAMILY roles earn 0 from family; PENDING links count 0.
     * Points don't depend on the share switch — linking earns the point,
     * sharing is a separate private choice.
     */
    private int familyPoints(User user) {
        if (user.getRole() != UserRole.ELDER) return 0;
        long active = familyLinkRepository.countByElderIdAndStatusIn(
                user.getId(), List.of(FamilyLinkStatus.ACTIVE));
        return active > 0 ? FAMILY_POINT : 0;
    }

    private int profileMaxFor(User user) {
        return user.getRole() == UserRole.ELDER ? PROFILE_MAX_ELDER : PROFILE_MAX;
    }

    /** One point per trust stage reached: DISCOVERED=1 … TRUSTED=7. */
    /**
     * Whether a friendship earns points yet: a help between the two has been
     * finished and its step banked. Steps only move up, so a banked step above
     * the live one means the ladder was restarted after banking (a friendship
     * that ended and began again); the old points do not survive that, whichever
     * code path did the restart.
     */
    private boolean counts(Connection c) {
        TrustLevel banked = c.getBankedTrustLevel();
        return banked != null && banked.getValue() <= c.getCurrentTrustLevel().getValue();
    }

    private int rootingPoints(TrustLevel level) {
        return Math.min(level.getValue() + 1, ROOTING_MAX);
    }

    /** Profile groups (3 by default, 2 for elders); each fully-filled group is 1 point. */
    private int calculateProfilePoints(User user) {
        return completedGroups(buildProfileGroups(user));
    }

    private int completedGroups(List<ProfileGroup> groups) {
        return (int) groups.stream().filter(ProfileGroup::isCompleted).count();
    }

    /** Newest review rating per reviewer (the customer's latest word on you). */
    private Map<UUID, Integer> latestRatingByReviewer(UUID userId) {
        Map<UUID, Integer> map = new HashMap<>();
        for (Object[] row : reviewRepository.findRatingsNewestFirst(userId)) {
            // A safety report is anonymous, so it must not move one named friend's points.
            if (Boolean.TRUE.equals(row[2])) continue;
            map.putIfAbsent((UUID) row[0], (Integer) row[1]); // first = newest
        }
        return map;
    }

    /** Step 4: FAMILY-type connections are coordination-only, so they earn nothing and show no card. */
    private List<Connection> activeFriendships(UUID userId) {
        return connectionRepository.findByStatusTouchingAny(List.of(userId), ConnectionStatus.ACTIVE).stream()
                .filter(c -> com.towinly.common.enums.ConnectionType.earnsTrust(c.getType()))
                .toList();
    }

    /**
     * Splits the full profile into 3 groups, each worth 1 point. A group only
     * scores when every field in it is filled — so points stay whole numbers.
     */
    private List<ProfileGroup> buildProfileGroups(User user) {
        HelperProfile p = helperProfileRepository.findByUserId(user.getId()).orElse(null);
        ElderProfile  e = elderProfileRepository.findByUserId(user.getId()).orElse(null);

        boolean photo = (p != null && notBlank(p.getPhotoUrl())) || (e != null && notBlank(e.getPhotoUrl()));
        boolean bio   = (p != null && notBlank(p.getBio()))      || (e != null && notBlank(e.getBio()));
        boolean dob   = (p != null && p.getDateOfBirth() != null) || (e != null && user.getDateOfBirth() != null);
        boolean occupation = (p != null && notBlank(p.getOccupation())) || (e != null && notBlank(e.getOccupation()));
        boolean interests  = (p != null && hasItems(p.getHobbies()))    || (e != null && hasItems(e.getInterests()));
        boolean social = (p != null && (notBlank(p.getFacebookUrl()) || notBlank(p.getInstagramUrl())))
                      || (e != null && (notBlank(e.getFacebookUrl()) || notBlank(e.getInstagramUrl())));
        boolean phoneVerified = user.isPhoneVerified();
        boolean idVerified    = user.getVerificationStatus() == VerificationStatus.VERIFIED;

        String interestsLabel = (p != null) ? "Your hobbies" : "Your interests";

        List<ProfileItem> verifyItems = List.of(
                item("phone", "Phone verified", phoneVerified, "Verify your phone number in Profile."),
                item("id",    "ID verified",    idVerified,    "Upload a government ID in Profile → Verification."));

        List<ProfileGroup> groups = new ArrayList<>();
        if (user.getRole() == UserRole.ELDER) {
            // Elders (user decision 2026-07-18): two groups — everything about
            // you in one, verification in the other. Family connected is the
            // elder's third point, earned on the family page instead.
            groups.add(group("about", "About you", List.of(
                    item("photo", "Profile photo", photo, "Add a clear photo of yourself."),
                    item("bio",   "Short bio",     bio,   "Write a few lines about yourself."),
                    item("dob",   "Date of birth", dob,   "Add your date of birth."),
                    item("occupation", "Occupation",   occupation, "Add what you do. It helps others feel comfortable."),
                    item("interests",  interestsLabel, interests,  "Add at least one. Shared interests start friendships."),
                    item("social",     "Social link",  social,     "Link your Facebook or Instagram.")
            )));
            groups.add(group("verify", "Verify yourself", verifyItems));
            return groups;
        }
        groups.add(group("introduce", "Introduce yourself", List.of(
                item("photo", "Profile photo", photo, "Add a clear photo of yourself."),
                item("bio",   "Short bio",     bio,   "Write a few lines about yourself."),
                item("dob",   "Date of birth", dob,   "Add your date of birth.")
        )));
        groups.add(group("about", "Share more about you", List.of(
                item("occupation", "Occupation",     occupation, "Add what you do. It helps others feel comfortable."),
                item("interests",  interestsLabel,   interests,  "Add at least one. Shared interests start friendships."),
                item("social",     "Social link",    social,     "Link your Facebook or Instagram.")
        )));
        groups.add(group("verify", "Verify yourself", verifyItems));
        return groups;
    }

    private ProfileGroup group(String key, String label, List<ProfileItem> items) {
        int done = (int) items.stream().filter(ProfileItem::isCompleted).count();
        return ProfileGroup.builder()
                .key(key).label(label).items(items)
                .doneCount(done).itemCount(items.size())
                .completed(done == items.size())
                .build();
    }

    private ProfileItem item(String key, String label, boolean completed, String tip) {
        return ProfileItem.builder()
                .key(key).label(label).completed(completed)
                .tip(completed ? null : tip)
                .build();
    }

    private boolean hasItems(String[] arr) { return arr != null && arr.length > 0; }

    // ── Display helpers ──────────────────────────────────────────────────────

    private String stageLabel(TrustLevel level) {
        switch (level) {
            case MESSAGING:  return "Messaging";
            case PHONE_CALL: return "Phone Ready";
            case VIDEO_CALL: return "Video Ready";
            case VERIFIED:   return "Verified";
            case FIRST_MEET: return "Ready to Meet";
            case TRUSTED:    return "Fully Trusted";
            case DISCOVERED:
            default:         return "Connected";
        }
    }

    private record Faces(Map<UUID, String> names, Map<UUID, String> photos) {}

    /** Names and photos of everyone at once: the elder profile's where it has one, else the helper profile's. */
    private Faces facesOf(Collection<UUID> ids) {
        Faces faces = new Faces(new HashMap<>(), new HashMap<>());
        if (ids.isEmpty()) return faces;
        for (var rows : List.of(helperProfileRepository.findProfileCardsByUserIds(ids),
                                elderProfileRepository.findProfileCardsByUserIds(ids))) {
            for (Object[] row : rows) {
                if (row[1] != null) faces.names().put((UUID) row[0], (String) row[1]);
                if (row[2] != null) faces.photos().put((UUID) row[0], (String) row[2]);
            }
        }
        return faces;
    }

    private String displayName(User user, Faces faces) {
        String name = faces.names().get(user.getId());
        if (notBlank(name)) return name;
        return DisplayNameResolver.fromUser(user);
    }

    private String photoUrl(User user, Faces faces) {
        String photo = faces.photos().get(user.getId());
        return notBlank(photo) ? s3Service.presignedUrl(photo) : null;
    }

    private boolean notBlank(String s) { return s != null && !s.isBlank(); }

    public static String tierFor(int score) {
        if (score >= 90) return "Community Champion";
        if (score >= 45) return "Highly Trusted";
        if (score >= 15) return "Reliable";
        if (score >= 1)  return "Getting Started";
        return "New Member";
    }
}
