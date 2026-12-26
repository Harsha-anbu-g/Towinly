package com.towinly.family.repository;

import com.towinly.common.enums.FamilyLinkStatus;
import com.towinly.family.entity.FamilyLink;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDateTime;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FamilyLinkRepository extends JpaRepository<FamilyLink, UUID> {

    /** The two people in a family link, read without loading the link itself. */
    @Query("SELECT u.id FROM User u, FamilyLink l WHERE l.id = :id AND (u = l.elder OR u = l.familyUser)")
    List<UUID> findPeopleIn(@Param("id") UUID linkId);

    /** Places taken on an elder's family list. A request the elder cannot see, because its sender is suspended, takes none. */
    @Query("SELECT COUNT(l) FROM FamilyLink l WHERE l.elder.id = :elderId AND (l.status = :active "
            + "OR (l.status = :pending AND (l.initiatedBy = l.elder OR l.initiatedBy.isActive IS NULL OR l.initiatedBy.isActive = TRUE)))")
    long countPlacesTaken(@Param("elderId") UUID elderId, @Param("active") FamilyLinkStatus active,
                          @Param("pending") FamilyLinkStatus pending);

    long countByElderIdAndStatusIn(UUID elderId, Collection<FamilyLinkStatus> statuses);

    List<FamilyLink> findByElderIdAndStatus(UUID elderId, FamilyLinkStatus status);

    List<FamilyLink> findByElderIdInAndStatus(java.util.Collection<UUID> elderIds, FamilyLinkStatus status);

    List<FamilyLink> findByFamilyUserIdAndStatus(UUID familyUserId, FamilyLinkStatus status);

    Optional<FamilyLink> findByElderIdAndFamilyUserId(UUID elderId, UUID familyUserId);

    /** Which of these people are somebody's family through a link with this status. */
    @Query("SELECT DISTINCT l.familyUser.id FROM FamilyLink l WHERE l.familyUser.id IN :people AND l.status = :status")
    List<UUID> findFamilyAmong(@Param("people") Collection<UUID> people, @Param("status") FamilyLinkStatus status);

    // Daily request rate limit (10/day per user). Counted by the last ask, so asking
    // the same person again on a reused row counts too.
    long countByInitiatedByIdAndLastRequestedAtAfter(UUID initiatedById, LocalDateTime after);

    // Pending requests seen from either side of the link (elder or family member),
    // regardless of which side initiated — callers split incoming/outgoing by initiatedBy.
    @Query("SELECT f FROM FamilyLink f WHERE (f.elder.id = :userId OR f.familyUser.id = :userId) AND f.status = :status")
    List<FamilyLink> findByParticipantAndStatus(@Param("userId") UUID userId, @Param("status") FamilyLinkStatus status);

    // GDPR export: every link the user participates in, both directions, all statuses.
    List<FamilyLink> findByElderIdOrFamilyUserId(UUID elderId, UUID familyUserId);

    // GDPR purge: a participant is always elder or familyUser, so this also
    // clears every row where they are initiatedBy (the initiator is one of the two).
    void deleteByElderIdOrFamilyUserId(UUID elderId, UUID familyUserId);
}
