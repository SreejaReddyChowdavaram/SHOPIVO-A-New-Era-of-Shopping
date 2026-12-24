package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_retry_attempt_log", indexes = {
        @Index(name = "idx_retry_op",      columnList = "operation_type, operation_id, created_at DESC"),
        @Index(name = "idx_retry_outcome", columnList = "outcome, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudRetryAttemptLog {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "attempt_id", nullable = false, unique = true, length = 64)
    private String attemptId;

    @Column(name = "operation_type", nullable = false, length = 60)
    private String operationType;

    @Column(name = "operation_id", nullable = false, length = 64)
    private String operationId;

    @Column(name = "attempt_number", nullable = false)
    private int attemptNumber;

    @Column(name = "max_attempts", nullable = false)
    private int maxAttempts;

    @Column(name = "outcome", nullable = false, length = 30)
    private String outcome; // SUCCESS, FAILED, EXHAUSTED, SKIPPED

    @Column(name = "failure_category", length = 60)
    private String failureCategory;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "is_retryable", nullable = false)
    @Builder.Default
    private boolean isRetryable = false;

    @Column(name = "backoff_ms")
    private Long backoffMs;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
