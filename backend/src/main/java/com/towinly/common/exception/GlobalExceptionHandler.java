package com.towinly.common.exception;

import com.fasterxml.jackson.databind.JsonMappingException;
import com.towinly.common.dto.ErrorResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import java.sql.SQLException;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final String UNREADABLE = "We couldn't read that request. Please check the values and try again.";
    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    private static final Map<String, String> SAFE_MESSAGES;
    static {
        SAFE_MESSAGES = new HashMap<>();
        SAFE_MESSAGES.put("Invalid request.",                             "Invalid request.");
        SAFE_MESSAGES.put("Email already registered",                     "Email already registered.");
        SAFE_MESSAGES.put("Username already taken",                       "Username already taken. Please choose another.");
        SAFE_MESSAGES.put("Invalid or expired verification link.",        "Invalid or expired verification link.");
        SAFE_MESSAGES.put("This verification link has expired.",          "This verification link has expired. Please sign up again.");
        SAFE_MESSAGES.put("Invalid or expired reset link.",              "Invalid or expired reset link.");
        SAFE_MESSAGES.put("This reset link has expired.",                "This reset link has expired. Request a new one.");
        SAFE_MESSAGES.put("Invalid or expired code.",                     "Invalid or expired code.");
        SAFE_MESSAGES.put("Too many attempts.",                           "Too many attempts. Try again in 15 minutes.");
        SAFE_MESSAGES.put("Verification code has expired.",               "Verification code has expired. Request a new one.");
        SAFE_MESSAGES.put("Invalid credentials",                          "Invalid credentials.");
        SAFE_MESSAGES.put("Email already registered",                     "Email already registered.");
        SAFE_MESSAGES.put("Please check the phone number.",               "Please check the phone number. Add the country code, like +1 514 555 0123.");
        SAFE_MESSAGES.put("Phone already registered",                     "Phone already registered.");
        SAFE_MESSAGES.put("Guest role must be",                           "Invalid request.");
        // OAuth-specific messages
        SAFE_MESSAGES.put("Session expired. Please sign in with Google",  "Your session expired. Please sign in with Google again.");
        SAFE_MESSAGES.put("Invalid onboarding session.",                  "Your session expired. Please sign in with Google again.");
        SAFE_MESSAGES.put("Username already taken.",                      "Username already taken. Please choose another.");
        SAFE_MESSAGES.put("This phone number is already registered.",     "This phone number is already registered.");
        SAFE_MESSAGES.put("Role must be ELDER, HELPER",                   "Please choose Elder, Helper or Family.");
        SAFE_MESSAGES.put("Username must be",                             "Username must be 3-20 characters: lowercase letters, numbers, underscores only.");
        SAFE_MESSAGES.put("Username already",                             "Username already taken. Please choose another.");
        // Change-password flow
        SAFE_MESSAGES.put("Current password is incorrect.",               "Current password is incorrect.");
        SAFE_MESSAGES.put("New password must be different",               "New password must be different from your current password.");
        SAFE_MESSAGES.put("Please choose a stronger password",            "Please choose a stronger password — that one is too common or easy to guess.");
        SAFE_MESSAGES.put("Please choose a shorter password.",             "Please choose a shorter password.");
        SAFE_MESSAGES.put("Password must be at least 8 characters",       "Password must be at least 8 characters.");
        SAFE_MESSAGES.put("This account uses Google sign-in",             "This account uses Google sign-in, so it has no password to change.");
        SAFE_MESSAGES.put("This account already has a password",          "This account already has a password. Use Change Password instead.");
        // Connection flow
        SAFE_MESSAGES.put("A connection already exists",                  "You already have a pending or active connection with this person.");
        SAFE_MESSAGES.put("Cannot send a connection request to yourself", "You can't send a friend request to yourself.");
        SAFE_MESSAGES.put("Daily connection request limit reached",       "You've sent too many friend requests today. Try again tomorrow.");
        SAFE_MESSAGES.put("You asked this person recently. You can ask again in a few days.", "You asked this person recently. You can ask again in a few days.");
        SAFE_MESSAGES.put("You have reached your limit of friendships. End one first.", "You have reached your limit of friendships. End one first.");
        SAFE_MESSAGES.put("This person has reached their limit of friendships.", "This person has reached their limit of friendships.");
        SAFE_MESSAGES.put("Only active connections can be shared with family", "You can only change this while the friendship is active.");
        SAFE_MESSAGES.put("Location required for discovery", "Please set your location first.");
        SAFE_MESSAGES.put("You are not part of this connection",          "You are not part of this connection.");
        SAFE_MESSAGES.put("Initiator cannot respond",                     "You can't respond to your own request.");
        SAFE_MESSAGES.put("Connection is not pending",                    "This request is no longer pending.");
        SAFE_MESSAGES.put("Only active connections can be ended",         "Only active connections can be ended.");
        SAFE_MESSAGES.put("Friends don't have trust steps",               "Friends don't have trust steps. You can just chat.");
        // Help requests
        SAFE_MESSAGES.put("Only the elder who posted this need", "Only the person who asked for help can do this.");
        SAFE_MESSAGES.put("Only the posting elder", "Only the person who asked for help can do this.");
        SAFE_MESSAGES.put("You can't pick yourself to help", "You can't pick yourself to help. Choosing who comes to help is theirs to decide.");
        SAFE_MESSAGES.put("You look after this request for them", "You look after this request for them, so you can't also answer it yourself.");
        SAFE_MESSAGES.put("Need is not open", "This request is no longer open.");
        SAFE_MESSAGES.put("Cannot withdraw from a need that is no longer open", "This request is no longer open.");
        SAFE_MESSAGES.put("You have already applied to this need", "You have already offered to help with this request.");
        SAFE_MESSAGES.put("Cannot cancel a completed need", "This request is already finished.");
        SAFE_MESSAGES.put("Can only withdraw a pending application", "This offer has already been answered.");
        SAFE_MESSAGES.put("Need must be assigned before it can be completed", "Choose a helper before you mark this as done.");
        // Reunions
        SAFE_MESSAGES.put("At least one guest needs to be coming before the plan.", "At least one guest needs to be coming before the plan.");
        SAFE_MESSAGES.put("The plan has changed. Please read it again.", "The plan has changed. Please read it again.");
        SAFE_MESSAGES.put("At least one guest needs to be coming before you approve the plan.", "At least one guest needs to be coming before you approve the plan.");
        SAFE_MESSAGES.put("This guest is already marked as home.", "This guest is already marked as home.");
        SAFE_MESSAGES.put("The plan needs a day and a place first.", "The plan needs a day and a place first.");
        SAFE_MESSAGES.put("This reunion cannot move on from here.", "This reunion cannot move on from here.");
        SAFE_MESSAGES.put("Only a guest who said they are coming can be checked in.", "Only a guest who said they are coming can be checked in.");
        SAFE_MESSAGES.put("This guest was not checked in on the day.", "This guest was not checked in on the day.");
        SAFE_MESSAGES.put("Every guest who came needs to be home first.", "Every guest who came needs to be home first.");
        SAFE_MESSAGES.put("A reunion can be closed once everyone is on the way home.", "A reunion can be closed once everyone is on the way home.");
        SAFE_MESSAGES.put("This reunion is already over.", "This reunion is already over.");
        SAFE_MESSAGES.put("An organiser can only step down before the day.", "An organiser can only step down before the day.");
        SAFE_MESSAGES.put("This reunion has already moved on. Please open it again.", "This reunion has already moved on. Please open it again.");
        SAFE_MESSAGES.put("A reunion note cannot ask for money or name a bank, card or payment app. Leave money out and try again.", "A reunion note cannot ask for money or name a bank, card or payment app. Leave money out and try again.");
        // Safety and the team page
        SAFE_MESSAGES.put("You cannot report yourself", "You can't report yourself.");
        SAFE_MESSAGES.put("You cannot block yourself", "You can't block yourself.");
        SAFE_MESSAGES.put("We couldn't find that writing", "We couldn't find that. It may have been removed.");
        SAFE_MESSAGES.put("Cannot suspend an admin account", "You can't suspend an admin account.");
        SAFE_MESSAGES.put("Cannot delete your own admin account", "You can't delete your own admin account.");
        SAFE_MESSAGES.put("Cannot delete another admin account", "You can't delete another admin account.");
        // Emergency contacts
        SAFE_MESSAGES.put("That number is already one of your emergency contacts",
                "That number is already one of your emergency contacts.");
        // Family flow
        SAFE_MESSAGES.put("We couldn't find that person",
                "We couldn't find that person. Check the exact username, email, or phone number and try again.");
        SAFE_MESSAGES.put("You can't add yourself as family",         "You can't add yourself as family.");
        SAFE_MESSAGES.put("Only elders can add family members",       "Only elders can add family members.");
        SAFE_MESSAGES.put("A family request already exists",          "You already have a family request or link with this person.");
        SAFE_MESSAGES.put("Family limit reached",                     "You can have up to 5 family members. Remove one before adding another.");
        SAFE_MESSAGES.put("Their family list is full",                "Their family list is full. They need to remove someone first.");
        SAFE_MESSAGES.put("Daily family request limit reached",       "You've sent too many family requests today. Try again tomorrow.");
        SAFE_MESSAGES.put("You are not part of this family link",     "You are not part of this family link.");
        SAFE_MESSAGES.put("You can't respond to your own family request", "You can't respond to your own request.");
        SAFE_MESSAGES.put("This family request is no longer pending", "This request is no longer waiting for an answer.");
        // Consent flow: asking for a power
        SAFE_MESSAGES.put("They already let you do this",             "They already let you do this.");
        SAFE_MESSAGES.put("You've already asked",                     "You've already asked — they haven't decided yet.");
        SAFE_MESSAGES.put("You asked about this recently",            "You asked about this recently — you can ask again in a few days.");
        SAFE_MESSAGES.put("Only the person who sent this request can cancel it",
                "Only the person who sent this request can cancel it.");
        SAFE_MESSAGES.put("This family link has already ended",       "This family link has already ended.");
        SAFE_MESSAGES.put("Only the elder can choose the main contact", "Only the elder can choose their main family contact.");
        SAFE_MESSAGES.put("Only an accepted family member can be the main contact",
                "Only an accepted family member can be the main contact.");
        // What I pass on — the Story box and Letters. Each is already written the way the
        // elder should read it, so the key and the message are the same sentence.
        SAFE_MESSAGES.put("A story is for people to read now",
                "A story is for people to read now. Only a letter can be kept until after you are gone.");
        SAFE_MESSAGES.put("What is kept here was passed on",
                "What is kept here was passed on to the people it was meant for. Nothing can be "
                        + "added, changed or taken down now.");
        SAFE_MESSAGES.put("A letter goes to one person",  "A letter goes to one person, and only that person.");
        SAFE_MESSAGES.put("Please choose the one person", "Please choose the one person this is for.");
        SAFE_MESSAGES.put("Only elders can write on this page", "Only elders can write on this page.");
        // What I pass on — Keyholders. Same again: the sentence the person reads is the one
        // thrown, because every one of these is about somebody's death and a generic
        // "Invalid request." on that screen would be worse than useless.
        SAFE_MESSAGES.put("You can only ask someone who is already on your family list",
                "You can only ask someone who is already on your family list.");
        SAFE_MESSAGES.put("You have already asked that person", "You have already asked that person.");
        SAFE_MESSAGES.put("That has already been answered",     "That has already been answered.");
        SAFE_MESSAGES.put("That person is not holding a key any more",
                "That person is not holding a key any more.");
        SAFE_MESSAGES.put("You can ask up to",                  "You can ask up to 5 people to hold a key.");
        SAFE_MESSAGES.put("That was not asked of you",          "That was not asked of you.");
        SAFE_MESSAGES.put("You are not holding a key",          "You are not holding a key for that person.");
        SAFE_MESSAGES.put("Please answer yes or no",            "Please answer yes or no.");
        SAFE_MESSAGES.put("Please choose who to ask",           "Please choose who to ask.");
        // What I pass on — setting the Sealed box up. Every one of these is something she
        // can act on, on the last screen of a flow about her own death, so each is the
        // sentence she should read rather than a generic refusal.
        SAFE_MESSAGES.put("Please confirm your email address before you set this up",
                "Please confirm your email address before you set this up. One day it is how we "
                        + "would reach you about your box, and we need to know it works.");
        SAFE_MESSAGES.put("Please pick at least three people",
                "Please pick at least three people, and no more than five.");
        SAFE_MESSAGES.put("The number who must agree",
                "The number who must agree has to be at least two, and always fewer than the "
                        + "number of people you picked.");
        SAFE_MESSAGES.put("Please tick both boxes",  "Please tick both boxes to finish.");
        SAFE_MESSAGES.put("Something has changed on this page",
                "Something has changed on this page. Please load it again and try again.");
        SAFE_MESSAGES.put("Your box is not set up yet", "Your box is not set up yet.");
        SAFE_MESSAGES.put("The seven days have passed",
                "The seven days have passed, so this is settled. You can still take anybody's key "
                        + "back whenever you like.");
        SAFE_MESSAGES.put("Your Sealed box is kept shut by your password",
                "Your Sealed box is kept shut by your password, and this account signs in with "
                        + "Google. Please set a password first, then come back.");
        // What I pass on — opening one thing in the Sealed box.
        SAFE_MESSAGES.put("That password was not right",
                "That password was not right. Please try again.");
        // Phone and pictures
        SAFE_MESSAGES.put("Please add your phone number first", "Please add your phone number first.");
        SAFE_MESSAGES.put("That picture could not be read",
                "That picture could not be read. Please try a JPG or PNG photo.");
        SAFE_MESSAGES.put("File type not allowed", "That kind of file is not allowed. Please try a JPG or PNG photo.");
        SAFE_MESSAGES.put("File must have an extension",
                "That kind of file is not allowed. Please try a JPG or PNG photo.");
        // Trust flow
        SAFE_MESSAGES.put("Already at maximum trust level", "You are fully trusted friends. There are no more steps.");
        SAFE_MESSAGES.put("Only the elder can start the next step",       "Only the elder can start the next step. You can accept it once they do.");
        SAFE_MESSAGES.put("You have already confirmed the current trust level", "You have already confirmed this step. Now it is their turn.");
        SAFE_MESSAGES.put("Connection is not paused", "This friendship is not paused.");
        SAFE_MESSAGES.put("Connection is not active", "This friendship is paused or has ended.");
        SAFE_MESSAGES.put("Only the person who started this connection", "Only the person who started this friendship can begin the next step. You can accept it once they do.");
        // Review flow
        SAFE_MESSAGES.put("You cannot review yourself",                   "You can't review yourself.");
        SAFE_MESSAGES.put("You have already reviewed this service",       "You've already reviewed this.");
        SAFE_MESSAGES.put("You can only review users from needs",         "You can only review someone you've actually helped or been helped by.");
        SAFE_MESSAGES.put("You can only review the other person",         "You can only review the other person from that request.");
        SAFE_MESSAGES.put("You can only review people you've connected",  "You can only review people you're connected with.");
        SAFE_MESSAGES.put("You can review each other once you're fully trusted",
                "You can leave a review once you're fully trusted friends.");
        SAFE_MESSAGES.put("Please use 80 or less.", "Please use 80 or less.");
    }

    /**
     * The few refusals whose own text is already exactly what the person should read, and
     * which carry a real value inside them — a date — so no fixed sentence in the allowlist
     * above could stand in for one without losing the part that makes it useful.
     *
     * <p>Kept to prefixes that are written as constants in the code that throws them, never a
     * general pass-through: everything else stays on the allowlist, because an exception
     * message is otherwise the last place internal detail leaks from.
     */
    private static final List<String> SAY_IT_AS_THROWN = List.of(
            // SealedBoxService.frozenMessage — "…stays shut until 12 August…". The date is the
            // whole point: it is what tells an elder her box is safe rather than broken, and
            // when it will open again.
            "You changed your password recently. For your safety your Sealed box stays shut until ",
            // AccountService.cannotDeleteAfterRelease — "…write to sealedbox@example.org." The
            // address is the whole point: a bereaved relative told only "no" concludes the app
            // has eaten their mother's words, so the sentence has to carry somewhere to go.
            "What was on this account has been passed on to the people it was meant for, and it "
                    + "cannot be taken back now. ",
            // ReleaseGate.boxCannotBeOpened — "…write to sealedbox@example.org." Same reason: this
            // is the likeliest wall a family meets while genuinely trying to reach what she left
            // them, and a refusal with no next step reads as the app having swallowed it.
            "This box was passed on to the people it was meant for, so it cannot be opened here "
                    + "any more. ");

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleIllegalArgument(IllegalArgumentException ex) {
        log.warn("{}", kindAndPlace(ex));
        // Missing resources ("User not found", "Need not found: <id>") are 404s,
        // not bad requests. These lookups are keyed by the JWT user id or an
        // unguessable UUID, so the status code enables no enumeration.
        if (ex.getMessage() != null && ex.getMessage().toLowerCase().contains("not found")) {
            return ResponseEntity.status(404)
                    .body(new ErrorResponse("We couldn't find that. It may have been removed.",
                            404, LocalDateTime.now()));
        }
        if (ex.getMessage() != null && SAY_IT_AS_THROWN.stream().anyMatch(ex.getMessage()::startsWith)) {
            return ResponseEntity.badRequest()
                    .body(new ErrorResponse(ex.getMessage(), 400, LocalDateTime.now()));
        }
        // The website tells a used reset link apart from a refused password by this.
        String code = ex.getMessage() != null && ex.getMessage().startsWith("Invalid or expired reset link")
                ? "RESET_LINK" : null;
        String safe = SAFE_MESSAGES.entrySet().stream()
                .filter(e -> ex.getMessage() != null && ex.getMessage().startsWith(e.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse("Invalid request.");
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(safe, 400, LocalDateTime.now(), code));
    }

    @ExceptionHandler(RateLimitException.class)
    public ResponseEntity<ErrorResponse> handleRateLimit(RateLimitException ex) {
        log.warn("RateLimitException: {}", ex.getMessage());
        return ResponseEntity.status(429)
                .body(new ErrorResponse(ex.getMessage(), 429, LocalDateTime.now(), ex.getCode()));
    }

    @ExceptionHandler(ForbiddenException.class)
    public ResponseEntity<ErrorResponse> handleForbidden(ForbiddenException ex) {
        // Business-level "you may not do this" (e.g. helper flipping an elder-only
        // switch). Message is written user-facing at the throw site.
        log.warn("ForbiddenException: {}", ex.getMessage());
        return ResponseEntity.status(403)
                .body(new ErrorResponse(ex.getMessage(), 403, LocalDateTime.now()));
    }

    @ExceptionHandler(com.towinly.passon.exception.SealedBoxUnavailableException.class)
    public ResponseEntity<ErrorResponse> handleSealedBoxUnavailable(
            com.towinly.passon.exception.SealedBoxUnavailableException ex) {
        // The Sealed box could not be operated — no master key, a bad one, or a row wrapped
        // by a key version this build does not hold. The real reason is already logged at
        // the throw site; the elder only ever sees the plain line, and every sealed write
        // is refused rather than stored in a form nobody could decrypt later.
        log.error("Sealed box unavailable: {}", ex.getMessage());
        return ResponseEntity.status(503)
                .body(new ErrorResponse(ex.getMessage(), 503, LocalDateTime.now()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.isBindingFailure() ? UNREADABLE : e.getDefaultMessage())
                .distinct()
                .collect(Collectors.collectingAndThen(Collectors.toList(), GlobalExceptionHandler::asSentences));
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(message, 400, LocalDateTime.now()));
    }

    /** One problem reads as it was written. Several become one sentence each. */
    private static String asSentences(java.util.List<String> problems) {
        if (problems.size() == 1) return problems.get(0);
        return problems.stream().map(p -> p.endsWith(".") ? p : p + ".").collect(Collectors.joining(" "));
    }

    @ExceptionHandler(org.springframework.http.converter.HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(
            org.springframework.http.converter.HttpMessageNotReadableException ex) {
        // Malformed JSON or a wrong-typed field (e.g. a text latitude) is a client
        // mistake, not a server fault. Without this it would fall through to the
        // RuntimeException handler below and surface as a 500.
        log.warn("Unreadable request body: {}", kindAndField(ex.getCause() == null ? ex : ex.getCause()));
        return ResponseEntity.badRequest()
                .body(new ErrorResponse("We couldn't read that request. Please check the values and try again.",
                        400, LocalDateTime.now()));
    }

    /** Text where a list belongs is a caller's mistake; an answer of ours that cannot be written is not. */
    @ExceptionHandler(org.springframework.http.converter.HttpMessageConversionException.class)
    public ResponseEntity<ErrorResponse> handleUnfittingBody(
            org.springframework.http.converter.HttpMessageConversionException ex) {
        boolean theirs = ex.getCause() instanceof com.fasterxml.jackson.core.JsonProcessingException wrong
                && wrong.getProcessor() instanceof com.fasterxml.jackson.core.JsonParser;
        return theirs ? refuse(ex, 400, UNREADABLE) : handleRuntime(ex);
    }

    /** Text holding a zero character, which the database cannot keep. */
    @ExceptionHandler(org.hibernate.exception.DataException.class)
    public ResponseEntity<ErrorResponse> handleUnstorableText(org.hibernate.exception.DataException ex) {
        return "22021".equals(ex.getSQLState()) ? refuse(ex, 400, UNREADABLE) : handleRuntime(ex);
    }

    @ExceptionHandler({
            MethodArgumentTypeMismatchException.class,
            org.springframework.web.bind.MissingServletRequestParameterException.class,
            org.springframework.web.multipart.support.MissingServletRequestPartException.class,
            org.springframework.web.multipart.MultipartException.class,
            org.springframework.data.mapping.PropertyReferenceException.class})
    public ResponseEntity<ErrorResponse> handleUnreadableValue(Exception ex) {
        return refuse(ex, 400, UNREADABLE);
    }

    @ExceptionHandler(org.springframework.dao.InvalidDataAccessApiUsageException.class)
    public ResponseEntity<ErrorResponse> handleImpossiblePage(org.springframework.dao.InvalidDataAccessApiUsageException ex,
            jakarta.servlet.http.HttpServletRequest request) {
        // Only a sort the caller typed can make one of our own queries unreadable.
        boolean badPageOrSort = String.valueOf(ex.getMessage()).contains("offset exceeds")
                || request.getParameter("sort") != null;
        return badPageOrSort ? refuse(ex, 400, UNREADABLE) : handleRuntime(ex);
    }

    @ExceptionHandler(org.springframework.web.servlet.resource.NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoSuchPage(Exception ex) {
        return refuse(ex, 404, "We couldn't find that. It may have been removed.");
    }

    @ExceptionHandler(org.springframework.web.HttpRequestMethodNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleWrongMethod(Exception ex) {
        return refuse(ex, 405, "That action isn't available here.");
    }

    @ExceptionHandler(org.springframework.web.multipart.MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleTooBig(Exception ex) {
        return refuse(ex, 413, "That file is too big. Please choose a smaller one.");
    }

    @ExceptionHandler(org.springframework.web.HttpMediaTypeNotSupportedException.class)
    public ResponseEntity<ErrorResponse> handleWrongFormat(Exception ex) {
        return refuse(ex, 415, UNREADABLE);
    }

    private static ResponseEntity<ErrorResponse> refuse(Exception ex, int status, String message) {
        log.warn("{} answered {}", kindAndField(ex), status);
        return ResponseEntity.status(status).body(new ErrorResponse(message, status, LocalDateTime.now()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleIllegalState(IllegalStateException ex) {
        // Business-rule / authorization-state guards (e.g. "Not a participant",
        // "Can only message an active connection") — a 409, not an opaque 500.
        log.warn("{}", kindAndPlace(ex));
        String msg = ex.getMessage() != null ? ex.getMessage() : "That action isn't allowed right now.";
        return ResponseEntity.status(409)
                .body(new ErrorResponse(msg, 409, LocalDateTime.now()));
    }

    @ExceptionHandler(org.springframework.dao.DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleDataIntegrity(org.springframework.dao.DataIntegrityViolationException ex) {
        log.warn("DataIntegrityViolationException: {}", databaseError(ex));
        String msg = duplicateMessage(ex.getMessage());
        return ResponseEntity.badRequest()
                .body(new ErrorResponse(msg, 400, LocalDateTime.now()));
    }

    /**
     * A second identical tap that slipped past the service checks lands on a unique
     * constraint. Say what already happened in plain words, by constraint name,
     * instead of the database's "duplicate value".
     */
    private static final java.util.Map<String, String> DUPLICATE_MESSAGES = java.util.Map.of(
            "unique_application", "You have already offered to help with this request.",
            "unique_family_link", "That family request has already been sent.",
            "uq_family_power_request_pending", "That request is already waiting for an answer.",
            "uq_keyholder", "You have already asked this person.",
            "uq_user_blocks_pair", "You have already blocked this person.",
            "user_streaks_user_id_key", "You're already checked in for today.");

    static String duplicateMessage(String detail) {
        if (detail != null) {
            for (java.util.Map.Entry<String, String> e : DUPLICATE_MESSAGES.entrySet()) {
                if (detail.contains(e.getKey())) return e.getValue();
            }
            if (detail.contains("users_phone_key")) return "That phone number is already in use by another account.";
            if (detail.contains("not-null constraint")) return "Something is missing. Please fill in every box and try again.";
            if (detail.contains("value too long")) return "That text is too long. Please make it shorter.";
            if (!detail.contains("duplicate key")) return "We couldn't save that. Please check it and try again.";
        }
        return "A duplicate value already exists.";
    }

    @ExceptionHandler(RuntimeException.class)
    public ResponseEntity<ErrorResponse> handleRuntime(RuntimeException ex) {
        // Log the real cause server-side, but never echo internal exception text
        // (stack-trace fragments, SQL, NPE messages) back to the client.
        log.error("Unhandled RuntimeException", withoutMessage(ex));
        return ResponseEntity.status(500)
                .body(new ErrorResponse("Something went wrong. Please try again.", 500, LocalDateTime.now()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneral(Exception ex) {
        log.error("Unhandled exception", withoutMessage(ex));
        return ResponseEntity.internalServerError()
                .body(new ErrorResponse("Something went wrong. Please try again.", 500, LocalDateTime.now()));
    }

    // An error's own message often quotes what somebody typed, so the log gets the kind of
    // error and where it happened, never that message.

    private static String kindAndPlace(Throwable ex) {
        return ex.getClass().getSimpleName() + Arrays.stream(ex.getStackTrace())
                .filter(step -> step.getClassName().startsWith("com.towinly."))
                .findFirst().map(step -> " at " + step).orElse("");
    }

    private static String kindAndField(Throwable ex) {
        String field = "";
        if (ex instanceof JsonMappingException unread) {
            field = unread.getPath().stream().map(GlobalExceptionHandler::fieldName).collect(Collectors.joining("."));
        } else if (ex instanceof MethodArgumentTypeMismatchException wrongType) {
            field = wrongType.getName();
        }
        return ex.getClass().getSimpleName() + (field.isEmpty() ? "" : " in " + field);
    }

    /** A key somebody chose is as private as a value. */
    private static String fieldName(JsonMappingException.Reference step) {
        if (step.getFieldName() == null) return "[" + step.getIndex() + "]";
        return step.getFrom() instanceof Map ? "*" : step.getFieldName();
    }

    /** A broken rule is named by its constraint or column. Every other database error may quote the value. */
    private static String databaseError(org.springframework.dao.DataIntegrityViolationException ex) {
        Throwable cause = ex.getMostSpecificCause();
        if (!(cause instanceof SQLException refused) || refused.getSQLState() == null) return kindAndPlace(cause);
        return refused.getSQLState().startsWith("23") ? refused.getMessage() : "SQL state " + refused.getSQLState();
    }

    /** The same error for the log: every kind and every place, without the messages. */
    private static Throwable withoutMessage(Throwable ex) {
        Throwable cause = ex.getCause();
        Throwable copy = new Throwable(ex.getClass().getName(), cause == null ? null : withoutMessage(cause));
        copy.setStackTrace(ex.getStackTrace());
        return copy;
    }
}
