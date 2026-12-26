package com.towinly.connection.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.enums.UserRole;
import com.towinly.common.exception.ForbiddenException;
import com.towinly.common.messaging.ConnectionEvent;
import com.towinly.common.messaging.ConnectionEventProducer;
import com.towinly.common.repository.UserRepository;
import com.towinly.connection.dto.ConnectionRequest;
import com.towinly.connection.dto.ConnectionResponse;
import com.towinly.connection.dto.RespondToConnectionRequest;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.messaging.repository.MessageRepository;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.profile.entity.ElderProfile;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.block.service.BlockService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class ConnectionService {

    private static final int ASK_AGAIN_AFTER_DAYS = 7;
    private static final int MAX_REQUESTS_PER_DAY = 10;

    // The list callers (dashboards, inbox) filter the whole array client-side, so the
    // default page has to clear a user's own hard limits: 20 active connections for a
    // helper plus pending requests. Pass ?page=&size= to walk further back.
    // Generous on purpose: the batched read is a fixed 3 queries regardless of size, so
    // this only bounds a pathological payload. Live connections are ordered ahead of
    // terminal ones (see ConnectionRepository.findAllByUser), so no real user's active
    // conversations are ever truncated — only very long DECLINED/ENDED history is.
    public static final int DEFAULT_PAGE_SIZE = 100;

    private int activeLimit(User user) {
        return switch (user.getRole()) {
            case HELPER -> 20;
            case ELDER  -> 10;
            case BOTH   -> 10;
            default     -> Integer.MAX_VALUE;
        };
    }

    private void enforceActiveLimit(User user, UUID callerId) {
        // FAMILY-type connections (Step 4) are coordination-only and never eat
        // into anyone's elder/helper capacity.
        // A paused friendship keeps its place, so the limit still holds when it resumes.
        int active = (int) java.util.stream.Stream.of(ConnectionStatus.ACTIVE, ConnectionStatus.PAUSED)
                .flatMap(status -> connectionRepository.findByUserAndStatus(user.getId(), status).stream())
                .filter(c -> com.towinly.common.enums.ConnectionType.earnsTrust(c.getType()))
                .count();
        int limit  = activeLimit(user);
        if (active >= limit) {
            throw new IllegalArgumentException(user.getId().equals(callerId)
                    ? "You have reached your limit of friendships. End one first."
                    : "This person has reached their limit of friendships.");
        }
    }

    private final ConnectionRepository connectionRepository;
    private final UserRepository userRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final Optional<ConnectionEventProducer> eventProducer;
    private final MessageRepository messageRepository;
    private final com.towinly.common.service.TrustScoreService trustScoreService;
    private final com.towinly.common.service.S3Service s3Service;
    private final ConnectionTypes connectionTypes;
    private final PairRows pairs;
    private final BlockService blockService;
    private final com.towinly.reunion.service.ReunionOrganiserAccess organiserAccess;
    private final com.towinly.family.service.FamilyStandingService familyStandingService;

    @Transactional
    public ConnectionResponse sendRequest(UUID senderId, ConnectionRequest request) {
        if (senderId.equals(request.getTargetUserId())) {
            throw new IllegalArgumentException("Cannot send a connection request to yourself");
        }

        organiserAccess.holdPeople(List.of(senderId, request.getTargetUserId()));
        // Two people asking each other at the same moment would both find no live
        // row and insert (A,B) and (B,A). One lock per pair, either way round.
        // Read as a list, not one row: a pair legitimately ends up with two rows
        // (see ConnectionRepository.findAllBetweenUsers), and the single-row read
        // 500'd here — on the very request that would have repaired the relationship.
        List<Connection> pairRows = pairs.hold(senderId, request.getTargetUserId());

        User sender = getUser(senderId);
        User target = getUser(request.getTargetUserId());

        // Step 4: a pair that already holds an ACTIVE family link is always typed
        // FAMILY (a daughter helping her own mother earns no points), and FAMILY
        // connections skip capacity limits and the score-based head start.
        com.towinly.common.enums.ConnectionType type = connectionTypes.between(sender, target, request.getType());
        // The chat of a family link that has ended is closed, so it does not count as a friendship.
        boolean liveRowExists = pairRows.stream()
                .anyMatch(c -> c.getStatus() == ConnectionStatus.PENDING
                        || (PairRows.lasts(c) && (c.getType() != com.towinly.common.enums.ConnectionType.FAMILY
                                || type == com.towinly.common.enums.ConnectionType.FAMILY
                                || familyStandingService.standsBetween(sender, target))));
        if (liveRowExists) {
            throw new IllegalArgumentException("A connection already exists between these users");
        }

        // HARD-106: a block in either direction ends the conversation before it
        // starts. Checked after the existing-connection rule so a connected pair gets
        // the same answer with or without a block; the blocked person is never told.
        if (target.isSuspended() || blockService.isHidden(senderId, target.getId())) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }

        boolean saidNoRecently = pairRows.stream()
                .anyMatch(c -> c.getStatus() == ConnectionStatus.DECLINED
                        && c.getInitiatedBy().getId().equals(senderId)
                        && c.getUpdatedAt() != null
                        && c.getUpdatedAt().isAfter(LocalDateTime.now().minusDays(ASK_AGAIN_AFTER_DAYS)));
        if (saidNoRecently) {
            throw new IllegalArgumentException("You asked this person recently. You can ask again in a few days.");
        }

        // FAMILY and PEER (elder↔elder, helper↔helper) friendships earn no trust, so
        // they skip the capacity limit and the head start alike.
        boolean earnsTrust = com.towinly.common.enums.ConnectionType.earnsTrust(type);

        if (earnsTrust) {
            enforceActiveLimit(sender, senderId);
            enforceActiveLimit(target, senderId);
        }

        long recentCount = connectionRepository.countRequestsSince(senderId, LocalDateTime.now().minusDays(1));
        if (recentCount >= MAX_REQUESTS_PER_DAY) {
            throw new IllegalArgumentException("Daily connection request limit reached");
        }

        int senderScore = sender.getTrustScore() != null ? (int) Math.round(sender.getTrustScore()) : 0;
        TrustLevel startLevel = TrustLevel.DISCOVERED;
        // A score alone can be built up between friends. The head start also needs a checked ID.
        if (earnsTrust && sender.getVerificationStatus() == com.towinly.common.enums.VerificationStatus.VERIFIED) {
            if (senderScore >= 71) startLevel = TrustLevel.VERIFIED;
            else if (senderScore >= 51) startLevel = TrustLevel.PHONE_CALL;
        }

        // Asking again after a no, or after a friendship ended, starts over on the pair's own
        // row: the table allows one per direction, and nothing earned before carries across.
        // A closed family chat is left alone until the yes: a request must not open its messages.
        Connection connection = finishedRow(pairRows, senderId)
                .orElseGet(() -> newRow(pairRows, sender, target));
        connection.setType(type);
        connection.setStatus(ConnectionStatus.PENDING);
        connection.setInitiatedBy(sender);
        connection.setCreatedAt(LocalDateTime.now());
        connection.setRequestMessage(request.getRequestMessage());
        connection.setCurrentTrustLevel(startLevel);
        connection.setBankedTrustLevel(null);
        connection.setSharedWithFamily(false);
        connection.setIsPausedBy(null);
        connection.resetConfirmations();
        connection.setConfirmedByUser(senderId, true);

        Connection saved = connectionRepository.save(connection);
        eventProducer.ifPresent(p -> p.send(ConnectionEvent.builder()
                .type(ConnectionEvent.Type.REQUEST_SENT)
                .connectionId(saved.getId())
                .senderId(senderId)
                .recipientId(target.getId())
                .build()));
        return toResponse(saved, senderId);
    }

    private static Optional<Connection> finishedRow(List<Connection> pairRows, UUID senderId) {
        return pairRows.stream()
                .filter(c -> !PairRows.lasts(c))
                .min(java.util.Comparator.comparing(c -> !c.getUserA().getId().equals(senderId)));
    }

    private static Connection newRow(List<Connection> pairRows, User sender, User target) {
        boolean taken = pairRows.stream().anyMatch(c -> c.getUserA().getId().equals(sender.getId()));
        return Connection.builder().userA(taken ? target : sender).userB(taken ? sender : target).build();
    }

    @Transactional
    public ConnectionResponse respond(UUID responderId, UUID connectionId, RespondToConnectionRequest request) {
        // An accept and a decline racing on one request must not both pass "is it pending".
        List<Connection> pairRows = holdPairOf(connectionId);
        Connection connection = getConnection(connectionId);

        if (!connection.isParticipant(responderId)) {
            throw new IllegalArgumentException("You are not part of this connection");
        }
        if (connection.getInitiatedBy().getId().equals(responderId)) {
            throw new IllegalArgumentException("Initiator cannot respond to their own request");
        }
        if (connection.getStatus() != ConnectionStatus.PENDING) {
            throw new IllegalArgumentException("Connection is not pending");
        }
        // HARD-106: a request that predates a block cannot be answered across it;
        // accepting would hand the blocker a friendship they never agreed to.
        if (blockService.isHidden(connection.getUserA().getId(), connection.getUserB().getId())) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }

        if (Boolean.TRUE.equals(request.getAccept()) && connection.getOtherUser(responderId).isSuspended()) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }

        Connection saved;
        ConnectionEvent.Type eventType;
        if (Boolean.TRUE.equals(request.getAccept())) {
            saved = becomeFriends(connection, pairRows, responderId);
            // A new active customer = the first "Connected" rooting point for both sides.
            trustScoreService.recalculateAll(saved.getUserA().getId(), saved.getUserB().getId());
            eventType = ConnectionEvent.Type.REQUEST_ACCEPTED;
        } else {
            connection.setStatus(ConnectionStatus.DECLINED);
            saved = connectionRepository.save(connection);
            eventType = ConnectionEvent.Type.REQUEST_DECLINED;
        }

        final ConnectionEvent.Type emitType = eventType;
        eventProducer.ifPresent(p -> p.send(ConnectionEvent.builder()
                .type(emitType)
                .connectionId(saved.getId())
                .senderId(responderId)
                .recipientId(connection.getInitiatedBy().getId())
                .build()));
        return toResponse(saved, responderId);
    }

    /**
     * A yes to this request. When the pair already has a chat, that row stays theirs: a
     * friendship is left as it is, and a family chat becomes the friendship that was asked for.
     */
    private Connection becomeFriends(Connection asked, List<Connection> pairRows, UUID responderId) {
        com.towinly.common.enums.ConnectionType type =
                asked.getType() == com.towinly.common.enums.ConnectionType.FAMILY
                        ? connectionTypes.between(asked.getUserA(), asked.getUserB(), asked.getType())
                        : asked.getType();
        Connection kept = PairRows.chat(pairRows).orElse(asked);
        boolean alreadyThat = kept != asked
                && (kept.getType() != com.towinly.common.enums.ConnectionType.FAMILY || kept.getType() == type);
        if (!alreadyThat) {
            // FAMILY-type connections never consume capacity: sendRequest already
            // skips the cap for them, and accepting must not re-impose it.
            if (com.towinly.common.enums.ConnectionType.earnsTrust(type)) {
                enforceActiveLimit(asked.getUserA(), responderId);
                enforceActiveLimit(asked.getUserB(), responderId);
            }
            kept.setType(type);
            kept.setInitiatedBy(asked.getInitiatedBy());
            kept.setRequestMessage(asked.getRequestMessage());
            kept.setCurrentTrustLevel(asked.getCurrentTrustLevel());
            kept.setBankedTrustLevel(null);
            kept.setSharedWithFamily(false);
            kept.resetConfirmations();
        }
        kept.setStatus(ConnectionStatus.ACTIVE);
        kept.setIsPausedBy(null);
        Connection saved = connectionRepository.save(kept);
        pairs.keepOnly(kept, pairRows);
        return saved;
    }

    /** Waits for both people and for their friendship, then reads every row the two have. */
    private List<Connection> holdPairOf(UUID connectionId) {
        List<UUID> people = connectionRepository.findPeopleIn(connectionId);
        organiserAccess.holdPeople(people);
        return people.size() == 2 ? pairs.hold(people.get(0), people.get(1)) : List.of();
    }

    @Transactional
    public void endConnection(UUID userId, UUID connectionId) {
        List<Connection> pairRows = holdPairOf(connectionId);
        Connection connection = getConnection(connectionId);
        if (!connection.isParticipant(userId)) {
            throw new IllegalArgumentException("You are not part of this connection");
        }
        if (connection.getStatus() != ConnectionStatus.ACTIVE && connection.getStatus() != ConnectionStatus.PAUSED) {
            throw new IllegalArgumentException("Only active connections can be ended");
        }
        connection.setStatus(ConnectionStatus.ENDED);
        connection.setIsPausedBy(null);
        connectionRepository.save(connection);
        // Ending it closes contact, so a second open row from before goes with it.
        pairs.keepChat(connection, pairRows);
        organiserAccess.releaseIfNoLongerAllowed(connection.getUserA().getId(), connection.getUserB().getId());

        // Customer is no longer active — drop their points from both scores.
        trustScoreService.recalculateAll(connection.getUserA().getId(), connection.getUserB().getId());
    }

    /**
     * US-006: the elder participant chooses, per friendship, whether their linked
     * family can see it. Elder seat = role ELDER/BOTH (same rule as FamilyService);
     * the helper side of the connection gets a 403, never a silent no-op.
     *
     * Gated like its siblings respond and getMyConnections: the switch is a write on
     * a LIVE friendship, and never across a block. It used to check participation and
     * the elder seat and nothing more, which left two holes. It answers with a full
     * ConnectionResponse, newest message preview included, so it was a second door
     * onto the content SEC-03 closed on the messaging side; and it wrote the family
     * switch on a request that had been declined or a friendship that was over.
     *
     * The refusal stops the write and nothing else. sharedWithFamily is never flipped
     * off here and no family read path is touched, so a friendship the elder had
     * already shared stays on their family's screens after a block. A block is contact
     * control between the two people in it, never a way for one of them to blind the
     * family watching over the elder.
     */
    @Transactional
    public ConnectionResponse setFamilyVisibility(UUID callerId, UUID connectionId, boolean shared) {
        connectionRepository.lockUntilCommit(com.towinly.common.persistence.AdvisoryLocking.key("connection", connectionId));
        Connection connection = getConnection(connectionId);
        if (!connection.isParticipant(callerId)) {
            throw new IllegalArgumentException("You are not part of this connection");
        }
        User caller = connection.getUserA().getId().equals(callerId)
                ? connection.getUserA() : connection.getUserB();
        boolean elderSeat = caller.getRole() == UserRole.ELDER || caller.getRole() == UserRole.BOTH;
        if (!elderSeat) {
            throw new ForbiddenException("Only the elder can choose whether family sees this friendship");
        }
        // Only a live friendship has a family view to switch. A paused one is absent
        // from the family journey (ACTIVE and shared, both) until it resumes, and a
        // declined or ended one has nothing left to show. Same words as endConnection.
        if (connection.getStatus() != ConnectionStatus.ACTIVE) {
            throw new IllegalArgumentException("Only active connections can be shared with family");
        }
        // HARD-106, in the order respond uses: the rules that answer the same with or
        // without a block go first, so a refusal here never tells anyone a block exists.
        if (blockService.isHidden(connection.getUserA().getId(), connection.getUserB().getId())) {
            throw new IllegalStateException(BlockService.NOT_AVAILABLE);
        }
        connection.setSharedWithFamily(shared);
        return toResponse(connectionRepository.save(connection), callerId);
    }

    /** A yes to them is refused, so the question is not shown while they are suspended. */
    private static boolean askedByASuspendedPerson(Connection c, UUID userId) {
        return c.getStatus() == ConnectionStatus.PENDING
                && !c.getInitiatedBy().getId().equals(userId) && c.getOtherUser(userId).isSuspended();
    }

    public List<ConnectionResponse> getMyConnections(UUID userId, ConnectionStatus status) {
        return getMyConnections(userId, status, PageRequest.of(0, DEFAULT_PAGE_SIZE));
    }

    public List<ConnectionResponse> getMyConnections(UUID userId, ConnectionStatus status, Pageable pageable) {
        // HARD-106: anyone hidden by a block, in either direction, leaves the list
        // here at the source, so the inbox, the header count and the navbar poll all
        // agree. The row itself stays; unblocking brings it back untouched. Pages are
        // counted after the filter, from the first row, so no page skips or repeats anyone.
        Set<UUID> hidden = blockService.hiddenFor(userId);
        long upToHere = pageable.getOffset() + pageable.getPageSize() + hidden.size();
        Pageable wide = PageRequest.of(0, (int) Math.min(upToHere, Integer.MAX_VALUE));
        List<Connection> fetched = (status != null)
                ? connectionRepository.findByUserAndStatus(userId, status, wide)
                : connectionRepository.findAllByUser(userId, wide);
        List<Connection> connections = fetched.stream()
                .filter(c -> !hidden.contains(c.getOtherUser(userId).getId()) && !askedByASuspendedPerson(c, userId))
                .skip(pageable.getOffset())
                .limit(pageable.getPageSize())
                .collect(Collectors.toList());

        // A few queries for the whole page — the inbox, the Messages header and the
        // navbar poll all land here, so it must never be one lookup per row.
        Map<UUID, Object[]> lastMessages = lastMessageMap(connections);
        Map<UUID, Long> unreadCounts = unreadCountMap(connections, userId);
        Map<UUID, Object[]> profiles = profileCardMap(connections, userId);
        Set<UUID> openToFamily = openToFamily(connections, unreadCounts);

        return connections.stream()
                .map(c -> toResponse(c, userId, lastMessages, unreadCounts, profiles, openToFamily))
                .collect(Collectors.toList());
    }

    // The empty case is a HashMap, not Map.of(): a connection that is not persisted yet
    // has a null id, and Map.of().get(null) throws.

    /** Newest message of every connection in the list, in one query — never one lookup per row. */
    private Map<UUID, Object[]> lastMessageMap(Collection<Connection> connections) {
        Set<UUID> connectionIds = connectionIds(connections);
        if (connectionIds.isEmpty()) return new HashMap<>();
        return messageRepository.findLatestByConnectionIds(connectionIds, com.towinly.common.enums.MessageChannel.MAIN).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> row, (a, b) -> a));
    }

    /** Unread count of every connection in the list, in one grouped query. */
    private Map<UUID, Long> unreadCountMap(Collection<Connection> connections, UUID viewerUserId) {
        Set<UUID> connectionIds = connectionIds(connections);
        if (connectionIds.isEmpty()) return new HashMap<>();
        return messageRepository.countUnreadByConnectionIds(connectionIds, viewerUserId, com.towinly.common.enums.MessageChannel.MAIN).stream()
                .collect(Collectors.toMap(row -> (UUID) row[0], row -> (Long) row[1]));
    }

    /** The rows family may write in, asked only where it changes the card: an early friendship, or a family chat with something unread. */
    private Set<UUID> openToFamily(Collection<Connection> connections, Map<UUID, Long> unreadCounts) {
        return familyStandingService.familyMayWriteIn(connections.stream()
                .filter(c -> waitsForMessaging(c)
                        || (isFamilyChat(c) && unreadCounts.containsKey(c.getId())))
                .toList());
    }

    private static boolean isFamilyChat(Connection connection) {
        return connection.getType() == com.towinly.common.enums.ConnectionType.FAMILY;
    }

    /** Name/photo/age of every other user in the list: one query per profile table. */
    private Map<UUID, Object[]> profileCardMap(Collection<Connection> connections, UUID viewerUserId) {
        Set<UUID> otherUserIds = connections.stream()
                .map(c -> c.getOtherUser(viewerUserId).getId())
                .collect(Collectors.toSet());
        if (otherUserIds.isEmpty()) return new HashMap<>();

        Map<UUID, Object[]> cards = new HashMap<>();
        helperProfileRepository.findProfileCardsByUserIds(otherUserIds)
                .forEach(row -> cards.put((UUID) row[0], row));
        // Elder wins when a BOTH user has both profiles — same precedence as the
        // single-row resolvers below.
        elderProfileRepository.findProfileCardsByUserIds(otherUserIds)
                .forEach(row -> cards.put((UUID) row[0], row));
        return cards;
    }

    private Set<UUID> connectionIds(Collection<Connection> connections) {
        return connections.stream()
                .map(Connection::getId)
                .filter(java.util.Objects::nonNull)
                .collect(Collectors.toSet());
    }

    private ConnectionResponse toResponse(Connection connection, UUID viewerUserId) {
        List<Connection> one = List.of(connection);
        Map<UUID, Long> unreadCounts = unreadCountMap(one, viewerUserId);
        return toResponse(connection, viewerUserId,
                lastMessageMap(one), unreadCounts, profileCardMap(one, viewerUserId), openToFamily(one, unreadCounts));
    }

    private ConnectionResponse toResponse(Connection connection, UUID viewerUserId,
                                          Map<UUID, Object[]> lastMessages,
                                          Map<UUID, Long> unreadCounts,
                                          Map<UUID, Object[]> profiles,
                                          Set<UUID> openToFamily) {
        User other = connection.getOtherUser(viewerUserId);
        // Rows are [userId, name, photoUrl, age]; no profile row (e.g. FAMILY-role
        // users) = fall back to their proper name, never straight to the email.
        Object[] card = profiles.get(other.getId());
        String otherName = card != null ? (String) card[1] : plainName(other);

        // SEC-02: the phone number is shared only on an ACCEPTED connection. The
        // score head-start builds a PENDING request at PHONE_CALL level, so a
        // trust-level check alone leaked the target's phone before they ever
        // accepted (and kept leaking on DECLINED/ENDED). ACTIVE and PAUSED are
        // the accepted states; every other status hides the phone.
        boolean accepted = connection.getStatus() == ConnectionStatus.ACTIVE
                || connection.getStatus() == ConnectionStatus.PAUSED;
        // FAMILY rows never unlock the phone, exactly as ProfileService.socialsUnlocked
        // and PassOnVisibilityService read the same question. A FAMILY row is a
        // coordination chat that earns no rungs of its own, but it can still CARRY a
        // high rung: FamilyStandingService reopens a terminal row by stamping it
        // FAMILY + ACTIVE and keeps an ENDED row's earned rung. Without this filter,
        // a family member tapping Message on a standing re-served a helper's phone
        // number from a friendship that helper had explicitly ended.
        boolean phoneUnlocked = accepted
                && com.towinly.common.enums.ConnectionType.earnsTrust(connection.getType())
                && connection.getCurrentTrustLevel().getValue() >= TrustLevel.PHONE_CALL.getValue();

        // Rows are [connectionId, content, createdAt].
        Object[] last = lastMessages.get(connection.getId());
        String content = last != null ? (String) last[1] : null;
        String preview = content == null ? null
                : (content.length() > 60 ? content.substring(0, 57) + "…" : content);
        java.time.LocalDateTime lastAt = last != null ? (java.time.LocalDateTime) last[2] : null;
        // A closed family chat cannot be opened, so its unread mark could never be cleared.
        int unread = isFamilyChat(connection) && !openToFamily.contains(connection.getId()) ? 0
                : unreadCounts.getOrDefault(connection.getId(), 0L).intValue();

        // A helper looking at a family member's chat sees whose family they are, so
        // a message from Sarah reads "Sarah (Margaret's family)" and never a stranger.
        // A FAMILY↔helper chat records "Family of <elder>" when it is first opened;
        // a parent↔family chat carries no such note, so no label appears there.
        String otherContext = null;
        if (connection.getType() == com.towinly.common.enums.ConnectionType.FAMILY
                && other.getRole() == UserRole.FAMILY
                && connection.getRequestMessage() != null
                && connection.getRequestMessage().startsWith("Family of ")) {
            otherContext = connection.getRequestMessage().substring("Family of ".length()).trim() + "'s family";
        }

        return ConnectionResponse.builder()
                .id(connection.getId())
                .otherUserId(other.getId())
                .otherUserName(otherName)
                .otherUserRole(other.getRole())
                .otherUserContext(otherContext)
                .type(connection.getType())
                .status(connection.getStatus())
                .currentTrustLevel(connection.getCurrentTrustLevel())
                .confirmedByMe(connection.isConfirmedByUser(viewerUserId))
                .confirmedByOther(connection.isConfirmedByUser(other.getId()))
                .initiatedByMe(connection.getInitiatedBy().getId().equals(viewerUserId))
                .sharedWithFamily(Boolean.TRUE.equals(connection.getSharedWithFamily()))
                .openToFamily(waitsForMessaging(connection) && openToFamily.contains(connection.getId()))
                .requestMessage(connection.getRequestMessage())
                .otherUserPhone(phoneUnlocked ? other.getPhone() : null)
                .otherUserAge(card != null ? com.towinly.common.service.Ages.shown(other, (Integer) card[3]) : null)
                .otherUserPhotoUrl(card != null ? s3Service.presignedUrl((String) card[2]) : null)
                .createdAt(connection.getCreatedAt())
                .updatedAt(connection.getUpdatedAt())
                .lastMessagePreview(preview)
                .lastMessageAt(lastAt)
                .unreadCount(unread)
                .build();
    }

    private static boolean waitsForMessaging(Connection connection) {
        return connection.getStatus() == ConnectionStatus.ACTIVE
                && com.towinly.common.enums.ConnectionType.earnsTrust(connection.getType())
                && connection.getCurrentTrustLevel().getValue() < TrustLevel.MESSAGING.getValue();
    }

    // Single-profile resolvers. The list path above batches these lookups instead
    // (findProfileCardsByUserIds), but they stay as the authoritative one-user rules.
    private String resolveDisplayName(User user) {
        return DisplayNameResolver.resolve(elderProfileRepository, helperProfileRepository, user);
    }

    /** Proper-name fallback for users without a profile. This used to end at the
     *  username and then the email address — a connection card would show a
     *  stranger's email where their name belongs. */
    private String plainName(User user) {
        return DisplayNameResolver.fromUser(user);
    }

    private String resolvePhotoUrl(User user) {
        return elderProfileRepository.findByUserId(user.getId())
                .map(e -> s3Service.presignedUrl(e.getPhotoUrl()))
                .or(() -> helperProfileRepository.findByUserId(user.getId())
                        .map(h -> s3Service.presignedUrl(h.getPhotoUrl())))
                .orElse(null);
    }

    private Integer resolveAge(User user) {
        Optional<ElderProfile> elder = elderProfileRepository.findByUserId(user.getId());
        if (elder.isPresent()) return elder.get().getAge();

        Optional<HelperProfile> helper = helperProfileRepository.findByUserId(user.getId());
        if (helper.isPresent()) return helper.get().getAge();

        return null;
    }

    private User getUser(UUID userId) {
        return userRepository.findById(userId)
                .orElseThrow(() -> new IllegalArgumentException("User not found: " + userId));
    }

    private Connection getConnection(UUID connectionId) {
        return connectionRepository.findById(connectionId)
                .orElseThrow(() -> new IllegalArgumentException("Connection not found: " + connectionId));
    }
}
