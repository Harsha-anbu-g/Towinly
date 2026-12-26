package com.towinly.report.repository;

import com.towinly.report.entity.Report;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDateTime;
import java.util.List;
import java.util.UUID;

public interface ReportRepository extends JpaRepository<Report, UUID>,
        com.towinly.common.persistence.AdvisoryLocking {

    long countByReportedUserId(UUID reportedUserId);

    long countByReporterIdAndReportedUserIdAndStatus(UUID reporterId, UUID reportedUserId, String status);

    long countByReporterIdAndCreatedAtAfter(UUID reporterId, LocalDateTime since);

    @Query("SELECT r FROM Report r JOIN FETCH r.reporter JOIN FETCH r.reportedUser")
    List<Report> findAllWithUsers();

    // Paged variant for the admin panel — the list must not grow without a bound.
    @Query("SELECT r FROM Report r JOIN FETCH r.reporter JOIN FETCH r.reportedUser")
    List<Report> findAllWithUsers(org.springframework.data.domain.Pageable pageable);

    void deleteByReporterIdOrReportedUserId(UUID reporterId, UUID reportedUserId);
}
