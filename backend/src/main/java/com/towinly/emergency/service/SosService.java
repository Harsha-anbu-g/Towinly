package com.towinly.emergency.service;

import com.towinly.block.service.BlockService;
import com.towinly.common.entity.User;
import com.towinly.common.enums.FamilyAlertType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.seed.DemoDataSeeder;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.common.service.OutsideCalls;
import com.towinly.common.service.PhoneNumbers;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.emergency.entity.EmergencyContact;
import com.towinly.emergency.security.NoticeTextLimiter;
import com.towinly.emergency.security.SosRateLimiter;
import com.towinly.family.entity.FamilyAlert;
import com.towinly.family.repository.FamilyAlertRepository;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.notification.service.ExpoPushService;
import com.twilio.exception.ApiConnectionException;
import com.twilio.exception.ApiException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.apache.http.conn.ConnectTimeoutException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import java.net.ConnectException;
import java.net.NoRouteToHostException;
import java.net.UnknownHostException;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Supplier;

@Slf4j
@Service
@RequiredArgsConstructor
public class SosService {

    private static final int ALERT_LENGTH = 500;
    // Says why this phone got it and from where: the text comes from a
    // number the contact has never seen. No name goes in it, so the SMS
    // provider still learns nothing but the phone number.
    private static final String SOS_TEXT =
            "URGENT: Someone who chose you as their emergency contact on Towinly pressed SOS"
                    + " and needs immediate help. Please call them right away.";

    private final EmergencyContactService contactService;
    private final SosRateLimiter sosRateLimiter;
    private final FamilyLinkRepository familyLinkRepository;
    private final FamilyAlertRepository familyAlertRepository;
    private final ConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final ExpoPushService expoPushService;
    private final BlockService blockService;
    private final NoticeTextLimiter noticeTextLimiter;
    private final OutsideCalls outsideCalls;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;

    /** One thread for each contact, so a phone company that is slow with one never delays the next. */
    private Executor textThreads = text -> new Thread(text, "sos-text").start();

    /** The website and the phone app stop listening after 15 seconds, so the answer comes before that. */
    private long textAnswerMillis = 12_000;

    @Value("${twilio.account-sid:}")
    private String accountSid;

    @Value("${twilio.auth-token:}")
    private String authToken;

    @Value("${twilio.from-number:}")
    private String fromNumber;

    /** MAYBE: it left here, and no answer says whether it arrived. */
    private enum Reached { YES, NO, MAYBE }

    /**
     * What one SOS actually did. A text counts once the SMS provider accepted it,
     * which is not the same as the contact having read it. familyAlerted means at
     * least one family member can see the alert in their Towinly. unsure means
     * something else went out that may or may not have arrived.
     */
    public record SosOutcome(int contactsTexted, int contactsTotal, boolean familyAlerted, boolean unsure) {
        public boolean reachedAnyone() {
            return contactsTexted > 0 || familyAlerted;
        }
    }

    public SosOutcome triggerSos(UUID elderId) {
        sosRateLimiter.check(elderId);
        SosOutcome outcome = null;
        try {
            outcome = sendSos(elderId);
            return outcome;
        } finally {
            if (outcome != null && outcome.reachedAnyone()) {
                sosRateLimiter.sent(elderId);
            } else if (outcome != null && outcome.unsure()) {
                sosRateLimiter.mayHaveArrived(elderId);
                log.warn("SOS from elder {} may have reached no one", elderId);
            } else {
                // Nobody was told, so the next press must not be answered "already sent".
                sosRateLimiter.reachedNoOne(elderId);
                log.warn("SOS from elder {} reached no one", elderId);
            }
        }
    }

    /** Family first, because that is quick. Then the texts. An error in one never stops the other. */
    private SosOutcome sendSos(UUID elderId) {
        User elder = findElder(elderId);
        Reached family = alertFamily(elderId, elder);
        List<Reached> texts;
        try {
            texts = textContacts(elderId, elder);
        } catch (RuntimeException e) {
            // Without the list nobody can say how many contacts there are, unless family makes the answer.
            if (family == Reached.NO) throw e;
            log.error("Could not text the contacts of elder {}", elderId, e);
            texts = List.of();
        }
        int texted = (int) texts.stream().filter(text -> text == Reached.YES).count();
        return new SosOutcome(texted, texts.size(), family == Reached.YES,
                family == Reached.MAYBE || texts.contains(Reached.MAYBE));
    }

    private User findElder(UUID elderId) {
        try {
            return userRepository.findById(elderId).orElse(null);
        } catch (RuntimeException e) {
            log.error("Could not read elder {} for an SOS", elderId, e);
            return null;
        }
    }

    private List<Reached> textContacts(UUID elderId, User elder) {
        List<EmergencyContact> contacts = contactService.getContactEntities(elderId);
        if (contacts.isEmpty()) {
            log.warn("SOS triggered by elder {} but no emergency contacts found", elderId);
            return List.of();
        }
        if (isDemo(elderId)) return contacts.stream().map(contact -> Reached.NO).toList();
        List<CompletableFuture<Reached>> texts = contacts.stream()
                .map(contact -> CompletableFuture.supplyAsync(() -> sendSms(elder, contact, SOS_TEXT), textThreads))
                .toList();
        long deadline = System.nanoTime() + TimeUnit.MILLISECONDS.toNanos(textAnswerMillis);
        List<Reached> answers = texts.stream().map(text -> answerOf(text, deadline)).toList();
        log.info("SOS to {} contacts for elder {}: {}", contacts.size(), elderId, answers);
        return answers;
    }

    private static Reached answerOf(CompletableFuture<Reached> text, long deadline) {
        try {
            return text.get(Math.max(0, deadline - System.nanoTime()), TimeUnit.NANOSECONDS);
        } catch (TimeoutException e) {
            return Reached.MAYBE;
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return Reached.MAYBE;
        } catch (ExecutionException e) {
            log.error("An SOS text broke off", e);
            return Reached.MAYBE;
        }
    }

    /** In-app alert and a ping (never email/SMS), only when somebody in the family can see it. */
    private Reached alertFamily(UUID elderId, User elder) {
        List<UUID> family;
        try {
            family = familyWhoSeeAlerts(elderId);
        } catch (RuntimeException e) {
            log.error("Could not read the family of elder {} for an SOS", elderId, e);
            return Reached.NO;
        }
        if (family.isEmpty()) return Reached.NO;
        Reached reached = Reached.YES;
        try {
            saveFamilyAlert(userRepository.getReferenceById(elderId), FamilyAlertType.SOS,
                    "Pressed the SOS button and may need help right away.");
        } catch (RuntimeException e) {
            log.error("Could not write the SOS alert of elder {}", elderId, e);
            reached = Reached.MAYBE;
        }
        family.forEach(familyId -> pingFamilyMember(familyId, elder));
        return reached;
    }

    /**
     * Someone behind a block is left out, exactly as FamilyService.getAlerts leaves the
     * alert out of their feed, and so is someone whose account is closed.
     */
    private List<UUID> familyWhoSeeAlerts(UUID elderId) {
        List<UUID> linked = familyLinkRepository.findByElderIdAndStatus(elderId, FamilyLinkStatus.ACTIVE).stream()
                .map(link -> link.getFamilyUser().getId())
                .toList();
        if (linked.isEmpty()) return linked;
        Set<UUID> hidden = new HashSet<>(blockService.hiddenFor(elderId));
        userRepository.findAllById(linked).stream()
                .filter(member -> Boolean.FALSE.equals(member.getIsActive()))
                .forEach(member -> hidden.add(member.getId()));
        return linked.stream().filter(familyId -> !hidden.contains(familyId)).toList();
    }

    /**
     * An SOS must not wait for a family member to open the app. The lock screen shows the
     * elder's name over a fixed sentence, like every other ping, and the tap opens their updates.
     */
    private void pingFamilyMember(UUID familyId, User elder) {
        try {
            expoPushService.sendToUser(familyId, elder == null ? null : displayName(elder),
                    "pressed SOS and may need help right away.", Map.of("type", "family_alert"));
        } catch (RuntimeException e) {
            log.error("Could not ping a family member about an SOS", e);
        }
    }

    public void notifyFirstMeet(UUID elderId, UUID connectionId) {
        User elder = userRepository.findById(elderId).orElse(null);
        List<EmergencyContact> contacts = contactsToTellToday(elderId);
        if (!contacts.isEmpty()) {
            contacts.forEach(contact -> outsideCalls.afterSave("First meeting text", () -> sendSms(elder, contact,
                    "Your contact has arranged their first in-person meeting (connection: " + connectionId + "). Stay alert.")));
            log.info("FIRST_MEET notification sent to {} contacts for elder {}", contacts.size(), elderId);
        }
        // Connection information: written ONLY when the elder shares this
        // friendship with family, and the helper is named only then (decision 5).
        connectionRepository.findById(connectionId)
                .filter(connection -> Boolean.TRUE.equals(connection.getSharedWithFamily()))
                .ifPresent(connection -> {
                    User helper = connection.getOtherUser(elderId);
                    recordFamilyAlert(elderId, () -> userRepository.getReferenceById(elderId),
                            FamilyAlertType.FIRST_MEET,
                            "Planned a first in-person meeting with " + displayName(helper) + ".");
                });
    }

    /**
     * Reunions (2026-10-26): the elder approved the plan for a reunion with old
     * classmates or colleagues. Emergency contacts get the same kind of SMS a
     * first meet sends; family get one in-app alert (type REUNION), never SMS.
     * Called when the plan is approved, which is always before the day itself.
     */
    public void notifyReunionPlanned(UUID elderId, String plannedOn, String venue) {
        User elder = userRepository.findById(elderId).orElse(null);
        List<EmergencyContact> contacts = contactsToTellToday(elderId);
        if (!contacts.isEmpty()) {
            // The day and the place are free text somebody else typed, so they stay out of it.
            contacts.forEach(contact -> outsideCalls.afterSave("Reunion text", () -> sendSms(elder, contact,
                    "Someone who chose you as their emergency contact on Towinly has planned a reunion"
                            + " with old friends. You don't need to do anything.")));
            log.info("REUNION notification sent to {} contacts for elder {}", contacts.size(), elderId);
        }
        recordFamilyAlert(elderId, () -> userRepository.getReferenceById(elderId),
                FamilyAlertType.REUNION,
                "Planned a reunion with old friends. Day: " + plannedOn + ". Place: " + venue + ".");
    }

    public void sendSmsPublic(String toNumber, String body) {
        if (accountSid.isBlank() || authToken.isBlank() || fromNumber.isBlank()) {
            log.info("Twilio not configured — SMS suppressed (dev mode)");
            return;
        }
        try {
            com.twilio.Twilio.init(accountSid, authToken);
            com.twilio.rest.api.v2010.account.Message.creator(
                    new com.twilio.type.PhoneNumber(toNumber),
                    new com.twilio.type.PhoneNumber(fromNumber),
                    body
            ).create();
            log.info("SMS sent successfully");
        } catch (Exception e) {
            log.error("Failed to send OTP SMS: {}", reason(e));
            throw new RuntimeException("Could not send verification code");
        }
    }

    /** Texts one emergency contact that the elder has been quiet. @return true when the text went out */
    public boolean textQuietDays(User elder, EmergencyContact contact, long quietDays) {
        return !isDemo(elder.getId()) && sendSms(elder, contact, "Your contact on Towinly has not been active for "
                + days(quietDays) + ". Please check in on them.") == Reached.YES;
    }

    /** Puts the quiet days on the family's News. @return true when there was family to tell */
    public boolean recordQuietDays(User elder, long quietDays) {
        return recordFamilyAlert(elder.getId(), () -> elder, FamilyAlertType.INACTIVITY,
                "Has not been active on Towinly for " + days(quietDays) + ". A check-in may help.");
    }

    private static String days(long count) {
        return count == 1 ? "1 day" : count + " days";
    }

    /**
     * Writes one family_alerts row iff the elder has >=1 ACTIVE family link. In-app only.
     * @return true when a row was written
     */
    private boolean recordFamilyAlert(UUID elderId, Supplier<User> elderRef,
                                      FamilyAlertType type, String body) {
        long activeLinks = familyLinkRepository.countByElderIdAndStatusIn(
                elderId, List.of(FamilyLinkStatus.ACTIVE));
        if (activeLinks == 0) return false;
        saveFamilyAlert(elderRef.get(), type, body);
        log.info("Family alert {} recorded for elder {}", type, elderId);
        return true;
    }

    private void saveFamilyAlert(User elder, FamilyAlertType type, String body) {
        familyAlertRepository.save(FamilyAlert.builder()
                .elder(elder)
                .type(type.name())
                .body(body.length() <= ALERT_LENGTH ? body : body.substring(0, ALERT_LENGTH - 1) + "…")
                .build());
    }

    /** Empty for a demo account, whose contacts any visitor can type in, and past the day's limit. */
    private List<EmergencyContact> contactsToTellToday(UUID elderId) {
        if (isDemo(elderId)) return List.of();
        List<EmergencyContact> contacts = contactService.getContactEntities(elderId);
        return contacts.isEmpty() || !noticeTextLimiter.allow(elderId) ? List.of() : contacts;
    }

    private boolean isDemo(UUID userId) {
        return userRepository.findIdsByEmailIn(DemoDataSeeder.DEMO_EMAILS).contains(userId);
    }

    private String displayName(User user) {
        return DisplayNameResolver.resolve(elderProfileRepository, helperProfileRepository, user);
    }

    private Reached sendSms(User elder, EmergencyContact contact, String body) {
        // A number saved without its country could be a stranger's. The SOS then says this contact was not reached.
        String number = PhoneNumbers.toText(contact.getPhone(), elder).orElse(null);
        if (number == null) {
            log.warn("Emergency contact {} has no country code, so no text was sent", contact.getId());
            return Reached.NO;
        }
        return sendSms(number, body);
    }

    /** @return YES when the SMS provider accepted the text; NO when it was suppressed or refused; MAYBE when no answer came */
    private Reached sendSms(String toNumber, String body) {
        if (accountSid.isBlank() || authToken.isBlank() || fromNumber.isBlank()) {
            log.info("Twilio not configured — SMS suppressed (dev mode)");
            return Reached.NO;
        }
        try {
            com.twilio.Twilio.init(accountSid, authToken);
            com.twilio.rest.api.v2010.account.Message.creator(
                    new com.twilio.type.PhoneNumber(toNumber),
                    new com.twilio.type.PhoneNumber(fromNumber),
                    body
            ).create();
            log.info("SMS sent successfully");
            return Reached.YES;
        } catch (Exception e) {
            log.error("Failed to send SMS: {}", reason(e));
            return answerWasLost(e) ? Reached.MAYBE : Reached.NO;
        }
    }

    /** The SMS provider repeats the phone number in its message, so only its error code goes in the log. */
    private static String reason(Exception e) {
        return e instanceof ApiException answer
                ? "status " + answer.getStatusCode() + ", code " + answer.getCode()
                : e.getClass().getSimpleName();
    }

    private static boolean answerWasLost(Exception e) {
        if (e instanceof ApiException answer && answer.getStatusCode() != null) {
            return answer.getStatusCode() == 502 || answer.getStatusCode() == 504;
        }
        Throwable cause = e.getCause();
        boolean neverLeft = cause instanceof ConnectException || cause instanceof UnknownHostException
                || cause instanceof NoRouteToHostException || cause instanceof ConnectTimeoutException;
        return !neverLeft && (e instanceof ApiException || e instanceof ApiConnectionException);
    }
}
