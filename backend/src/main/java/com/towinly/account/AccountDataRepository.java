package com.towinly.account;

import com.towinly.common.entity.User;
import com.towinly.common.enums.ConnectionStatus;
import com.towinly.common.enums.ConnectionType;
import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.common.enums.FamilyStandingState;
import com.towinly.common.enums.MessageChannel;
import com.towinly.common.enums.ReportedContent;
import com.towinly.common.enums.TrustLevel;
import com.towinly.reunion.entity.Reunion;
import com.towinly.reunion.entity.ReunionGuest;
import com.towinly.streak.entity.UserStreak;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.Repository;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.UUID;

/** What the copy of a person's data and the deletion read across the whole app, one query for each kind of data. */
interface AccountDataRepository extends Repository<User, UUID> {

    record NameRow(UUID id, String elderName, String helperName, String fullName, String username) {}

    record MessageRow(LocalDateTime createdAt, String content, MessageChannel channel, UUID senderId,
                      UUID actedById, UUID userAId, UUID userBId) {}

    record ConnectionRow(UUID id, ConnectionStatus status, TrustLevel trustLevel, ConnectionType type,
                         LocalDateTime createdAt, UUID userAId, UUID userBId, UUID initiatedById,
                         String requestMessage, Boolean sharedWithFamily) {
        UUID other(UUID me) {
            return userAId.equals(me) ? userBId : userAId;
        }
    }

    record TrustStepRow(LocalDateTime createdAt, TrustLevel fromLevel, TrustLevel toLevel, String note,
                        UUID confirmedById, UUID actedById, UUID userAId, UUID userBId) {
        UUID other(UUID me) {
            return userAId.equals(me) ? userBId : userAId;
        }
    }

    record ReviewRow(Integer rating, List<String> tags, String comment, LocalDateTime createdAt,
                     Boolean safetyConcern, UUID reviewerId, UUID revieweeId, UUID actedById) {}

    record ReportRow(UUID aboutId, String reason, String description, ReportedContent contentType,
                     LocalDateTime createdAt) {}

    record BlockRow(UUID blockedId, LocalDateTime createdAt) {}

    record FamilyFriendRow(FamilyStandingState state, LocalDateTime updatedAt, UUID userAId, UUID userBId,
                           Boolean shared, ConnectionStatus status, long activeLinks) {
        /** The two names, only while the elder lets this family member see the friendship. */
        boolean stillShown() {
            return Boolean.TRUE.equals(shared) && status == ConnectionStatus.ACTIVE && activeLinks > 0;
        }
    }

    @Query("SELECT new com.towinly.account.AccountDataRepository$NameRow(u.id, e.name, h.name, u.fullName, u.username) "
            + "FROM User u LEFT JOIN ElderProfile e ON e.user.id = u.id "
            + "LEFT JOIN HelperProfile h ON h.user.id = u.id WHERE u.id IN :ids")
    List<NameRow> findNames(@Param("ids") Collection<UUID> ids);

    @Query("SELECT new com.towinly.account.AccountDataRepository$MessageRow(m.createdAt, m.content, m.channel, "
            + "m.sender.id, m.actedBy.id, c.userA.id, c.userB.id) "
            + "FROM Message m JOIN m.connection c WHERE m.sender.id = :userId ORDER BY m.createdAt")
    List<MessageRow> findMessagesSentBy(@Param("userId") UUID userId);

    @Query("SELECT new com.towinly.account.AccountDataRepository$ConnectionRow(c.id, c.status, c.currentTrustLevel, "
            + "c.type, c.createdAt, c.userA.id, c.userB.id, c.initiatedBy.id, c.requestMessage, c.sharedWithFamily) "
            + "FROM Connection c WHERE c.userA.id = :userId OR c.userB.id = :userId ORDER BY c.createdAt")
    List<ConnectionRow> findConnectionsOf(@Param("userId") UUID userId);

    @Query("SELECT new com.towinly.account.AccountDataRepository$TrustStepRow(t.createdAt, t.fromLevel, t.toLevel, "
            + "t.note, t.confirmedBy.id, t.actedBy.id, c.userA.id, c.userB.id) "
            + "FROM TrustProgressionLog t JOIN t.connection c "
            + "WHERE c.userA.id = :userId OR c.userB.id = :userId ORDER BY t.createdAt")
    List<TrustStepRow> findTrustStepsOf(@Param("userId") UUID userId);

    /** Safety reports about the person are left out: they were promised to stay between their author and Towinly. */
    @Query("SELECT new com.towinly.account.AccountDataRepository$ReviewRow(r.rating, r.tags, r.comment, r.createdAt, "
            + "r.safetyConcern, r.reviewer.id, r.reviewee.id, r.actedBy.id) FROM Review r "
            + "WHERE r.reviewer.id = :userId OR (r.reviewee.id = :userId AND r.safetyConcern = false) "
            + "ORDER BY r.createdAt DESC")
    List<ReviewRow> findReviewsOf(@Param("userId") UUID userId);

    @Query("SELECT new com.towinly.account.AccountDataRepository$ReportRow(r.reportedUser.id, r.reason, "
            + "r.description, r.contentType, r.createdAt) "
            + "FROM Report r WHERE r.reporter.id = :userId ORDER BY r.createdAt")
    List<ReportRow> findReportsSentBy(@Param("userId") UUID userId);

    @Query("SELECT new com.towinly.account.AccountDataRepository$BlockRow(b.blocked.id, b.createdAt) "
            + "FROM UserBlock b WHERE b.blocker.id = :userId ORDER BY b.createdAt")
    List<BlockRow> findBlockedBy(@Param("userId") UUID userId);

    @Query("SELECT new com.towinly.account.AccountDataRepository$FamilyFriendRow(s.state, s.updatedAt, "
            + "c.userA.id, c.userB.id, c.sharedWithFamily, c.status, "
            + "(SELECT COUNT(l) FROM FamilyLink l WHERE l.familyUser.id = :userId AND l.status = :active "
            + "AND (l.elder.id = c.userA.id OR l.elder.id = c.userB.id))) FROM FamilyStandingControl s JOIN s.elderConnection c "
            + "WHERE s.familyUser.id = :userId ORDER BY s.createdAt")
    List<FamilyFriendRow> findFamilyFriendChoicesOf(@Param("userId") UUID userId,
                                                    @Param("active") FamilyLinkStatus active);

    @Query("SELECT r FROM Reunion r WHERE r.elder.id = :userId OR r.organiser.id = :userId ORDER BY r.createdAt")
    List<Reunion> findReunionsOf(@Param("userId") UUID userId);

    @Query("SELECT g FROM ReunionGuest g WHERE g.reunion.elder.id = :userId ORDER BY g.createdAt")
    List<ReunionGuest> findReunionGuestsOf(@Param("userId") UUID userId);

    @Query("SELECT s FROM UserStreak s WHERE s.userId = :userId")
    List<UserStreak> findStreakOf(@Param("userId") UUID userId);

    @Modifying
    @Query("DELETE FROM PendingRegistration p WHERE LOWER(p.email) = LOWER(:email)")
    void deleteWaitingSignUps(@Param("email") String email);
}
