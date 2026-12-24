package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_experiment_recovery_records", indexes = {
        @Index(name = "idx_exp_recovery_run_id",  columnList = "run_id"),
        @Index(name = "idx_exp_recovery_status",  columnList = "recovery_status, created_at DESC"),
        @Index(name = "idx_exp_recovery_created", columnList = "created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudExperimentRecoveryRecord {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recovery_id", nullable = false, unique = true, length = 64)
    private String recoveryId;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "batch_id", length = 64)
    private String batchId;

    @Column(name = "config_id", nullable = false, length = 64)
    private String configId;

    @Column(name = "detected_status", nullable = false, length = 30)
    private String detectedStatus;

    @Column(name = "recovery_action", nullable = false, length = 60)
    private String recoveryAction;

    @Column(name = "recovery_status", nullable = false, length = 30)
    @Builder.Default
    private String recoveryStatus = "PENDING";

    @Column(name = "stale_duration_ms")
    private Long staleDurationMs;

    @Column(name = "stale_since")
    private Instant staleSince;

    @Column(name = "failure_reason", columnDefinition = "TEXT")
    private String failureReason;

    @Column(name = "recovery_note", columnDefinition = "TEXT")
    private String recoveryNote;

    @Column(name = "initiated_by", nullable = false, length = 120)
    @Builder.Default
    private String initiatedBy = "SYSTEM";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "applied_at")
    private Instant appliedAt;
}
