package com.towinly.review.repository;

import com.towinly.review.entity.Review;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.UUID;

public interface ReviewRepository extends JpaRepository<Review, UUID>,
        com.towinly.common.persistence.AdvisoryLocking {

    // The people come with every review, or each one would be read by itself.
    @EntityGraph(attributePaths = {"reviewer", "reviewee", "actedBy"})
    List<Review> findByRevieweeIdOrderByCreatedAtDesc(UUID revieweeId);

    @EntityGraph(attributePaths = {"reviewer", "reviewee", "actedBy"})
    List<Review> findByReviewerIdOrderByCreatedAtDesc(UUID reviewerId);

    boolean existsByNeedIdAndReviewerId(UUID needId, UUID reviewerId);

    /**
     * Star summary for a page of people in one read: rows of
     * [revieweeId (UUID), average rating (Double), review count (Long)].
     * People with no reviews are simply absent. Safety reports are evidence for the
     * team and never move the stars.
     */
    @Query("SELECT r.reviewee.id, AVG(r.rating), COUNT(r) FROM Review r "
            + "WHERE r.reviewee.id IN :ids AND (r.safetyConcern IS NULL OR r.safetyConcern = false) "
            + "GROUP BY r.reviewee.id")
    List<Object[]> findRatingSummaries(@Param("ids") java.util.Collection<UUID> ids);

    @Query("SELECT AVG(r.rating) FROM Review r WHERE r.reviewee.id = :userId "
            + "AND (r.safetyConcern IS NULL OR r.safetyConcern = false)")
    Double findAverageRatingByRevieweeId(@Param("userId") UUID userId);

    @Query("SELECT COALESCE(SUM(r.rating), 0) FROM Review r WHERE r.reviewee.id = :userId "
            + "AND (r.safetyConcern IS NULL OR r.safetyConcern = false)")
    int sumRatingsByRevieweeId(@Param("userId") UUID userId);

    /** Every rating this person received, newest first: rows of [reviewerId, rating, safetyConcern]. */
    @Query("SELECT r.reviewer.id, r.rating, r.safetyConcern FROM Review r WHERE r.reviewee.id = :userId "
            + "ORDER BY r.createdAt DESC")
    List<Object[]> findRatingsNewestFirst(@Param("userId") UUID userId);

    long countByRevieweeIdAndSafetyConcernTrue(UUID revieweeId);

    List<Review> findBySafetyConcernTrue();

    // Paged variant for the admin panel — the list must not grow without a bound.
    List<Review> findBySafetyConcernTrue(org.springframework.data.domain.Pageable pageable);

    void deleteByReviewerIdOrRevieweeId(UUID reviewerId, UUID revieweeId);

    void deleteByNeedId(UUID needId);

    /** What people said about each other outlives the request it was about. */
    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("UPDATE Review r SET r.need = null, r.aboutARequest = true WHERE r.need.id = :needId")
    int detachFromNeed(@Param("needId") UUID needId);

    @org.springframework.data.jpa.repository.Modifying(flushAutomatically = true)
    @Query("DELETE FROM Review r WHERE r.reviewer.id = :reviewerId AND r.reviewee.id = :revieweeId "
            + "AND r.need IS NULL AND r.aboutARequest = false AND (r.safetyConcern IS NULL OR r.safetyConcern = false)")
    int deleteEarlierGeneralReviews(@Param("reviewerId") UUID reviewerId, @Param("revieweeId") UUID revieweeId);
}
