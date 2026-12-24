package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudEvaluationOutbox;
import com.securecommerce.platform.fraud.entity.FraudOutboxStatus;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface FraudEvaluationOutboxRepository extends JpaRepository<FraudEvaluationOutbox, Long> {

    Optional<FraudEvaluationOutbox> findByOrderId(Long orderId);

    Optional<FraudEvaluationOutbox> findByIdempotencyKey(String idempotencyKey);

    boolean existsByOrderId(Long orderId);

    @Query("SELECT o.id FROM FraudEvaluationOutbox o WHERE " +
            "(o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PENDING OR " +
            "(o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING AND (o.leaseExpiresAt IS NULL OR o.leaseExpiresAt < :now))) " +
            "AND o.nextAttemptAt <= :now AND o.attemptCount < o.maxAttempts " +
            "ORDER BY o.nextAttemptAt ASC, o.id ASC")
    List<Long> findCandidateTaskIds(
            @Param("now") Instant now,
            Pageable pageable
    );

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("UPDATE FraudEvaluationOutbox o SET " +
            "o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING, " +
            "o.claimedAt = :now, " +
            "o.leaseExpiresAt = :leaseExpiresAt, " +
            "o.claimedBy = :claimedBy, " +
            "o.attemptCount = o.attemptCount + 1, " +
            "o.lastAttemptAt = :now " +
            "WHERE o.id = :id AND " +
            "(o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PENDING OR " +
            "(o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING AND (o.leaseExpiresAt IS NULL OR o.leaseExpiresAt < :now)))")
    int claimTaskAtomically(
            @Param("id") Long id,
            @Param("now") Instant now,
            @Param("leaseExpiresAt") Instant leaseExpiresAt,
            @Param("claimedBy") String claimedBy
    );

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("UPDATE FraudEvaluationOutbox o SET " +
            "o.leaseExpiresAt = :newLeaseExpiresAt " +
            "WHERE o.id = :id AND o.claimedBy = :workerId AND o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING")
    int renewLeaseAtomically(
            @Param("id") Long id,
            @Param("workerId") String workerId,
            @Param("newLeaseExpiresAt") Instant newLeaseExpiresAt
    );

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("UPDATE FraudEvaluationOutbox o SET " +
            "o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.COMPLETED, " +
            "o.completedAt = :now, " +
            "o.lastError = null, " +
            "o.leaseExpiresAt = null " +
            "WHERE o.id = :id AND o.claimedBy = :workerId AND o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING")
    int completeTaskAtomically(
            @Param("id") Long id,
            @Param("workerId") String workerId,
            @Param("now") Instant now
    );

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("UPDATE FraudEvaluationOutbox o SET " +
            "o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PENDING, " +
            "o.lastError = :lastError, " +
            "o.leaseExpiresAt = null, " +
            "o.nextAttemptAt = :nextAttemptAt " +
            "WHERE o.id = :id AND o.claimedBy = :workerId AND o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING")
    int recordRetryAtomically(
            @Param("id") Long id,
            @Param("workerId") String workerId,
            @Param("lastError") String lastError,
            @Param("nextAttemptAt") Instant nextAttemptAt
    );

    @Modifying
    @org.springframework.transaction.annotation.Transactional
    @Query("UPDATE FraudEvaluationOutbox o SET " +
            "o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.FAILED, " +
            "o.lastError = :lastError, " +
            "o.leaseExpiresAt = null " +
            "WHERE o.id = :id AND o.claimedBy = :workerId AND o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING")
    int recordFailureAtomically(
            @Param("id") Long id,
            @Param("workerId") String workerId,
            @Param("lastError") String lastError
    );

    @Query("SELECT o FROM FraudEvaluationOutbox o WHERE " +
            "(o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PENDING OR " +
            "(o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PROCESSING AND (o.leaseExpiresAt < :now OR o.lastAttemptAt < :stuckThreshold))) " +
            "AND o.nextAttemptAt <= :now AND o.attemptCount < o.maxAttempts " +
            "ORDER BY o.createdAt ASC")
    List<FraudEvaluationOutbox> findEligibleTasks(
            @Param("now") Instant now,
            @Param("stuckThreshold") Instant stuckThreshold,
            Pageable pageable
    );

    long countByStatus(FraudOutboxStatus status);

    long countByAttemptCountGreaterThan(int attempts);

    @Query("SELECT MIN(o.createdAt) FROM FraudEvaluationOutbox o WHERE o.status = com.securecommerce.platform.fraud.entity.FraudOutboxStatus.PENDING")
    Instant findOldestPendingCreatedAt();
}
