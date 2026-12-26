package com.towinly.messaging.service;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.MessageChannel;
import com.towinly.common.enums.TrustLevel;
import com.towinly.common.repository.UserRepository;
import com.towinly.common.service.DisplayNameResolver;
import com.towinly.common.service.S3Service;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.family.entity.FamilyLink;
import com.towinly.family.repository.FamilyLinkRepository;
import com.towinly.messaging.dto.MessageRequest;
import com.towinly.messaging.dto.MessageResponse;
import com.towinly.messaging.entity.Message;
import com.towinly.messaging.repository.MessageRepository;
import com.towinly.notification.service.ExpoPushService;
import com.towinly.profile.entity.ElderProfile;
import com.towinly.profile.entity.HelperProfile;
import com.towinly.profile.repository.ElderProfileRepository;
import com.towinly.profile.repository.HelperProfileRepository;
import com.towinly.block.service.BlockService;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class MessageService {

    private static final List<com.towinly.common.enums.ConnectionStatus> OPEN_CHAT = List.of(
            com.towinly.common.enums.ConnectionStatus.ACTIVE, com.towinly.common.enums.ConnectionStatus.PAUSED);

    private final MessageRepository messageRepository;
    private final ConnectionRepository connectionRepository;
    private final FamilyLinkRepository familyLinkRepository;
    private final UserRepository userRepository;
    private final ElderProfileRepository elderProfileRepository;
    private final HelperProfileRepository helperProfileRepository;
    private final S3Service s3Service;
    private final com.towinly.family.service.FamilyStandingService familyStandingService;
    private final ExpoPushService expoPushService;
    private final BlockService blockService;

    @Transactional(readOnly = true)
    public Page<MessageResponse> getHistory(UUID connectionId, UUID userId,
                                            MessageChannel channel, Pageable pageable) {
        Connection conn = getAuthorizedConnection(connectionId, userId, channel);
        // Page 0 returns the newest messages (so long conversations don't hide
        // recent activity). The client reverses each page to display oldest→newest.
        Page<Message> page = messageRepository
                .findByConnectionIdAndChannelOrderByCreatedAtDesc(conn.getId(), channel, pageable);
        Map<UUID, Author> authors = authorsFor(page.getContent());
        return page.map(m -> toResponse(m, authors));
    }

    @Transactional
    public MessageResponse send(UUID connectionId, UUID senderId,
                                MessageChannel channel, MessageRequest request) {
        Connection conn = getAuthorizedConnection(connectionId, senderId, channel);
        if (conn.getStatus() != ConnectionStatus.ACTIVE) {
            throw new IllegalStateException("Can only message an active connection");
        }
        // The block is already refused in getAuthorizedConnection above (reads and
        // sends alike); asking again here would be a second query on every send.
        // Both channels need the messaging step. Family passed a higher one in
        // getAuthorizedConnection (ACTIVE + shared + >= FIRST_MEET). Reading asks for no
        // step, so participants always keep their thread (Step 3 locked rule 1). FAMILY-type
        // chats (family↔helper by shared trust, or parent↔family by an active family
        // link) carry no trust gate of their own — getAuthorizedConnection already
        // closed a severed bridge above.
        if (com.towinly.common.enums.ConnectionType.earnsTrust(conn.getType())
                && conn.getCurrentTrustLevel().getValue() < TrustLevel.MESSAGING.getValue()
                && !familyStandingService.familyMayWrite(conn)) {
            throw new IllegalStateException("Trust level too low to message");
        }
        User sender = resolveSender(conn, senderId);

        Message message = Message.builder()
                .connection(conn)
                .sender(sender)
                .content(request.getContent())
                .type(request.getType())
                .channel(channel)
                .build();
        Message saved = messageRepository.save(message);
        notifyRecipients(conn, sender, channel);
        return toResponse(saved, authorsFor(List.of(saved)));
    }

    /**
     * The ping mirrors the badge rules: MAIN pings the other person on the
     * connection, FAMILY_UPDATES pings both participants except whoever wrote
     * (a family member writing pings elder and helper both). Family members
     * themselves read the thread in-app — no push for them in v1. The body
     * never carries the message text: a lock screen is not a private place,
     * and this product's whole promise is care with what it shows.
     * ExpoPushService defers past commit, so a rolled-back send stays silent.
     * Nobody is pinged by a person hidden from them, or for a chat they cannot open.
     */
    private void notifyRecipients(Connection conn, User sender, MessageChannel channel) {
        String name = displayName(sender);
        Map<String, Object> data = Map.of(
                "type", "message",
                "connectionId", conn.getId().toString(),
                "channel", channel.name());
        if (conn.isParticipant(sender.getId())) {
            expoPushService.sendToUser(conn.getOtherUser(sender.getId()).getId(), name, "sent you a message.", data);
            return;
        }
        UUID a = conn.getUserA().getId();
        UUID b = conn.getUserB().getId();
        if (blockService.isHidden(a, b)) return;
        for (UUID recipient : List.of(a, b)) {
            if (!blockService.isHidden(sender.getId(), recipient)) {
                expoPushService.sendToUser(recipient, name, "sent you a message.", data);
            }
        }
    }

    // Count of conversations (people) with at least one unread message — not the
    // total number of unread messages. Two people who messaged you reads as "2",
    // even if they sent five messages between them.
    public int unreadConversationCount(UUID userId) {
        return (int) messageRepository.findUnreadConversations(userId, MessageChannel.MAIN, OPEN_CHAT).stream()
                .filter(this::privateChatOpen)
                .count();
    }

    @Transactional
    public void markSeen(UUID connectionId, UUID userId) {
        getAuthorizedConnection(connectionId, userId, MessageChannel.MAIN);
        // Authorization first, then one UPDATE — the chat polls this every 5 seconds,
        // so it must not load the conversation to stamp it row by row.
        messageRepository.markSeenByConnectionId(connectionId, userId, LocalDateTime.now(), MessageChannel.MAIN);
    }

    private boolean privateChatOpen(Connection conn) {
        return conn.getType() != com.towinly.common.enums.ConnectionType.FAMILY
                || familyStandingService.chatAllowed(conn)
                || familyLinkBridges(conn);
    }

    private Connection getAuthorizedConnection(UUID connectionId, UUID userId, MessageChannel channel) {
        Connection conn = connectionRepository.findById(connectionId)
                .orElseThrow(() -> new IllegalArgumentException("Connection not found"));
        if (conn.isParticipant(userId)) {
            // A FAMILY-type chat lives only while the consent behind it holds. Two
            // kinds share the type: a family↔helper chat, open only while the elder's
            // shared trust bridges the pair (chatAllowed); and a parent↔family chat,
            // open only while an ACTIVE family link joins the pair (familyLinkBridges).
            // Both are re-derived here every call — nothing is cached — so withdrawing
            // consent severs reading and seen-stamping, not just new messages, in both channels.
            if (!privateChatOpen(conn)) {
                throw new IllegalStateException(
                        "This chat is closed right now. It opens through the shared trust or family link behind it.");
            }
            // HARD-106: a block closes the thread for reading and seen-stamping too,
            // not only for new sends. The blocked party may still hold this
            // connectionId from before the block.
            requireNoBlock(conn);
            return conn;
        }
        // Family members reach ONLY the updates thread, and only through the double
        // gate; flipping shared_with_family off cuts them immediately.
        if (channel == MessageChannel.FAMILY_UPDATES && familyGateHolds(conn)) {
            UUID watchedElderId = familyLinkedSeat(conn, userId);
            if (watchedElderId != null) {
                requireFamilyWindowOpen(userId, watchedElderId);
                return conn;
            }
        }
        throw new IllegalStateException("Not a participant of this connection");
    }

    /**
     * True when an ACTIVE family link joins the two people on this connection —
     * the single consent that opens a parent↔family private chat. Re-read on every
     * call, so unlinking closes the chat on the very next message. A family↔helper
     * chat has no such link between its two people, so it stays gated on shared
     * trust (chatAllowed) and never slips through here.
     */
    private boolean familyLinkBridges(Connection conn) {
        UUID a = conn.getUserA().getId();
        UUID b = conn.getUserB().getId();
        return activeLinkTo(a, b).isPresent() || activeLinkTo(b, a).isPresent();
    }

    private boolean familyGateHolds(Connection conn) {
        return conn.getStatus() == ConnectionStatus.ACTIVE
                && Boolean.TRUE.equals(conn.getSharedWithFamily())
                && conn.getCurrentTrustLevel().getValue() >= TrustLevel.FIRST_MEET.getValue();
    }

    /**
     * The seat this family member holds an ACTIVE link to — the parent they are here
     * to watch over — or null when no link joins them to either seat. Either seat is
     * asked, because the elder is userA on some rows and userB on others.
     */
    private UUID familyLinkedSeat(Connection conn, UUID familyUserId) {
        UUID a = conn.getUserA().getId();
        UUID b = conn.getUserB().getId();
        if (activeLinkTo(a, familyUserId).isPresent()) return a;
        if (activeLinkTo(b, familyUserId).isPresent()) return b;
        return null;
    }

    private Optional<FamilyLink> activeLinkTo(UUID elderId, UUID familyUserId) {
        return familyLinkRepository.findByElderIdAndFamilyUserId(elderId, familyUserId)
                .filter(link -> link.getStatus() == FamilyLinkStatus.ACTIVE);
    }

    private User resolveSender(Connection conn, UUID senderId) {
        if (conn.getUserA().getId().equals(senderId)) return conn.getUserA();
        if (conn.getUserB().getId().equals(senderId)) return conn.getUserB();
        // A family member writing to the updates thread is not on the connection.
        return userRepository.findById(senderId)
                .orElseThrow(() -> new IllegalArgumentException("Sender not found"));
    }

    private record Author(String name, String photo) {}

    // Request-scoped. Ordinary private messages need no profile lookup.
    private Map<UUID, Author> authorsFor(List<Message> messages) {
        Map<UUID, User> users = new HashMap<>();
        for (Message m : messages) {
            if (m.getChannel() == MessageChannel.FAMILY_UPDATES || m.getActedBy() != null)
                users.put(m.getSender().getId(), m.getSender());
            if (m.getActedBy() != null) users.put(m.getActedBy().getId(), m.getActedBy());
        }
        if (users.isEmpty()) return Map.of();
        Map<UUID, String> names = new HashMap<>();
        Map<UUID, String> photos = new HashMap<>();
        // Resolve each field independently. A blank elder photo must not mask a helper photo.
        for (var rows : List.of(helperProfileRepository.findProfileCardsByUserIds(users.keySet()),
                                 elderProfileRepository.findProfileCardsByUserIds(users.keySet()))) {
            for (Object[] row : rows) {
                UUID id = (UUID) row[0];
                if (notBlank((String) row[1])) names.put(id, (String) row[1]);
                if (notBlank((String) row[2])) photos.put(id, (String) row[2]);
            }
        }
        Map<UUID, Author> result = new HashMap<>();
        users.forEach((id, user) -> {
            String name = names.containsKey(id) ? names.get(id) : DisplayNameResolver.fromUser(user);
            String photo = photos.containsKey(id) ? photos.get(id) : user.getPhotoUrl();
            result.put(id, new Author(name, notBlank(photo) ? s3Service.presignedUrl(photo) : null));
        });
        return result;
    }

    private MessageResponse toResponse(Message m, Map<UUID, Author> authors) {
        MessageResponse.MessageResponseBuilder builder = MessageResponse.builder()
                .id(m.getId())
                .connectionId(m.getConnection().getId())
                .senderId(m.getSender().getId())
                .content(m.getContent())
                .type(m.getType())
                .seenAt(m.getSeenAt())
                .flagged(m.isFlagged())
                .createdAt(m.getCreatedAt())
                .channel(m.getChannel());
        // Guardian mode: say plainly who typed it whenever that is not the sender.
        // This travels on every channel — a delegated message must never be able
        // to reach anyone without the "who really wrote this" label attached.
        if (m.getActedBy() != null) {
            // senderName travels too: the label is "<writer>, writing for <sender>",
            // and naming the sender rather than "the other person in this chat"
            // keeps it true on the writer's screen as well as the helper's.
            builder.actedByName(authors.get(m.getActedBy().getId()).name())
                    .actedByUserId(m.getActedBy().getId())
                    .senderName(authors.get(m.getSender().getId()).name());
        }
        if (m.getChannel() == MessageChannel.FAMILY_UPDATES) {
            // Name + photo + plain relationship words only — never phone/email
            // (Step 3 locked rule 3: no contact-detail leakage to family).
            Author sender = authors.get(m.getSender().getId());
            builder.senderName(sender.name()).senderPhotoUrl(sender.photo()).senderLabel(sender.name());
        }
        return builder.build();
    }

    private String displayName(User user) {
        return DisplayNameResolver.resolve(elderProfileRepository, helperProfileRepository, user);
    }

    private boolean notBlank(String s) { return s != null && !s.isBlank(); }

    /**
     * HARD-106: a block between the two people on the connection closes their chat.
     * SEC-03: it guards reading and seen-stamping as well as sending — a blocked party
     * keeps the connection id long after the row leaves their inbox (an old push payload,
     * the /chat/&lt;id&gt; link), so the thread refuses them at the door.
     * The sentence names no block; the blocked person is never told.
     *
     * Only participants come through here. A family member reading the shared window
     * onto this thread is judged by {@link #requireFamilyWindowOpen} instead, because
     * the two people on the connection are not the pair their block stands between.
     */
    private void requireNoBlock(Connection conn) {
        if (blockService.isHidden(conn.getUserA().getId(), conn.getUserB().getId())) {
            throw new IllegalStateException(BlockService.CHAT_CLOSED);
        }
    }

    /**
     * The block gate for a family member's window onto the shared thread.
     *
     * A block is contact control between the two people it stands between, and the
     * ONE block that closes this window is the one the reader is party to WITH THE
     * PARENT THEY WATCH. Nothing else does.
     *
     * In particular a block between two family members who both read this same thread
     * is a falling-out between them; it is not a lever either can pull on the other's
     * oversight of the parent. Two siblings at odds over their mother's care must each
     * keep their own view of it, so this gate no longer looks at the other readers.
     * Whether two blocked siblings should be stopped from messaging EACH OTHER is a
     * write/contact concern for a different door, never a reason to blank one's read.
     */
    private void requireFamilyWindowOpen(UUID familyReaderId, UUID watchedElderId) {
        if (blockService.hiddenFor(familyReaderId).contains(watchedElderId)) {
            throw new IllegalStateException(BlockService.CHAT_CLOSED);
        }
    }
}
