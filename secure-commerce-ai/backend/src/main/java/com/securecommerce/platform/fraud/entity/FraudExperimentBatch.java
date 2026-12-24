package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_experiment_batches", indexes = {
        @Index(name = "idx_exp_batch_status", columnList = "status, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudExperimentBatch {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "batch_id", nullable = false, unique = true, length = 64)
    private String batchId;

    @Column(name = "batch_name", nullable = false, length = 120)
    private String batchName;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "QUEUED";

    @Column(name = "max_concurrency", nullable = false)
    @Builder.Default
    private int maxConcurrency = 2;

    @Column(name = "max_retries", nullable = false)
    @Builder.Default
    private int maxRetries = 2;

    @Column(name = "total_runs", nullable = false)
    private int totalRuns;

    @Column(name = "completed_runs", nullable = false)
    private int completedRuns;

    @Column(name = "failed_runs", nullable = false)
    private int failedRuns;

    @Column(name = "cancelled_runs", nullable = false)
    private int cancelledRuns;

    @Column(name = "idempotency_key", unique = true, length = 128)
    private String idempotencyKey;

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;
}
