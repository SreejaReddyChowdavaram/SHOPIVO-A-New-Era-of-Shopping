package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_experiment_runs", indexes = {
        @Index(name = "idx_exp_run_batch", columnList = "batch_id, created_at DESC"),
        @Index(name = "idx_exp_run_status", columnList = "status, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudExperimentRun {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, unique = true, length = 64)
    private String runId;

    @Column(name = "batch_id", length = 64)
    private String batchId;

    @Column(name = "config_id", nullable = false, length = 64)
    private String configId;

    @Column(name = "config_checksum", nullable = false, length = 128)
    private String configChecksum;

    @Column(name = "dataset_version", nullable = false, length = 64)
    private String datasetVersion;

    @Column(name = "dataset_checksum", length = 128)
    private String datasetChecksum;

    @Column(name = "algorithm", nullable = false, length = 50)
    private String algorithm;

    @Column(name = "random_seed", nullable = false)
    @Builder.Default
    private int randomSeed = 42;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "CREATED";

    @Column(name = "reproducibility_status", nullable = false, length = 40)
    @Builder.Default
    private String reproducibilityStatus = "CONFIGURATION_REPRODUCIBLE";

    @Column(name = "reproducibility_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String reproducibilityJson = "{}";

    @Column(name = "metrics_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String metricsJson = "{}";

    @Column(name = "failure_category", length = 60)
    private String failureCategory;

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "failure_stage", length = 60)
    private String failureStage;

    @Column(name = "retry_eligible", nullable = false)
    @Builder.Default
    private boolean retryEligible = false;

    @Column(name = "retry_count", nullable = false)
    @Builder.Default
    private int retryCount = 0;

    @Column(name = "previous_run_id", length = 64)
    private String previousRunId;

    @Column(name = "execution_log", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String executionLog = "";

    @Column(name = "duration_ms")
    private Double durationMs;

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "started_at")
    private Instant startedAt;

    @Column(name = "completed_at")
    private Instant completedAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
