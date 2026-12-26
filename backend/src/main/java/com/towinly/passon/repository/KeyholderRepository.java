package com.towinly.passon.repository;

import com.towinly.common.enums.KeyholderStatus;
import com.towinly.passon.entity.Keyholder;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface KeyholderRepository extends JpaRepository<Keyholder, UUID> {

    // The elder's own list, every status, so she can see "David has not answered yet".
    List<Keyholder> findByOwnerIdOrderByInvitedAtAsc(UUID ownerId);

    List<Keyholder> findByOwnerIdAndStatus(UUID ownerId, KeyholderStatus status);

    // Counts toward the threshold, but only alongside a live family link and no block — the caller
    // re-derives that on every read rather than trusting this number alone.
    long countByOwnerIdAndStatus(UUID ownerId, KeyholderStatus status);

    // The other side: what this person has been asked to hold, for the acceptance card.
    List<Keyholder> findByKeyholderIdAndStatus(UUID keyholderId, KeyholderStatus status);

    Optional<Keyholder> findByOwnerIdAndKeyholderId(UUID ownerId, UUID keyholderId);

    // The elder acting on one row of her own list. Ownership is part of the query, so
    // somebody else's row id is a plain not-found and never a read. Held until commit, so a
    // yes and a key taken back at the same moment never overwrite each other. Written out because
    // the derived query joins users, and then the row is read before it is locked.
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT k FROM Keyholder k WHERE k.id = :id AND k.owner.id = :ownerId")
    Optional<Keyholder> findByIdAndOwnerId(@Param("id") UUID id, @Param("ownerId") UUID ownerId);

    /** The row, held until commit: whoever answers second sees what the first one did. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT k FROM Keyholder k WHERE k.id = :id")
    Optional<Keyholder> findByIdForUpdate(@Param("id") UUID id);

    // GDPR export: both sides of the relationship.
    List<Keyholder> findByOwnerIdOrKeyholderId(UUID ownerId, UUID keyholderId);

    // GDPR purge, and the demo reset.
    void deleteByOwnerIdOrKeyholderId(UUID ownerId, UUID keyholderId);
}
