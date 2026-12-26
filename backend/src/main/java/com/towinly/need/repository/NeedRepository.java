package com.towinly.need.repository;

import com.towinly.common.enums.NeedStatus;
import com.towinly.need.entity.Need;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface NeedRepository extends JpaRepository<Need, UUID>,
        com.towinly.common.persistence.AdvisoryLocking {

    @EntityGraph(attributePaths = {"elder", "actedBy"})
    Page<Need> findByElderIdOrderByCreatedAtDesc(UUID elderId, Pageable pageable);

    @Query("SELECT n.elder.id FROM Need n WHERE n.id = :needId")
    Optional<UUID> findElderId(@Param("needId") UUID needId);

    long countByElderIdAndStatus(UUID elderId, NeedStatus status);

    List<Need> findByElderIdAndStatusOrderByCreatedAtDesc(UUID elderId, NeedStatus status);

    // JOIN FETCH on the list queries: the elder, and whoever wrote the request for them,
    // is read for every row when building responses, so load them in the same query.
    // A suspended elder's requests are not offered to anybody.
    @Query("SELECT n FROM Need n JOIN FETCH n.elder e LEFT JOIN FETCH n.actedBy WHERE n.status = :status"
            + " AND n.locationLat IS NOT NULL AND n.locationLng IS NOT NULL"
            + " AND (e.isActive IS NULL OR e.isActive = true) ORDER BY n.createdAt DESC")
    List<Need> findOpenNeedsWithLocation(@Param("status") NeedStatus status);

    /** Requests nobody can measure a distance to: the elder shared no place. */
    @Query("SELECT n FROM Need n JOIN FETCH n.elder e LEFT JOIN FETCH n.actedBy WHERE n.status = :status"
            + " AND (n.locationLat IS NULL OR n.locationLng IS NULL)"
            + " AND (e.isActive IS NULL OR e.isActive = true) ORDER BY n.createdAt DESC")
    List<Need> findOpenNeedsWithoutLocation(@Param("status") NeedStatus status);

    @Query("SELECT n FROM Need n JOIN FETCH n.elder WHERE n.status = :status ORDER BY n.createdAt DESC")
    List<Need> findByStatusOrderByCreatedAtDesc(@Param("status") NeedStatus status);

    // Paged variant: the open-needs feed is bounded like /needs/nearby, newest first.
    @Query("SELECT n FROM Need n JOIN FETCH n.elder e LEFT JOIN FETCH n.actedBy WHERE n.status = :status"
            + " AND (e.isActive IS NULL OR e.isActive = true) ORDER BY n.createdAt DESC")
    List<Need> findByStatusOrderByCreatedAtDesc(@Param("status") NeedStatus status, Pageable pageable);

    @Query("SELECT n FROM Need n JOIN FETCH n.elder e LEFT JOIN FETCH n.actedBy WHERE n.status = :status"
            + " AND e.id NOT IN :hidden AND (e.isActive IS NULL OR e.isActive = true) ORDER BY n.createdAt DESC")
    List<Need> findVisibleByStatus(@Param("status") NeedStatus status,
                                   @Param("hidden") java.util.Collection<UUID> hidden, Pageable pageable);

    @Modifying
    @Query("DELETE FROM Need n WHERE n.elder.id = :elderId")
    void deleteByElderId(@Param("elderId") UUID elderId);
}
