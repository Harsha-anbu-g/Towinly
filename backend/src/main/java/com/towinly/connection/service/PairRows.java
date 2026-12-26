package com.towinly.connection.service;

import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.persistence.AdvisoryLocking;
import com.towinly.connection.entity.Connection;
import com.towinly.connection.repository.ConnectionRepository;
import com.towinly.messaging.repository.MessageRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Which row is two people's friendship. The table allows one row per direction, so a pair can
 * have two: the one that holds their chat, and a request still waiting or a friendship that is
 * over. Everything that starts, answers or reopens a friendship asks here.
 */
@Component
@RequiredArgsConstructor
public class PairRows {

    private static final Comparator<Connection> FRIENDSHIP_FIRST = Comparator
            .comparing((Connection c) -> c.getType() == ConnectionType.FAMILY)
            .thenComparing(c -> c.getCurrentTrustLevel() == null ? 0 : -c.getCurrentTrustLevel().getValue())
            .thenComparing(c -> c.getStatus() != ConnectionStatus.ACTIVE);

    private final ConnectionRepository connectionRepository;
    private final MessageRepository messageRepository;

    /**
     * Waits for anybody changing this pair, then reads its rows. Locks always go people,
     * help request, pair, friendship, score, so whoever needs the people holds them before this.
     */
    public List<Connection> hold(UUID a, UUID b) {
        connectionRepository.lockUntilCommit(AdvisoryLocking.key("connection-pair", a, b));
        connectionRepository.findIdsBetweenUsers(a, b).stream()
                .map(id -> AdvisoryLocking.key("connection", id)).sorted()
                .forEach(connectionRepository::lockUntilCommit);
        return connectionRepository.findAllBetweenUsers(a, b);
    }

    /** The row that holds the pair's chat: their friendship while it lasts, or else a family chat, even a closed one. */
    public static Optional<Connection> chat(List<Connection> pairRows) {
        return pairRows.stream().filter(PairRows::lasts).min(FRIENDSHIP_FIRST);
    }

    public static boolean lasts(Connection c) {
        return c.getStatus() == ConnectionStatus.ACTIVE || c.getStatus() == ConnectionStatus.PAUSED;
    }

    /** This row is the pair's friendship now: every other one ends or stops waiting, and its messages move here. */
    public void keepOnly(Connection kept, List<Connection> pairRows) {
        keepChat(kept, pairRows);
        pairRows.stream()
                .filter(c -> c != kept && c.getStatus() == ConnectionStatus.PENDING)
                .forEach(this::end);
    }

    /** Like keepOnly, but a friend request that waits for an answer goes on waiting. */
    public void keepChat(Connection kept, List<Connection> pairRows) {
        for (Connection other : pairRows) {
            if (other == kept) continue;
            if (lasts(other)) end(other);
            messageRepository.moveToConnection(other.getId(), kept);
        }
    }

    private void end(Connection connection) {
        connection.setStatus(ConnectionStatus.ENDED);
        connection.setIsPausedBy(null);
        connectionRepository.save(connection);
    }
}
