package com.towinly.common.repository;

import com.towinly.common.entity.PendingRegistration;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.Optional;
import java.util.UUID;

public interface PendingRegistrationRepository extends JpaRepository<PendingRegistration, UUID> {

    Optional<PendingRegistration> findByToken(String token);

    @Query("SELECT p.email FROM PendingRegistration p WHERE p.token = :token")
    Optional<String> findEmailByToken(@Param("token") String token);

    Optional<PendingRegistration> findFirstByEmailIgnoreCaseOrderByCreatedAtDesc(String email);

    @Modifying
    @Transactional
    void deleteByEmail(String email);

    @Modifying
    @Transactional
    @Query("DELETE FROM PendingRegistration p WHERE p.expiresAt < :before")
    int deleteExpiredBefore(@Param("before") LocalDateTime before);
}
