package com.towinly.security;

import com.towinly.auth.security.JwtUtil;
import com.towinly.auth.service.AuthService;
import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.DelegatedPower;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.NeedCategory;
import com.towinly.common.enums.ReunionOrganiserKind;
import com.towinly.common.enums.ReunionStep;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.exception.ForbiddenException;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.connection.service.ConnectionService;
import com.towinly.family.dto.FamilyRequest;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.family.service.FamilyDelegationService;
import com.towinly.family.service.FamilyService;
import com.towinly.need.dto.NeedRequest;
import com.towinly.need.service.NeedService;
import com.towinly.reunion.dto.ReunionPlanRequest;
import com.towinly.reunion.entity.Reunion;
import com.towinly.reunion.repository.ReunionRepository;
import com.towinly.review.dto.ReviewRequest;
import com.towinly.review.dto.ReviewResponse;
import com.towinly.review.service.ReviewService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CyclicBarrier;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@EnabledIfEnvironmentVariable(named = "TOWINLY_DB_TESTS", matches = "true")
class MemberSafetyDbTest {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(MemberSafetyDbTest.class);

    @Autowired MockMvc mvc;
    @Autowired JwtUtil jwtUtil;
    @Autowired TransactionTemplate transactions;
    @Autowired UserRepository users;
    @Autowired com.towinly.account.AccountService accountService;
    @Autowired org.springframework.jdbc.core.JdbcTemplate sql;
    @Autowired AuthService authService;
    @Autowired BlockService blockService;
    @Autowired ConnectionService connectionService;
    @Autowired ConnectionRepository connections;
    @Autowired FamilyService familyService;
    @Autowired FamilyLinkRepository familyLinks;
    @Autowired FamilyDelegationService delegationService;
    @Autowired ReunionRepository reunions;
    @Autowired ReviewService reviewService;
    @Autowired NeedService needService;
    @Autowired com.towinly.review.repository.ReviewRepository reviews;
    @Autowired com.towinly.profile.service.ProfileService profileService;
    @Autowired com.towinly.reunion.service.ReunionService reunionService;

    @Test
    void wrongCodesAreCountedAndTheFifthLocksTheCode() {
        User user = member(UserRole.HELPER);
        user.setPhone("+1" + System.nanoTime() % 10_000_000_000L);
        user.setPhoneOtp("123456");
        user.setPhoneOtpFor(user.getPhone());
        user.setPhoneOtpExpiresAt(LocalDateTime.now().plusMinutes(10));
        users.save(user);

        for (int i = 0; i < 5; i++) {
            assertThatThrownBy(() -> authService.confirmPhoneOtp(user.getId(), "000000"))
                    .isInstanceOf(IllegalArgumentException.class);
        }

        User after = reload(user);
        assertThat(after.getPhoneOtpAttempts()).isEqualTo(5);
        assertThat(after.getPhoneOtpLockedAt()).isNotNull();
        assertThatThrownBy(() -> authService.confirmPhoneOtp(user.getId(), "123456"))
                .hasMessageStartingWith("Too many attempts");
        assertThat(reload(user).isPhoneVerified()).isFalse();
    }

    @Test
    void confirmingWhileTheNumberChangesNeverVerifiesTheNewNumber() throws Exception {
        for (int i = 0; i < 25; i++) {
            User user = withCode();
            String theirs = number();

            together(() -> authService.confirmPhoneOtp(user.getId(), "123456"),
                    () -> profileService.updatePhone(user.getId(), theirs));

            User after = reload(user);
            assertThat(after.getPhone()).isEqualTo(theirs);
            assertThat(after.isPhoneVerified()).as("try " + i).isFalse();
        }
    }

    @Test
    void aCodeOnlyProvesTheNumberItWasTextedTo() {
        User user = withCode();
        transactions.executeWithoutResult(tx -> reload(user).setPhone(number()));

        assertThatThrownBy(() -> authService.confirmPhoneOtp(user.getId(), "123456"))
                .hasMessageStartingWith("Verification code has expired");
        assertThat(reload(user).isPhoneVerified()).isFalse();
    }

    @Test
    void theRightCodeStillVerifiesTheNumber() {
        User user = member(UserRole.HELPER);
        profileService.updatePhone(user.getId(), number());
        authService.requestPhoneOtp(user.getId());

        authService.confirmPhoneOtp(user.getId(), reload(user).getPhoneOtp());

        assertThat(reload(user).isPhoneVerified()).isTrue();
    }

    @Test
    void safetyReportsNeverMoveTheStars() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        friends(elder, helper, ConnectionStatus.ACTIVE);
        reviewService.submitReview(elder.getId(), review(helper, 5, false));
        for (int i = 0; i < 3; i++) reviewService.submitReview(elder.getId(), review(helper, 1, true));

        Object[] row = reviews.findRatingSummaries(List.of(helper.getId())).get(0);

        assertThat(((Number) row[1]).doubleValue()).isEqualTo(5.0);
        assertThat(((Number) row[2]).longValue()).isEqualTo(1);
    }

    @Test
    void askingOnePersonOverAndOverStopsAtTheDailyLimit() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyRequest request = new FamilyRequest();
        request.setIdentifier(daughter.getUsername());
        request.setRelationship("Daughter");
        request.setSide("family");

        assertThatThrownBy(() -> {
            for (int i = 0; i < 14; i++) {
                familyService.revoke(elder.getId(), familyService.createRequest(elder.getId(), request).getId());
            }
        }).hasMessage("Daily family request limit reached");
    }

    @Test
    void choosingSomebodyWhileBlockingThemNeverLeavesThemInTheSeat() throws Exception {
        for (int i = 0; i < 25; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            friends(elder, helper, ConnectionStatus.ACTIVE);
            Reunion open = reunions.save(Reunion.builder().elder(elder)
                    .institution("Class of 1968").step(ReunionStep.ORGANISER).build());

            together(() -> reunionService.chooseOrganiser(elder.getId(), open.getId(), helper.getId()),
                    () -> blockService.block(elder.getId(), helper.getId()));

            assertReleased(open);
        }
    }

    @Test
    void savingThePlanWhileBeingBlockedNeverLeavesThemInTheSeat() throws Exception {
        for (int i = 0; i < 25; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            friends(elder, helper, ConnectionStatus.ACTIVE);
            Reunion plan = reunion(elder, helper, ReunionOrganiserKind.HELPER);
            ReunionPlanRequest wish = new ReunionPlanRequest();
            wish.setVenue("The hall");

            together(() -> reunionService.setPlan(helper.getId(), plan.getId(), wish),
                    () -> blockService.block(elder.getId(), helper.getId()));

            assertReleased(plan);
        }
    }

    @Test
    void aSignedOutCallerCannotReachThePhoneAndIdSteps() throws Exception {
        for (String path : List.of("verify-id", "verify-phone/request", "verify-phone/confirm")) {
            int status = mvc.perform(post("/api/auth/" + path).contentType(MediaType.APPLICATION_JSON).content("{}"))
                    .andReturn().getResponse().getStatus();
            assertThat(status).as(path).isIn(401, 403);
        }
    }

    @Test
    void beingSeenChangesNothingElseOnTheAccount() {
        User user = member(UserRole.ELDER);
        transactions.executeWithoutResult(tx -> {
            User inFlight = users.findById(user.getId()).orElseThrow();
            inFlight.setCity("Laval");
        });
        users.touchLastSeen(user.getId(), LocalDateTime.now());

        User after = reload(user);
        assertThat(after.getCity()).isEqualTo("Laval");
        assertThat(after.getLastSeenAt()).isNotNull();
    }

    @Test
    void anEmailTypedInCapitalsStillSignsIn() {
        User user = member(UserRole.ELDER);
        assertThat(com.towinly.common.service.UserIdentifierResolver.resolve(users, user.getEmail().toUpperCase()))
                .map(User::getId).contains(user.getId());
    }

    @Test
    void aBlockTakesTheReunionBackFromTheOrganiser() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        friends(elder, helper, ConnectionStatus.ACTIVE);
        Reunion reunion = reunion(elder, helper, ReunionOrganiserKind.HELPER);

        blockService.block(elder.getId(), helper.getId());

        assertReleased(reunion);
    }

    @Test
    void endingAPausedFriendshipWorksAndTakesTheReunionBack() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        Connection friendship = friends(elder, helper, ConnectionStatus.PAUSED);
        Reunion reunion = reunion(elder, helper, ReunionOrganiserKind.HELPER);

        connectionService.endConnection(elder.getId(), friendship.getId());

        assertThat(connections.findById(friendship.getId()).orElseThrow().getStatus()).isEqualTo(ConnectionStatus.ENDED);
        assertReleased(reunion);
    }

    @Test
    void unlinkingFamilyTakesTheReunionBack() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyLink link = family(elder, daughter);
        Reunion reunion = reunion(elder, daughter, ReunionOrganiserKind.FAMILY);

        familyService.revoke(elder.getId(), link.getId());

        assertReleased(reunion);
    }

    @Test
    void askingTheSamePersonAgainAndAgainStillCountsTowardsTheDay() {
        User elder = member(UserRole.ELDER);
        User daughter = member(UserRole.FAMILY);
        FamilyRequest request = new FamilyRequest();
        request.setIdentifier(daughter.getUsername());
        request.setRelationship("Daughter");
        request.setSide("family");
        FamilyLink link = familyLinks.save(FamilyLink.builder().elder(elder).familyUser(daughter)
                .initiatedBy(elder).status(FamilyLinkStatus.DECLINED).build());
        transactions.executeWithoutResult(tx -> familyLinks.findById(link.getId()).orElseThrow()
                .setLastRequestedAt(LocalDateTime.now().minusDays(30)));
        LocalDateTime dayAgo = LocalDateTime.now().minusDays(1);
        assertThat(familyLinks.countByInitiatedByIdAndLastRequestedAtAfter(elder.getId(), dayAgo)).isZero();

        familyService.createRequest(elder.getId(), request);

        assertThat(familyLinks.countByInitiatedByIdAndLastRequestedAtAfter(elder.getId(), dayAgo)).isEqualTo(1);
    }

    @Test
    void aBlockSwitchesFamilyPowersOff() {
        User elder = member(UserRole.ELDER);
        User son = member(UserRole.FAMILY);
        FamilyLink link = family(elder, son);
        delegationService.setPowers(elder.getId(), link.getId(), Set.of(DelegatedPower.MANAGE_HELP_REQUESTS));
        assertThat(delegationService.hasPower(son.getId(), elder.getId(), DelegatedPower.MANAGE_HELP_REQUESTS)).isTrue();

        blockService.block(elder.getId(), son.getId());

        assertThat(delegationService.hasPower(son.getId(), elder.getId(), DelegatedPower.MANAGE_HELP_REQUESTS)).isFalse();
    }

    @Test
    void aSafetyReportIsNeverShownToThePersonItIsAbout() throws Exception {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        friends(elder, helper, ConnectionStatus.ACTIVE);
        reviewService.submitReview(elder.getId(), review(helper, 1, true));

        String seen = mvc.perform(get("/api/reviews/user/" + helper.getId())
                        .header("Authorization", "Bearer " + token(helper)))
                .andReturn().getResponse().getContentAsString();

        assertThat(seen).isEqualTo("[]");
        assertThat(reviewService.getMyReviews(helper.getId())).isEmpty();
        assertThat(reviewService.getReviewsGiven(elder.getId())).hasSize(1);
    }

    @Test
    void aSecondGeneralReviewReplacesTheFirstAndReportsStay() {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        friends(elder, helper, ConnectionStatus.ACTIVE);

        reviewService.submitReview(elder.getId(), review(helper, 1, true));
        reviewService.submitReview(elder.getId(), review(helper, 2, false));
        reviewService.submitReview(elder.getId(), review(helper, 5, false));

        assertThat(reviewService.getReviewsForUser(helper.getId()))
                .extracting(ReviewResponse::getRating).containsExactly(5);
        assertThat(reviewService.getReviewsGiven(elder.getId()))
                .extracting(ReviewResponse::getRating).containsExactlyInAnyOrder(1, 5);
    }

    @Test
    void onlyAnElderAsksAndOnlyAHelperOffers() {
        User elder = member(UserRole.ELDER);
        User otherElder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);
        NeedRequest request = new NeedRequest();
        request.setTitle("Groceries");
        request.setCategory(NeedCategory.ERRANDS);
        request.setDescription("Milk and bread");

        assertThatThrownBy(() -> needService.postNeed(helper.getId(), request)).isInstanceOf(ForbiddenException.class);

        UUID needId = needService.postNeed(elder.getId(), request).getId();
        assertThatThrownBy(() -> needService.apply(otherElder.getId(), needId, null)).isInstanceOf(ForbiddenException.class);
        assertThatThrownBy(() -> needService.apply(elder.getId(), needId, null)).isInstanceOf(ForbiddenException.class);
        needService.apply(helper.getId(), needId, null);

        assertThat(needService.getOne(elder.getId(), needId).toString()).doesNotContain(helper.getEmail());
    }

    @Test
    void anEmptyPlaceInABlockListIsSkipped() throws Exception {
        User elder = member(UserRole.ELDER);
        User helper = member(UserRole.HELPER);

        mvc.perform(post("/api/blocks/sync").header("Authorization", "Bearer " + token(elder))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"blockedUserIds\":[null,\"" + helper.getId() + "\"]}"))
                .andExpect(status().isOk());

        assertThat(blockService.isHidden(elder.getId(), helper.getId())).isTrue();
    }

    @Test
    void onlyAMissingSignInAnswers401() throws Exception {
        mvc.perform(get("/api/connections")).andExpect(status().isUnauthorized());
        mvc.perform(get("/error")).andExpect(status().isUnauthorized());

        String refused = mvc.perform(get("/api/admin/users")
                        .header("Authorization", "Bearer " + token(member(UserRole.ELDER))))
                .andExpect(status().isForbidden()).andReturn().getResponse().getContentAsString();
        assertThat(refused).contains("You don't have permission to do this.");

        int afterAFailure = mvc.perform(get("/error").with(request -> {
            request.setDispatcherType(jakarta.servlet.DispatcherType.ERROR);
            request.setAttribute(jakarta.servlet.RequestDispatcher.ERROR_STATUS_CODE, 500);
            return request;
        })).andReturn().getResponse().getStatus();
        assertThat(afterAFailure).isEqualTo(500);
    }

    @Test
    void aMissingSignInIsRefusedEverywhereElse() throws Exception {
        mvc.perform(get("/api/connections")).andExpect(status().is4xxClientError());
        mvc.perform(get("/api/profile/me")).andExpect(status().is4xxClientError());
    }

    /** Runs both at the same moment. Either may be refused; what matters is what is left behind. */
    private static void together(Runnable first, Runnable second) throws Exception {
        CyclicBarrier start = new CyclicBarrier(2);
        List<Thread> both = java.util.stream.Stream.of(first, second).map(work -> new Thread(() -> {
            try {
                start.await();
                work.run();
            } catch (Exception refused) {
                log.debug("one side was refused", refused);
            }
        })).toList();
        both.forEach(Thread::start);
        for (Thread t : both) t.join();
    }

    private String number() {
        String number;
        do {
            number = "+1514" + (2_000_000L + java.util.concurrent.ThreadLocalRandom.current().nextLong(8_000_000L));
        } while (users.existsByPhone(number));
        return number;
    }

    private User withCode() {
        User user = member(UserRole.HELPER);
        user.setPhone(number());
        user.setPhoneOtp("123456");
        user.setPhoneOtpFor(user.getPhone());
        user.setPhoneOtpExpiresAt(LocalDateTime.now().plusMinutes(10));
        return users.save(user);
    }

    private void assertReleased(Reunion reunion) {
        Reunion after = reunions.findById(reunion.getId()).orElseThrow();
        assertThat(after.getOrganiser()).isNull();
        assertThat(after.getStep()).isEqualTo(ReunionStep.ORGANISER);
    }

    private User member(UserRole role) {
        String name = "ms" + UUID.randomUUID().toString().replace("-", "").substring(0, 16);
        return users.save(User.builder().email(name + "@example.test").username(name)
                .passwordHash("x").role(role).emailVerified(true).build());
    }

    private User reload(User user) {
        return users.findById(user.getId()).orElseThrow();
    }

    private String token(User user) {
        return jwtUtil.generateToken(user.getId().toString(), user.getEmail(), user.getRole().name(), user.getTokenVersion(), true);
    }

    private Connection friends(User elder, User helper, ConnectionStatus status) {
        return connections.save(Connection.builder().userA(elder).userB(helper).initiatedBy(helper)
                .status(status).currentTrustLevel(TrustLevel.TRUSTED).build());
    }

    private FamilyLink family(User elder, User familyUser) {
        return familyLinks.save(FamilyLink.builder().elder(elder).familyUser(familyUser).initiatedBy(elder)
                .relationship("Family").status(FamilyLinkStatus.ACTIVE).build());
    }

    private Reunion reunion(User elder, User organiser, ReunionOrganiserKind kind) {
        return reunions.save(Reunion.builder().elder(elder).organiser(organiser).organiserKind(kind)
                .institution("Class of 1968").step(ReunionStep.PLAN).build());
    }

    private ReviewRequest review(User reviewee, int rating, boolean safety) {
        ReviewRequest request = new ReviewRequest();
        request.setRevieweeId(reviewee.getId());
        request.setRating(rating);
        request.setSafetyConcern(safety);
        return request;
    }

    @Test
    void choosingAnOrganiserWhoIsLeavingNeverLeavesTheReunionStuck() throws Exception {
        for (int i = 0; i < 20; i++) {
            User elder = member(UserRole.ELDER);
            User helper = member(UserRole.HELPER);
            friends(elder, helper, ConnectionStatus.ACTIVE);
            Reunion open = reunions.save(Reunion.builder().elder(elder)
                    .institution("Class of 1968").step(ReunionStep.ORGANISER).build());

            assertOnlyRefusals(atOnce(() -> reunionService.chooseOrganiser(elder.getId(), open.getId(), helper.getId()),
                    () -> accountService.deleteOwnAccount(helper.getId())));

            assertReleased(open);
            assertThat(users.existsById(helper.getId())).isFalse();
        }
    }

    @Test
    void partingWaysWhileTheOrganiserDeletesTheirAccountNeverFails() throws Exception {
        for (int i = 0; i < 12; i++) {
            for (String way : List.of("block", "end", "unlink")) {
                User elder = member(UserRole.ELDER);
                User organiser = member(way.equals("unlink") ? UserRole.FAMILY : UserRole.HELPER);
                Runnable part = switch (way) {
                    case "unlink" -> {
                        UUID link = family(elder, organiser).getId();
                        yield () -> familyService.revoke(elder.getId(), link);
                    }
                    case "end" -> {
                        UUID friendship = friends(elder, organiser, ConnectionStatus.ACTIVE).getId();
                        yield () -> connectionService.endConnection(elder.getId(), friendship);
                    }
                    default -> {
                        friends(elder, organiser, ConnectionStatus.ACTIVE);
                        yield () -> blockService.block(elder.getId(), organiser.getId());
                    }
                };
                Reunion open = reunion(elder, organiser, ReunionOrganiserKind.HELPER);

                assertOnlyRefusals(atOnce(part, () -> accountService.deleteOwnAccount(organiser.getId())));

                assertReleased(open);
                assertThat(users.existsById(organiser.getId())).as(way).isFalse();
            }
        }
    }

    @Test
    void sharingBlockListsAtTheSameMomentNeverFails() throws Exception {
        for (int i = 0; i < 12; i++) {
            UUID a = member(UserRole.ELDER).getId();
            UUID b = member(UserRole.HELPER).getId();
            UUID c = member(UserRole.HELPER).getId();

            assertThat(atOnce(() -> blockService.sync(a, List.of(b, c)), () -> blockService.sync(b, List.of(c, a)),
                    () -> blockService.sync(c, List.of(a, b)), () -> blockService.sync(a, List.of(c, b)))).isEmpty();

            assertThat(blockService.blockedBy(a)).containsExactlyInAnyOrder(b, c);
        }
    }

    @Test
    void theCleanUpKeepsOwnPhotosAndDropsEverythingElse() throws Exception {
        String cleanUp = new String(new org.springframework.core.io.ClassPathResource(
                "db/migration/V70__photos_scores_and_job_reviews.sql").getInputStream().readAllBytes(),
                java.nio.charset.StandardCharsets.UTF_8);
        UUID me = member(UserRole.HELPER).getId();
        UUID other = UUID.randomUUID();
        String storage = "https://towin-uploads.s3.us-east-1.amazonaws.com/";
        java.util.Map<String, Boolean> kept = new java.util.LinkedHashMap<>();
        kept.put(storage + "photos/" + me + "/" + UUID.randomUUID() + ".jpg", true);
        kept.put("/demo/sarah.jpg", true);
        kept.put(storage + "demo/rose.jpg", true);
        kept.put("https://evil.example/p.png", false);
        kept.put("https://evil.example/#.amazonaws.com/photos/" + me + "/p.png", false);
        kept.put(storage + "photos/" + me + "/../" + other + "/p.png", false);
        kept.put(storage + "photos/" + me + "/%2e%2e/" + other + "/p.png", false);
        kept.put(storage + "photos/" + other + "/p.png", false);

        kept.forEach((address, stays) -> {
            User user = users.findById(me).orElseThrow();
            user.setPhotoUrl(address);
            users.save(user);
            sql.execute(cleanUp);
            assertThat(users.findById(me).orElseThrow().getPhotoUrl()).as(address).isEqualTo(stays ? address : null);
        });

        String plain = storage + "photos/" + me + "/" + UUID.randomUUID() + ".jpg";
        User signed = users.findById(me).orElseThrow();
        signed.setPhotoUrl(plain + "?X-Amz-Expires=604800&X-Amz-Signature=abc");
        users.save(signed);
        sql.execute(cleanUp);
        assertThat(users.findById(me).orElseThrow().getPhotoUrl()).isEqualTo(plain);
    }

    /** Runs them all at the same moment and hands back whatever went wrong. */
    private static List<Exception> atOnce(Runnable... work) throws Exception {
        CyclicBarrier start = new CyclicBarrier(work.length);
        List<Exception> problems = java.util.Collections.synchronizedList(new java.util.ArrayList<>());
        List<Thread> all = java.util.Arrays.stream(work).map(one -> new Thread(() -> {
            try {
                start.await();
                one.run();
            } catch (Exception e) {
                problems.add(e);
            }
        })).toList();
        all.forEach(Thread::start);
        for (Thread t : all) t.join();
        return problems;
    }

    private static void assertOnlyRefusals(List<Exception> problems) {
        assertThat(problems).allSatisfy(p -> assertThat(p)
                .isInstanceOfAny(IllegalArgumentException.class, ForbiddenException.class));
    }
}
