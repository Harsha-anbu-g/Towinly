package com.towinly.connection.repository;

import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.TrustLevel;
import com.towinly.connection.entity.Connection;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ConnectionRepository extends JpaRepository<Connection, UUID>,
        com.towinly.common.persistence.AdvisoryLocking {

    // Both people come with every row, or each friend would be read one by one.
    @Query("SELECT c FROM Connection c JOIN FETCH c.userA JOIN FETCH c.userB WHERE (c.userA.id = :userId OR c.userB.id = :userId) AND c.status = :status")
    List<Connection> findByUserAndStatus(@Param("userId") UUID userId, @Param("status") ConnectionStatus status);

    @Query("SELECT COUNT(c) FROM Connection c WHERE (c.userA.id = :userId OR c.userB.id = :userId) AND c.status = :status")
    long countByUserAndStatus(@Param("userId") UUID userId, @Param("status") ConnectionStatus status);

    @Query("SELECT c FROM Connection c JOIN FETCH c.userA JOIN FETCH c.userB WHERE (c.userA.id = :userId OR c.userB.id = :userId)")
    List<Connection> findAllByUser(@Param("userId") UUID userId);

    // Paged variants for the connection list: newest activity first, so a bounded
    // page always holds the conversations the user actually looks at.
    @Query("SELECT c FROM Connection c JOIN FETCH c.userA JOIN FETCH c.userB WHERE (c.userA.id = :userId OR c.userB.id = :userId) AND c.status = :status ORDER BY c.updatedAt DESC")
    List<Connection> findByUserAndStatus(@Param("userId") UUID userId, @Param("status") ConnectionStatus status, Pageable pageable);

    // Live states first (ACTIVE, then PAUSED, then PENDING), terminal states last, each
    // group newest-first. The page cap must only ever truncate DECLINED/ENDED history —
    // never a live conversation the inbox is expected to show in full.
    // NOTE: compares via str(c.status), not HQL enum literals — Hibernate renders enum
    // literals for this NAMED_ENUM column as 'ACTIVE'::ConnectionStatus, a Postgres type
    // that doesn't exist (the real type is connection_status), which 500'd this query.
    @Query("SELECT c FROM Connection c JOIN FETCH c.userA JOIN FETCH c.userB WHERE (c.userA.id = :userId OR c.userB.id = :userId) "
         + "ORDER BY CASE str(c.status) "
         + "WHEN 'ACTIVE' THEN 0 "
         + "WHEN 'PAUSED' THEN 1 "
         + "WHEN 'PENDING' THEN 2 "
         + "ELSE 3 END, c.updatedAt DESC")
    List<Connection> findAllByUser(@Param("userId") UUID userId, Pageable pageable);

    @Query("SELECT c FROM Connection c WHERE (c.userA.id = :a AND c.userB.id = :b) OR (c.userA.id = :b AND c.userB.id = :a)")
    Optional<Connection> findBetweenUsers(@Param("a") UUID userAId, @Param("b") UUID userBId);

    /** Every connection with this status that touches any of the given people, in one read. */
    @Query("SELECT c FROM Connection c JOIN FETCH c.userA JOIN FETCH c.userB "
            + "WHERE c.status = :status AND (c.userA.id IN :ids OR c.userB.id IN :ids)")
    List<Connection> findByStatusTouchingAny(@Param("ids") java.util.Collection<UUID> ids,
                                             @Param("status") ConnectionStatus status);

    // Every row for a pair, in either seat. Two can legitimately exist: a request still
    // waiting beside a family chat, for example, leaves both (A,B) and (B,A) in the table.
    // findBetweenUsers above then throws IncorrectResultSizeDataAccessException, a 500 for
    // that pair. A caller that must not fail on an ordinary user flow reads the list, and
    // PairRows decides which row is the pair's friendship.
    @Query("SELECT c FROM Connection c WHERE (c.userA.id = :a AND c.userB.id = :b) OR (c.userA.id = :b AND c.userB.id = :a)")
    List<Connection> findAllBetweenUsers(@Param("a") UUID userAId, @Param("b") UUID userBId);

    /** The ids of a pair's rows, read without loading them, so they can be locked first. */
    @Query("SELECT c.id FROM Connection c WHERE (c.userA.id = :a AND c.userB.id = :b) OR (c.userA.id = :b AND c.userB.id = :a)")
    List<UUID> findIdsBetweenUsers(@Param("a") UUID userAId, @Param("b") UUID userBId);

    /** The two people in a friendship, read without loading the friendship itself. */
    @Query("SELECT u.id FROM User u, Connection c WHERE c.id = :id AND (u = c.userA OR u = c.userB)")
    List<UUID> findPeopleIn(@Param("id") UUID connectionId);

    @Query("SELECT COUNT(c) FROM Connection c WHERE c.initiatedBy.id = :userId AND c.createdAt >= :since")
    long countRequestsSince(@Param("userId") UUID userId, @Param("since") LocalDateTime since);

    @Query("SELECT COUNT(c) FROM Connection c WHERE (c.userA.id = :userId OR c.userB.id = :userId) AND c.currentTrustLevel = :trusted AND c.status = :active")
    long countTrustedByUser(@Param("userId") UUID userId, @Param("trusted") TrustLevel trusted, @Param("active") ConnectionStatus active);

    @Modifying
    @Query("DELETE FROM Connection c WHERE c.userA.id = :userId OR c.userB.id = :userId")
    void deleteByUserId(@Param("userId") UUID userId);
}
