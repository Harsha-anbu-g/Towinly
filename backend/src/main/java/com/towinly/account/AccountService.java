package com.towinly.account;

import com.towinly.account.AccountDataRepository.BlockRow;
import com.towinly.account.AccountDataRepository.ConnectionRow;
import com.towinly.account.AccountDataRepository.FamilyFriendRow;
import com.towinly.account.AccountDataRepository.MessageRow;
import com.towinly.account.AccountDataRepository.NameRow;
import com.towinly.account.AccountDataRepository.ReportRow;
import com.towinly.account.AccountDataRepository.ReviewRow;
import com.towinly.account.AccountDataRepository.TrustStepRow;
import com.towinly.common.entity.User;
import com.towinly.common.persistence.AdvisoryLocking;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.seed.DemoDataSeeder;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.repository.EmergencyContactRepository;
import com.towinly.family.entity.FamilyAlert;
import com.towinly.family.entity.FamilyDelegatedPower;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.entity.FamilyPowerRequest;
import com.towinly.family.repository.FamilyAlertRepository;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.messaging.repository.MessageRepository;
import com.towinly.need.entity.Need;
import com.towinly.need.entity.NeedApplication;
import com.towinly.need.repository.NeedApplicationRepository;
import com.towinly.need.repository.NeedRepository;
import com.towinly.common.enums.ApplicationStatus;
import com.towinly.common.enums.KeyholderStatus;
import com.towinly.common.enums.MessageChannel;
import com.towinly.common.enums.NeedStatus;
import com.towinly.common.enums.PassOnKind;
import com.towinly.common.enums.ReportedContent;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.passon.entity.Keyholder;
import com.towinly.passon.entity.PassOnItem;
import com.towinly.passon.entity.PassOnOpen;
import com.towinly.passon.entity.PassOnSettings;
import com.towinly.passon.entity.SealedItem;
import com.towinly.passon.repository.KeyholderRepository;
import com.towinly.passon.repository.PassOnItemRepository;
import com.towinly.passon.repository.PassOnOpenRepository;
import com.towinly.passon.repository.PassOnSettingsRepository;
import com.towinly.passon.repository.SealedItemRepository;
import com.towinly.profile.entity.ElderProfile;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.report.repository.ReportRepository;
import com.towinly.reunion.entity.Reunion;
import com.towinly.reunion.entity.ReunionGuest;
import com.towinly.review.repository.ReviewRepository;
import com.towinly.trust.repository.TrustProgressionLogRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * Self-service account operations for the authenticated user: GDPR data export
 * (right of access) and account deletion (right to erasure). The cascade purge
 * lives here and is reused by the admin delete path so the two never drift.
 */
@Service
@RequiredArgsConstructor
public class AccountService {

    private final UserRepository userRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final ReviewRepository reviewRepository;
    private final ReportRepository reportRepository;
    private final ConnectionRepository connectionRepository;
    private final NeedRepository needRepository;
    private final NeedApplicationRepository needApplicationRepository;
    private final MessageRepository messageRepository;
    private final EmergencyContactRepository emergencyContactRepository;
    private final TrustProgressionLogRepository trustProgressionLogRepository;
    private final FamilyLinkRepository familyLinkRepository;
    private final FamilyAlertRepository familyAlertRepository;
    private final com.towinly.family.repository.FamilyDelegatedPowerRepository familyDelegatedPowerRepository;
    private final com.towinly.family.repository.FamilyPowerRequestRepository familyPowerRequestRepository;
    private final PassOnItemRepository passOnItemRepository;
    private final SealedItemRepository sealedItemRepository;
    private final KeyholderRepository keyholderRepository;
    private final com.towinly.passon.service.KeyholderService keyholderService;
    private final PassOnSettingsRepository passOnSettingsRepository;
    private final PassOnOpenRepository passOnOpenRepository;
    private final com.towinly.notification.repository.PushTokenRepository pushTokenRepository;
    /** Whether a person has released this account's owner. Nothing here ever sets it. */
    private final com.towinly.passon.service.ReleaseGate releaseGate;
    /** Where a bereaved family writes. Null until a deployment sets it. */
    private final com.towinly.passon.service.ReleaseContact releaseContact;

    private final com.towinly.common.service.S3Service s3Service;
    private final com.towinly.reunion.service.ReunionOrganiserAccess organiserAccess;
    private final com.towinly.common.service.TrustScoreService trustScoreService;
    private final jakarta.persistence.EntityManager entityManager;
    private final AccountDataRepository accountData;

    /**
     * Removes a user and every record that references them. Shared by the
     * self-service delete and the admin delete so both clean up identically.
     */
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = {"discovery-elders", "discovery-helpers"}, allEntries = true)
    public void purgeUserData(UUID userId) {
        if (userRepository.findById(userId).isEmpty()) {
            throw new IllegalArgumentException("User not found: " + userId);
        }
        // Two friends leaving together wait for each other, so neither refreshes the score of someone gone.
        Set<UUID> everyoneTouched = peopleWhoseScoreChanges(userId);
        everyoneTouched.add(userId);
        entityManager.clear();
        organiserAccess.holdPeople(everyoneTouched);
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));

        List<String> files = filesOf(user);
        files.forEach(url -> s3Service.deleteFile(userId, url));

        Set<UUID> scoresToRefresh = peopleWhoseScoreChanges(userId);
        needApplicationRepository.findNeedIdsByHelperId(userId).stream()
                .map(id -> AdvisoryLocking.key("need", id)).sorted()
                .forEach(needApplicationRepository::lockUntilCommit);
        reopenRequestsHelpedBy(userId);
        organiserAccess.releaseEverywhere(userId);
        messageRepository.deleteByConnectionUserIdOrSenderId(userId);
        reviewRepository.deleteByReviewerIdOrRevieweeId(userId, userId);
        reportRepository.deleteByReporterIdOrReportedUserId(userId, userId);
        // The reviews are only marked for deletion so far, and some point at the requests below.
        entityManager.flush();
        needApplicationRepository.deleteByHelperId(userId);
        needRepository.findByElderIdOrderByCreatedAtDesc(userId, Pageable.unpaged())
                .forEach(need -> needApplicationRepository.deleteByNeedId(need.getId()));
        needRepository.deleteByElderId(userId);
        emergencyContactRepository.deleteByElderId(userId);
        familyAlertRepository.deleteByElderId(userId);
        // The DB would cascade these off the user row, but the purge stays the
        // single source of truth for what leaves with an account.
        pushTokenRepository.deleteByUserId(userId);
        if (user.getEmail() != null) accountData.deleteWaitingSignUps(user.getEmail());
        familyDelegatedPowerRepository.deleteByElderIdOrFamilyUserId(userId, userId);
        familyPowerRequestRepository.deleteByElderIdOrFamilyUserId(userId, userId);
        // An elder whose keyholder leaves reads it in her own record, as when a family link ends.
        keyholderRepository.findByOwnerIdOrKeyholderId(userId, userId).stream()
                .map(row -> row.getOwner().getId())
                .filter(ownerId -> !ownerId.equals(userId))
                .forEach(ownerId -> keyholderService.onFamilyLinkEnded(ownerId, userId));
        familyLinkRepository.deleteByElderIdOrFamilyUserId(userId, userId);
        // "What I pass on". Four of these five would cascade off the user row on their own,
        // but passon_opens.owner_id deliberately carries no foreign key — see V53 — so the
        // record of who opened this person's Sealed box outlives their right to erasure
        // unless it is named here. Keyholders go by both sides: the departing account may
        // own a box or hold somebody else's key.
        passOnOpenRepository.deleteByOwnerId(userId);
        keyholderRepository.deleteByOwnerIdOrKeyholderId(userId, userId);
        sealedItemRepository.deleteByOwnerId(userId);
        passOnSettingsRepository.deleteByOwnerId(userId);
        passOnItemRepository.deleteByOwnerId(userId);
        trustProgressionLogRepository.deleteByUserId(userId);
        connectionRepository.deleteByUserId(userId);
        elderProfileRepository.deleteByUserId(userId);
        helperProfileRepository.deleteByUserId(userId);
        // The rows above were removed straight in the database, so what is still held in
        // memory points at them. Start clean before the others' scores are read again.
        entityManager.flush();
        entityManager.clear();
        userRepository.delete(user);
        entityManager.flush();
        trustScoreService.recalculateAll(userRepository.findIdsIn(scoresToRefresh).toArray(UUID[]::new));
    }

    private Set<UUID> peopleWhoseScoreChanges(UUID userId) {
        Set<UUID> others = new HashSet<>();
        connectionRepository.findAllByUser(userId).forEach(c -> others.add(c.getOtherUser(userId).getId()));
        reviewRepository.findByReviewerIdOrderByCreatedAtDesc(userId).forEach(r -> others.add(r.getReviewee().getId()));
        familyLinkRepository.findByElderIdOrFamilyUserId(userId, userId).forEach(l -> others.add(l.getElder().getId()));
        others.remove(userId);
        return others;
    }

    /** The helper is gone, so the elder's request is open again and earlier offers can be chosen. */
    private void reopenRequestsHelpedBy(UUID helperId) {
        needApplicationRepository.findByHelperId(helperId).stream()
                .filter(a -> a.getStatus() == ApplicationStatus.ACCEPTED)
                .map(NeedApplication::getNeed)
                .filter(need -> need.getStatus() == NeedStatus.ASSIGNED)
                .forEach(need -> {
                    need.setStatus(NeedStatus.OPEN);
                    needRepository.save(need);
                    needApplicationRepository.findByNeedId(need.getId()).stream()
                            .filter(a -> a.getStatus() == ApplicationStatus.REJECTED)
                            .forEach(a -> {
                                a.setStatus(ApplicationStatus.PENDING);
                                needApplicationRepository.save(a);
                            });
                });
    }

    /**
     * The authenticated user deleting their own account — unless a person has already released
     * them, in which case there is no authenticated user, only somebody holding their account.
     *
     * <h3>Why erasure stops here</h3>
     * This endpoint takes nothing but the JWT: no password, no confirmation, no second step. One
     * call erases every story and letter, including the ones a bereaved daughter has already been
     * given and read. After a release the data subject is dead, so whoever is pressing this is by
     * definition not them, and the deceased have no erasure right left to exercise. Refusing is
     * the honest answer, and it is the cheapest attack on the whole freeze if we do not.
     *
     * <h3>Why only this door</h3>
     * {@link #purgeUserData} is deliberately untouched. It is shared with the admin delete, and
     * an operator must still be able to honour a real erasure order — including for a living
     * person released by mistake, which is a case this procedure has to be able to unwind.
     */
    @Transactional
    @org.springframework.cache.annotation.CacheEvict(cacheNames = {"discovery-elders", "discovery-helpers"}, allEntries = true)
    public void deleteOwnAccount(UUID userId) {
        if (userRepository.findById(userId).map(User::getEmail).filter(DemoDataSeeder.DEMO_EMAILS::contains).isPresent()) {
            throw new IllegalStateException("The demo accounts can't be deleted.");
        }
        if (releaseGate.isReleased(userId)) {
            throw new IllegalArgumentException(cannotDeleteAfterRelease(releaseContact.email()));
        }
        purgeUserData(userId);
    }

    /**
     * What a bereaved relative reads. It names somewhere to write, because being told "no" with
     * no next step is how a grieving family conclude the app has eaten their mother's words.
     *
     * <p>When no address is configured it says so plainly rather than leaving a blank or printing
     * a plausible-looking mailbox nobody reads — the same rule {@code ReleaseContact} follows
     * everywhere else.
     */
    static String cannotDeleteAfterRelease(String contactEmail) {
        return CANNOT_DELETE_AFTER_RELEASE
                + (contactEmail == null
                        ? "Towinly has not set an address to write to yet."
                        : "If you need to talk to somebody about it, write to " + contactEmail + ".");
    }

    /** Constant prefix so GlobalExceptionHandler can allow the sentence through by its start. */
    static final String CANNOT_DELETE_AFTER_RELEASE =
            "What was on this account has been passed on to the people it was meant for, and it "
                    + "cannot be taken back now. ";

    /** Printed at the top of the copy, so nobody takes it for more than it is. */
    static final List<String> ABOUT_THIS_FILE = List.of(
            "Messages and notes from other people are not in this file. They belong to the people who wrote them.",
            "What you wrote or planned for somebody else is in their copy.",
            "Reports and safety notes that members send to Towinly are only in the copy of the person who sent them.",
            "Feedback about Towinly is kept without your account, so it is not in this file.",
            "Your password, your sign-in codes and small technical records are not in this file.",
            "Your ID document is not in this file, only whether Towinly has one.",
            "Links to photos work for 7 days.");

    /**
     * Builds a plain-data copy of what the platform holds about the user, for a GDPR
     * Article 15 export. What is left out is said in {@link #ABOUT_THIS_FILE}. Each kind of
     * data is one query, however much of it there is, and names are looked up once at the end.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> exportUserData(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));

        List<ConnectionRow> connections = accountData.findConnectionsOf(userId);
        List<TrustStepRow> trustSteps = accountData.findTrustStepsOf(userId);
        List<MessageRow> messages = accountData.findMessagesSentBy(userId);
        List<ReviewRow> reviews = accountData.findReviewsOf(userId);
        List<Need> needs = needRepository.findByElderIdOrderByCreatedAtDesc(userId, Pageable.unpaged()).getContent();
        List<NeedApplication> offers = needApplicationRepository.findByHelperId(userId);
        List<Reunion> reunions = accountData.findReunionsOf(userId);
        List<ReportRow> reports = accountData.findReportsSentBy(userId);
        List<BlockRow> blocks = accountData.findBlockedBy(userId);
        List<FamilyLink> familyLinks = familyLinkRepository.findByElderIdOrFamilyUserId(userId, userId);
        List<FamilyFriendRow> familyFriends = accountData.findFamilyFriendChoicesOf(userId, com.towinly.common.enums.FamilyLinkStatus.ACTIVE);
        List<FamilyDelegatedPower> powers =
                familyDelegatedPowerRepository.findByElderIdOrFamilyUserId(userId, userId);
        List<FamilyPowerRequest> powerRequests =
                familyPowerRequestRepository.findByElderIdOrFamilyUserId(userId, userId);
        List<PassOnItem> passOnItems = passOnItemRepository.findByOwnerIdOrderByCreatedAtDesc(userId);
        List<Keyholder> keyholders = keyholderRepository.findByOwnerIdOrKeyholderId(userId, userId);

        Set<UUID> people = new HashSet<>();
        people.add(userId);
        connections.forEach(c -> people.add(c.other(userId)));
        trustSteps.forEach(t -> people.addAll(ids(t.other(userId), t.actedById())));
        messages.forEach(m -> people.addAll(ids(m.userAId(), m.userBId(), m.actedById())));
        reviews.forEach(r -> people.addAll(ids(r.reviewerId(), r.revieweeId(), r.actedById())));
        needs.forEach(n -> people.addAll(ids(idOf(n.getActedBy()))));
        offers.forEach(o -> people.add(o.getNeed().getElder().getId()));
        reunions.forEach(r -> people.addAll(ids(r.getElder().getId(), idOf(r.getOrganiser()))));
        reports.forEach(r -> people.add(r.aboutId()));
        blocks.forEach(b -> people.add(b.blockedId()));
        familyLinks.forEach(l -> people.addAll(ids(idOf(l.getElder()), idOf(l.getFamilyUser()))));
        familyFriends.forEach(f -> people.addAll(ids(f.userAId(), f.userBId())));
        powers.forEach(p -> people.addAll(ids(p.getElder().getId(), p.getFamilyUser().getId())));
        powerRequests.forEach(p -> people.addAll(ids(p.getElder().getId(), p.getFamilyUser().getId())));
        passOnItems.forEach(i -> people.addAll(ids(idOf(i.getAudienceUser()))));
        keyholders.forEach(k -> people.addAll(ids(idOf(k.getOwner()), idOf(k.getKeyholder()))));
        Map<UUID, String> names = new HashMap<>();
        accountData.findNames(people).forEach(row -> names.put(row.id(), nameOf(row)));

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("aboutThisFile", ABOUT_THIS_FILE);
        out.put("account", accountSummary(user));

        elderProfileRepository.findByUserId(userId).ifPresent(p -> out.put("elderProfile", elderProfile(p)));
        helperProfileRepository.findByUserId(userId).ifPresent(p -> out.put("helperProfile", helperProfile(p)));

        out.put("needsPosted", needs.stream().map(n -> needSummary(n, names)).toList());
        out.put("offersYouMade", offers.stream().map(o -> offerSummary(o, names)).toList());

        out.put("reviewsGiven", reviews.stream().filter(r -> r.reviewerId().equals(userId))
                .map(r -> reviewSummary(r, "about", names.get(r.revieweeId()), names)).toList());
        out.put("reviewsReceived", reviews.stream().filter(r -> r.revieweeId().equals(userId))
                .map(r -> reviewSummary(r, "from", names.get(r.reviewerId()), names)).toList());

        out.put("emergencyContacts", emergencyContactRepository.findByElderId(userId)
                .stream().map(this::contactSummary).collect(Collectors.toList()));

        out.put("connections", connections.stream().map(c -> connectionSummary(c, userId, names)).toList());
        out.put("trustSteps", trustSteps.stream().map(t -> trustStepSummary(t, userId, names)).toList());
        out.put("messagesYouSent", messages.stream().map(m -> messageSummary(m, names)).toList());

        Map<UUID, List<String>> guests = accountData.findReunionGuestsOf(userId).stream().collect(
                Collectors.groupingBy(g -> g.getReunion().getId(),
                        Collectors.mapping(AccountService::guestLine, Collectors.toList())));
        out.put("reunions", reunions.stream().filter(r -> r.getElder().getId().equals(userId))
                .map(r -> reunionSummary(r, names, guests.getOrDefault(r.getId(), List.of()))).toList());
        out.put("reunionsYouPlan", reunions.stream().filter(r -> !r.getElder().getId().equals(userId)
                        && organiserAccess.mayOrganise(r.getElder().getId(), userId))
                .map(r -> plannedReunionSummary(r, names)).toList());

        out.put("peopleYouBlocked", blocks.stream().map(b -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("person", names.get(b.blockedId()));
            m.put("createdAt", b.createdAt());
            return m;
        }).toList());
        out.put("reportsYouSent", reports.stream().map(r -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("about", names.get(r.aboutId()));
            m.put("reason", r.reason());
            m.put("description", r.description());
            m.put("aboutAStoryOrLetter", r.contentType() == ReportedContent.PASSON_ITEM);
            m.put("createdAt", r.createdAt());
            return m;
        }).toList());
        accountData.findStreakOf(userId).forEach(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("currentStreak", s.getCurrentStreak());
            m.put("longestStreak", s.getLongestStreak());
            m.put("lastCheckIn", s.getLastCheckinDate());
            out.put("dailyCheckIn", m);
        });

        out.put("familyLinks", familyLinks.stream().map(l -> familyLinkSummary(l, names)).toList());

        // Elder-keyed: non-elders simply get an empty list here.
        out.put("familyAlerts", familyAlertRepository.findByElderIdOrderByCreatedAtDesc(userId)
                .stream().map(this::familyAlertSummary).collect(Collectors.toList()));

        out.put("familyFriends", familyFriends.stream().map(f -> {
            Map<String, Object> m = new LinkedHashMap<>();
            if (f.stillShown()) m.put("friendship", names.get(f.userAId()) + " and " + names.get(f.userBId()));
            m.put("yourChoice", f.state().name());
            m.put("updatedAt", f.updatedAt());
            return m;
        }).toList());

        // Personal data on both seats: what an elder handed out, and what a
        // family member holds or asked for.
        out.put("delegatedPowers", powers.stream().map(p -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("power", p.getPower() != null ? p.getPower().name() : null);
                    m.put("elder", names.get(p.getElder().getId()));
                    m.put("elderId", p.getElder().getId());
                    m.put("familyMember", names.get(p.getFamilyUser().getId()));
                    m.put("familyUserId", p.getFamilyUser().getId());
                    m.put("createdAt", p.getCreatedAt());
                    return m;
                }).collect(Collectors.toList()));
        out.put("powerRequests", powerRequests.stream().map(r -> {
                    Map<String, Object> m = new LinkedHashMap<>();
                    m.put("power", r.getPower() != null ? r.getPower().name() : null);
                    m.put("status", r.getStatus() != null ? r.getStatus().name() : null);
                    m.put("elder", names.get(r.getElder().getId()));
                    m.put("elderId", r.getElder().getId());
                    m.put("familyMember", names.get(r.getFamilyUser().getId()));
                    m.put("familyUserId", r.getFamilyUser().getId());
                    m.put("createdAt", r.getCreatedAt());
                    m.put("respondedAt", r.getRespondedAt());
                    return m;
                }).collect(Collectors.toList()));

        addPassOnSections(out, userId, passOnItems, keyholders, names);

        return out;
    }

    private static List<UUID> ids(UUID... ids) {
        return Stream.of(ids).filter(Objects::nonNull).toList();
    }

    private static UUID idOf(User user) {
        return user == null ? null : user.getId();
    }

    /** The same answer as DisplayNameResolver.resolve, from one row instead of two queries. */
    private static String nameOf(NameRow row) {
        return Stream.of(row.elderName(), row.helperName())
                .filter(name -> name != null && !name.isBlank())
                .findFirst()
                .orElseGet(() -> DisplayNameResolver.fromUser(
                        User.builder().fullName(row.fullName()).username(row.username()).build()));
    }

    private Map<String, Object> accountSummary(User user) {
        Map<String, Object> account = new LinkedHashMap<>();
        account.put("id", user.getId());
        account.put("username", user.getUsername());
        account.put("fullName", user.getFullName());
        account.put("email", user.getEmail());
        account.put("phone", user.getPhone());
        account.put("town", user.getCity());
        account.put("latitude", user.getLocationLat());
        account.put("longitude", user.getLocationLng());
        account.put("photoLink", s3Service.presignedUrl(user.getPhotoUrl()));
        account.put("idDocumentOnFile", user.getIdDocumentUrl() != null);
        account.put("role", user.getRole() != null ? user.getRole().name() : null);
        account.put("authProvider", user.getAuthProvider());
        account.put("trustScore", user.getTrustScore());
        account.put("verificationStatus", user.getVerificationStatus() != null ? user.getVerificationStatus().name() : null);
        account.put("emailVerified", user.isEmailVerified());
        account.put("phoneVerified", user.isPhoneVerified());
        account.put("dateOfBirth", user.getDateOfBirth());
        account.put("createdAt", user.getCreatedAt());
        account.put("lastSeenAt", user.getLastSeenAt());
        return account;
    }

    /**
     * "What I pass on", inside the GDPR export.
     *
     * Two boundaries are drawn here on purpose.
     *
     * <p><b>Only what this person wrote.</b> Letters other people addressed to them are not
     * included. {@code PassOnVisibilityService} is the single authority on who may read what
     * an elder passes on; an export that answered the same question for itself would become a
     * second authority, and the two would drift.
     *
     * <p><b>The Sealed box leaves as metadata and nothing else.</b> This endpoint is
     * authenticated by the JWT alone — it never asks for the password, and it is not subject
     * to the seven-day freeze that follows a credential change. If it emitted anything
     * readable from the box, whoever took over an elder's mailbox would be one download away
     * from her bank details and both defences would be decorative. Not even the ciphertext
     * goes: a base64 blob in a downloadable file is still the box leaving the building.
     */
    private void addPassOnSections(Map<String, Object> out, UUID userId, List<PassOnItem> passOnItems,
                                   List<Keyholder> keyholders, Map<UUID, String> names) {
        out.put("passOnItems", passOnItems.stream().map(i -> passOnItemSummary(i, names)).toList());

        out.put("sealedBoxItems", sealedItemRepository.findByOwnerIdOrderBySortOrderAscCreatedAtAsc(userId)
                .stream().map(this::sealedItemSummary).collect(Collectors.toList()));

        // Both sides: being asked to hold somebody's key is personal data about the person
        // asked, not only about the person who asked.
        out.put("sealedBoxKeyholders", keyholders.stream().map(k -> keyholderSummary(k, names)).toList());

        passOnSettingsRepository.findById(userId)
                .ifPresent(s -> out.put("sealedBoxSettings", sealedSettingsSummary(s)));

        out.put("sealedBoxOpens", passOnOpenRepository.findByOwnerIdOrderByAtDesc(userId)
                .stream().map(this::passOnOpenSummary).collect(Collectors.toList()));
    }

    /**
     * What an account deletion would take with it, in numbers and in one plain sentence.
     *
     * Shared by the self-serve and the admin delete for the same reason {@link #purgeUserData}
     * is: the two paths destroy exactly the same rows, so they must warn about exactly the
     * same things. Without this an admin pressing Delete would erase a Sealed box, five
     * letters and three people's standing arrangement with no indication any of it existed.
     *
     * <p>The wording here is not from the design document, which supplies none for this
     * screen. It is deliberately person-neutral ("this account") because the same sentence is
     * read by an elder about herself and by an admin about somebody else.
     */
    @Transactional(readOnly = true)
    public Map<String, Object> deletionWarning(UUID userId) {
        userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));

        long stories = passOnItemRepository.countByOwnerIdAndKind(userId, PassOnKind.STORY);
        long letters = passOnItemRepository.countByOwnerIdAndKind(userId, PassOnKind.LETTER);
        long sealedItems = sealedItemRepository.countByOwnerId(userId);
        long keyholders = keyholderService.activeCount(userId);

        Map<String, Object> out = new LinkedHashMap<>();
        out.put("stories", stories);
        out.put("letters", letters);
        out.put("sealedItems", sealedItems);
        out.put("keyholders", keyholders);
        out.put("summary", deletionSummary(stories, letters, sealedItems));

        // Only when there is a box to hold a key to. A warning about something that is not
        // there is how people learn to stop reading warnings.
        if (sealedItems > 0 && keyholders > 0) {
            out.put("keyholderNote", (keyholders == 1
                    ? "1 person holds a key"
                    : keyholders + " people hold a key")
                    + " to that Sealed box. Nobody is told when it goes.");
        }
        return out;
    }

    /** One sentence naming only the things that are actually there. */
    private String deletionSummary(long stories, long letters, long sealedItems) {
        List<String> parts = new ArrayList<>();
        if (stories > 0) parts.add(stories + (stories == 1 ? " story" : " stories"));
        if (letters > 0) parts.add(letters + (letters == 1 ? " letter" : " letters"));
        if (sealedItems > 0) {
            parts.add(sealedItems + (sealedItems == 1 ? " thing" : " things") + " in a Sealed box");
        }
        if (parts.isEmpty()) return "Deleting this account cannot be undone.";
        return "Deleting this account also deletes " + plainList(parts)
                + ". None of it can be brought back.";
    }

    /** "a", "a and b", "a, b and c" — the way a person would say it out loud. */
    private String plainList(List<String> parts) {
        if (parts.size() == 1) return parts.get(0);
        return String.join(", ", parts.subList(0, parts.size() - 1))
                + " and " + parts.get(parts.size() - 1);
    }

    private List<String> filesOf(User user) {
        return Stream.of(
                        elderProfileRepository.findByUserId(user.getId()).map(ElderProfile::getPhotoUrl),
                        helperProfileRepository.findByUserId(user.getId()).map(HelperProfile::getPhotoUrl),
                        Optional.ofNullable(user.getPhotoUrl()),
                        Optional.ofNullable(user.getIdDocumentUrl()))
                .flatMap(Optional::stream)
                .distinct()
                .toList();
    }

    private Map<String, Object> elderProfile(ElderProfile p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.getName());
        m.put("age", p.getAge());
        m.put("photoLink", s3Service.presignedUrl(p.getPhotoUrl()));
        m.put("bio", p.getBio());
        m.put("lookingFor", p.getLookingFor() != null ? p.getLookingFor().name() : null);
        m.put("interests", p.getInterests());
        m.put("languages", p.getLanguages());
        m.put("occupation", p.getOccupation());
        m.put("gender", p.getGender() != null ? p.getGender().name() : null);
        m.put("facebookUrl", p.getFacebookUrl());
        m.put("instagramUrl", p.getInstagramUrl());
        m.put("createdAt", p.getCreatedAt());
        return m;
    }

    private Map<String, Object> helperProfile(HelperProfile p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", p.getName());
        m.put("age", p.getAge());
        m.put("dateOfBirth", p.getDateOfBirth());
        m.put("photoLink", s3Service.presignedUrl(p.getPhotoUrl()));
        m.put("backgroundCheck", p.getBackgroundCheckStatus() != null ? p.getBackgroundCheckStatus().name() : null);
        m.put("bio", p.getBio());
        m.put("skillsOffered", p.getSkillsOffered());
        m.put("languages", p.getLanguages());
        m.put("availabilityDays", p.getAvailabilityDays());
        m.put("availabilityTimes", p.getAvailabilityTimes());
        m.put("hobbies", p.getHobbies());
        m.put("occupation", p.getOccupation());
        m.put("gender", p.getGender() != null ? p.getGender().name() : null);
        m.put("facebookUrl", p.getFacebookUrl());
        m.put("instagramUrl", p.getInstagramUrl());
        m.put("createdAt", p.getCreatedAt());
        return m;
    }

    private Map<String, Object> needSummary(Need n, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("title", n.getTitle());
        m.put("category", n.getCategory() != null ? n.getCategory().name() : null);
        m.put("description", n.getDescription());
        m.put("schedule", n.getSchedule() != null ? n.getSchedule().name() : null);
        m.put("urgency", n.getUrgency() != null ? n.getUrgency().name() : null);
        m.put("status", n.getStatus() != null ? n.getStatus().name() : null);
        m.put("latitude", n.getLocationLat());
        m.put("longitude", n.getLocationLng());
        m.put("createdAt", n.getCreatedAt());
        putWriter(m, idOf(n.getActedBy()), names);
        return m;
    }

    /** Only when a family member wrote it in this person's name. */
    private static void putWriter(Map<String, Object> m, UUID actedById, Map<UUID, String> names) {
        if (actedById != null) m.put("writtenForYouBy", names.get(actedById));
    }

    private Map<String, Object> offerSummary(NeedApplication a, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("request", a.getNeed().getTitle());
        m.put("person", names.get(a.getNeed().getElder().getId()));
        m.put("message", a.getMessage());
        m.put("status", a.getStatus() != null ? a.getStatus().name() : null);
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    private Map<String, Object> messageSummary(MessageRow row, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("to", Stream.of(row.userAId(), row.userBId()).filter(id -> !id.equals(row.senderId()))
                .map(names::get).collect(Collectors.joining(" and ")));
        m.put("createdAt", row.createdAt());
        m.put("message", row.content());
        m.put("sharedWithFamily", row.channel() == MessageChannel.FAMILY_UPDATES);
        putWriter(m, row.actedById(), names);
        return m;
    }

    private Map<String, Object> reunionSummary(Reunion r, Map<UUID, String> names, List<String> guests) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("institution", r.getInstitution());
        m.put("years", r.getYears());
        m.put("city", r.getCity());
        m.put("note", r.getNote());
        m.put("organiser", names.get(idOf(r.getOrganiser())));
        putPlan(m, r);
        m.put("thankYou", r.getThankYou());
        m.put("guests", guests);
        return m;
    }

    private Map<String, Object> plannedReunionSummary(Reunion r, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("person", names.get(r.getElder().getId()));
        m.put("institution", r.getInstitution());
        putPlan(m, r);
        return m;
    }

    private static void putPlan(Map<String, Object> m, Reunion r) {
        m.put("plannedOn", r.getPlannedOn());
        m.put("venue", r.getVenue());
        m.put("rides", r.getRides());
        m.put("food", r.getFood());
        m.put("budget", r.getBudget());
        m.put("step", r.getStep() != null ? r.getStep().name() : null);
        m.put("createdAt", r.getCreatedAt());
        m.put("closedAt", r.getClosedAt());
    }

    /** One line for each guest, because the installed apps print a list of lines but not a list of objects. */
    private static String guestLine(ReunionGuest g) {
        return Stream.of(g.getName(), g.getPhone(), g.getNote(), g.getState().name().toLowerCase().replace('_', ' '))
                .filter(part -> part != null && !part.isBlank())
                .collect(Collectors.joining("; "));
    }

    private Map<String, Object> reviewSummary(ReviewRow r, String side, String person, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put(side, person);
        m.put("rating", r.rating());
        m.put("tags", r.tags());
        m.put("comment", r.comment());
        m.put("safetyConcern", r.safetyConcern());
        m.put("createdAt", r.createdAt());
        putWriter(m, r.actedById(), names);
        return m;
    }

    private Map<String, Object> contactSummary(EmergencyContact c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", c.getName());
        m.put("phone", c.getPhone());
        m.put("relationship", c.getRelationship());
        m.put("inactivityDays", c.getInactivityDays());
        return m;
    }

    private Map<String, Object> familyLinkSummary(FamilyLink l, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", l.getId());
        m.put("elder", names.get(idOf(l.getElder())));
        m.put("elderId", idOf(l.getElder()));
        m.put("familyMember", names.get(idOf(l.getFamilyUser())));
        m.put("familyUserId", idOf(l.getFamilyUser()));
        m.put("initiatedById", l.getInitiatedBy() != null ? l.getInitiatedBy().getId() : null);
        m.put("relationship", l.getRelationship());
        m.put("status", l.getStatus() != null ? l.getStatus().name() : null);
        m.put("isPrimary", l.getIsPrimary());
        m.put("createdAt", l.getCreatedAt());
        m.put("respondedAt", l.getRespondedAt());
        m.put("revokedAt", l.getRevokedAt());
        return m;
    }

    private Map<String, Object> familyAlertSummary(FamilyAlert a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", a.getType());
        m.put("body", a.getBody());
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    /** Her own stories and letters, in full — they are her words and nobody else's. */
    private Map<String, Object> passOnItemSummary(PassOnItem i, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", i.getId());
        m.put("kind", i.getKind() != null ? i.getKind().name() : null);
        m.put("title", i.getTitle());
        m.put("body", i.getBody());
        m.put("photoUrl", s3Service.presignedUrl(i.getPhotoUrl()));
        m.put("audience", i.getAudience() != null ? i.getAudience().name() : null);
        m.put("audiencePerson", names.get(idOf(i.getAudienceUser())));
        m.put("audienceUserId", idOf(i.getAudienceUser()));
        m.put("releaseWhen", i.getReleaseWhen() != null ? i.getReleaseWhen().name() : null);
        m.put("firstReadAt", i.getFirstReadAt());
        m.put("createdAt", i.getCreatedAt());
        m.put("updatedAt", i.getUpdatedAt());
        return m;
    }

    /**
     * Metadata only. No label, no body, and no ciphertext for either — the label is encrypted
     * precisely because a readable "Where the cash is hidden" attached to a named elderly
     * person at a known address is a burglary list, and decrypting it here would put it back.
     * What is left is what an owner can already see without her password: what sort of thing
     * it is, how big it is, and when she put it there.
     */
    private Map<String, Object> sealedItemSummary(SealedItem s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", s.getId());
        m.put("kind", s.getKindHint() != null ? s.getKindHint().name() : null);
        m.put("byteSize", s.getByteSize());
        m.put("sortOrder", s.getSortOrder());
        m.put("createdAt", s.getCreatedAt());
        m.put("updatedAt", s.getUpdatedAt());
        return m;
    }

    private Map<String, Object> keyholderSummary(Keyholder k, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", k.getId());
        m.put("owner", names.get(idOf(k.getOwner())));
        m.put("ownerId", idOf(k.getOwner()));
        m.put("keyholder", names.get(idOf(k.getKeyholder())));
        m.put("keyholderId", idOf(k.getKeyholder()));
        m.put("status", k.getStatus() != null ? k.getStatus().name() : null);
        m.put("invitedAt", k.getInvitedAt());
        m.put("respondedAt", k.getRespondedAt());
        return m;
    }

    /**
     * The ack hashes go out with the rest. They are a digest of the exact wording she was
     * shown, kept so that a later argument about "this is not a will" can be settled by
     * something better than a bare timestamp — which makes them evidence about her, and hers
     * to have.
     */
    private Map<String, Object> sealedSettingsSummary(PassOnSettings s) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("approvalsNeeded", s.getApprovalsNeeded());
        m.put("keyholderTarget", s.getKeyholderTarget());
        m.put("armedAt", s.getArmedAt());
        m.put("coolingOffUntil", s.getCoolingOffUntil());
        m.put("notAWillAckAt", s.getNotAWillAckAt());
        m.put("notAWillAckHash", s.getNotAWillAckHash());
        m.put("keyTruthAckAt", s.getKeyTruthAckAt());
        m.put("keyTruthAckHash", s.getKeyTruthAckHash());
        m.put("sheetSavedAt", s.getSheetSavedAt());
        m.put("createdAt", s.getCreatedAt());
        m.put("updatedAt", s.getUpdatedAt());
        return m;
    }

    private Map<String, Object> passOnOpenSummary(PassOnOpen o) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("kind", o.getKind() != null ? o.getKind().name() : null);
        m.put("at", o.getAt());
        m.put("actorLabel", o.getActorLabel());
        m.put("note", o.getNote());
        m.put("sealedItemId", o.getSealedItemId());
        return m;
    }

    private Map<String, Object> connectionSummary(ConnectionRow c, UUID me, Map<UUID, String> names) {
        boolean askedByYou = me.equals(c.initiatedById());
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", c.id());
        m.put("person", names.get(c.other(me)));
        m.put("status", c.status() != null ? c.status().name() : null);
        m.put("trustLevel", c.trustLevel() != null ? c.trustLevel().name() : null);
        m.put("type", c.type() != null ? c.type().name() : null);
        m.put("askedByYou", askedByYou);
        if (askedByYou) m.put("yourRequestMessage", c.requestMessage());
        m.put("sharedWithFamily", c.sharedWithFamily());
        m.put("createdAt", c.createdAt());
        return m;
    }

    private Map<String, Object> trustStepSummary(TrustStepRow t, UUID me, Map<UUID, String> names) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("person", names.get(t.other(me)));
        m.put("from", t.fromLevel() != null ? t.fromLevel().name() : null);
        m.put("to", t.toLevel() != null ? t.toLevel().name() : null);
        m.put("createdAt", t.createdAt());
        if (me.equals(t.confirmedById())) {
            m.put("yourNote", t.note());
            putWriter(m, t.actedById(), names);
        }
        return m;
    }
}
