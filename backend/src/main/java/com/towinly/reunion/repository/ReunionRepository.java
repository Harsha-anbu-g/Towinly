package com.towinly.reunion.repository;

import com.towinly.common.enums.ReunionStep;
import com.towinly.reunion.entity.Reunion;
import jakarta.persistence.LockModeType;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface ReunionRepository extends JpaRepository<Reunion, UUID>,
        com.towinly.common.persistence.AdvisoryLocking {

    /** The row, held until commit, so a save never writes back an organiser a block has just removed. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reunion r WHERE r.id = :id")
    Optional<Reunion> findByIdForUpdate(@Param("id") UUID id);

    /** Every reunion the person is part of, as the elder or as the organiser, newest first. */
    @Query("SELECT r FROM Reunion r WHERE r.elder.id = :userId OR r.organiser.id = :userId ORDER BY r.createdAt DESC")
    List<Reunion> findMine(@Param("userId") UUID userId);

    /** Demo reset: the demo elder's reunions go with their other content. */
    @Modifying
    @Transactional
    void deleteByElderId(UUID elderId);

    /** What {@link #releaseOrganiser} is about to change, held until commit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reunion r WHERE r.elder.id = :elderId AND r.organiser.id = :organiserId "
            + "AND r.step IN :open ORDER BY r.id")
    List<Reunion> findOrganisedForUpdate(@Param("elderId") UUID elderId, @Param("organiserId") UUID organiserId,
                                         @Param("open") Collection<ReunionStep> open);

    /** What {@link #releaseOrganiserEverywhere} is about to change, held until commit. */
    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM Reunion r WHERE r.organiser.id = :organiserId AND r.step IN :open ORDER BY r.id")
    List<Reunion> findOrganisedForUpdate(@Param("organiserId") UUID organiserId,
                                         @Param("open") Collection<ReunionStep> open);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Reunion r SET r.organiser = null, r.organiserKind = null, r.step = :back "
            + "WHERE r.elder.id = :elderId AND r.organiser.id = :organiserId AND r.step IN :open")
    int releaseOrganiser(@Param("elderId") UUID elderId, @Param("organiserId") UUID organiserId,
                         @Param("back") ReunionStep back, @Param("open") Collection<ReunionStep> open);

    @Modifying(flushAutomatically = true)
    @Query("UPDATE Reunion r SET r.organiser = null, r.organiserKind = null, r.step = :back "
            + "WHERE r.organiser.id = :organiserId AND r.step IN :open")
    int releaseOrganiserEverywhere(@Param("organiserId") UUID organiserId,
                                   @Param("back") ReunionStep back, @Param("open") Collection<ReunionStep> open);
}
