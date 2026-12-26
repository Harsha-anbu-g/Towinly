package com.towinly.common.repository;

import com.towinly.common.entity.User;
import com.towinly.common.enums.UserRole;
import com.towinly.common.enums.VerificationStatus;
import com.towinly.common.persistence.AdvisoryLocking;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserRepository extends JpaRepository<User, UUID>, AdvisoryLocking {
    Optional<User> findByEmail(String email);
    Optional<User> findByPhone(String phone);
    Optional<User> findByUsername(String username);
    Optional<User> findByEmailVerificationToken(String token);
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    Optional<User> findByPasswordResetToken(String token);
    boolean existsByEmail(String email);
    boolean existsByEmailIgnoreCase(String email);
    List<User> findAllByEmailIgnoreCase(String email);
    boolean existsByPhone(String phone);

    /** Whether someone else's number, however it was typed when it was saved, is one of these forms. */
    @Query(value = "SELECT EXISTS (SELECT 1 FROM users WHERE id IS DISTINCT FROM CAST(:self AS uuid) "
            + "AND regexp_replace(phone, '[^0-9+]', '', 'g') IN (:forms))", nativeQuery = true)
    boolean someoneElseHasPhone(@Param("forms") java.util.Collection<String> forms, @Param("self") UUID self);
    boolean existsByUsername(String username);

    /** Writes the one column, so a request in flight never puts back an old copy of the whole row. */
    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.lastSeenAt = :now WHERE u.id = :id")
    int touchLastSeen(@Param("id") UUID id, @Param("now") LocalDateTime now);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT u FROM User u WHERE u.id = :id")
    Optional<User> findByIdForUpdate(@Param("id") UUID id);

    /** The ids among these that belong to an account. */
    @Query("SELECT u.id FROM User u WHERE u.id IN :ids")
    List<UUID> findIdsIn(@Param("ids") java.util.Collection<UUID> ids);

    /** Ids of the accounts with these emails. The demo wall uses it with the demo list. */
    @Query("SELECT u.id FROM User u WHERE u.email IN :emails")
    List<UUID> findIdsByEmailIn(@Param("emails") java.util.Collection<String> emails);

    /** Ids of every account whose email is NOT one of these: everyone real, for a demo seat. */
    @Query("SELECT u.id FROM User u WHERE u.email NOT IN :emails")
    List<UUID> findIdsByEmailNotIn(@Param("emails") java.util.Collection<String> emails);

    /** Ids of accounts whose stored trust score was computed under an older scoring rule. */
    @Query("SELECT u.id FROM User u WHERE u.trustScoreVersion < :version")
    List<UUID> findIdsByTrustScoreVersionLessThan(@Param("version") int version,
                                                  org.springframework.data.domain.Pageable page);

    List<User> findByVerificationStatus(VerificationStatus status);

    // Paged variant for the admin panel — the queue must not grow without a bound.
    List<User> findByVerificationStatus(VerificationStatus status, org.springframework.data.domain.Pageable pageable);

    /**
     * Elders who have gone quiet, for the 09:00 inactivity check.
     *
     * The roles are bound as a parameter on purpose. {@code u.role} is a Postgres named
     * enum ({@code user_role}); written as JPQL literals ({@code UserRole.ELDER}) Hibernate
     * rendered them as {@code 'ELDER'::UserRole}, a cast to the Java simple name, which
     * Postgres does not have. The query parsed, so {@code RepositoryQueryParsingTest} never
     * noticed, and the cron failed every morning in production. A bound parameter is sent
     * untyped and Postgres coerces it to the column's enum. {@code InactivityQueryDbTest}
     * runs this against a real Postgres.
     */
    @Query("""
        SELECT u FROM User u
        WHERE u.role IN :roles
          AND u.isActive = true
          AND (
                (u.lastSeenAt IS NOT NULL AND u.lastSeenAt < :cutoff)
                OR (u.lastSeenAt IS NULL AND u.createdAt < :cutoff)
              )
          AND NOT EXISTS (
                SELECT s.ownerId FROM PassOnSettings s
                WHERE s.ownerId = u.id AND s.releasedAt IS NOT NULL)
        """)
    List<User> findInactiveElders(
        @Param("roles") Collection<UserRole> roles,
        @Param("cutoff") LocalDateTime cutoff);

    /** The roles an elder can hold: ELDER, and BOTH (an elder who also helps). */
    default List<User> findInactiveElders(LocalDateTime cutoff) {
        return findInactiveElders(List.of(UserRole.ELDER, UserRole.BOTH), cutoff);
    }

    @Modifying
    @Transactional
    @Query("UPDATE User u SET u.inactivityAlertedAt = :now WHERE u.id = :id")
    int markInactivityAlerted(@Param("id") UUID id, @Param("now") LocalDateTime now);

    /** Read straight from the database, for a person loaded before a lock was taken. */
    @org.springframework.data.jpa.repository.Query("SELECT COUNT(u) > 0 FROM User u WHERE u.id = :id AND u.isActive = FALSE")
    boolean isSuspendedNow(@org.springframework.data.repository.query.Param("id") java.util.UUID id);
}
