package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_ml_experiments", indexes = {
        @Index(name = "idx_ml_exp_status", columnList = "status, created_at DESC"),
        @Index(name = "idx_ml_exp_dataset", columnList = "dataset_version, created_at DESC"),
        @Index(name = "idx_ml_exp_algo", columnList = "algorithm, created_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudMlExperiment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "experiment_id", nullable = false, unique = true, length = 64)
    private String experimentId;

    @Column(name = "experiment_name", nullable = false, length = 120)
    private String experimentName;

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "algorithm", nullable = false, length = 50)
    private String algorithm;

    @Column(name = "dataset_version", nullable = false, length = 64)
    private String datasetVersion;

    @Column(name = "feature_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String featureSchemaVersion = "1.0.0";

    @Column(name = "label_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String labelSchemaVersion = "1.0.0";

    @Column(name = "split_strategy", nullable = false, length = 30)
    private String splitStrategy;

    @Column(name = "random_seed", nullable = false)
    @Builder.Default
    private int randomSeed = 42;

    @Column(name = "imbalance_strategy", nullable = false, length = 30)
    @Builder.Default
    private String imbalanceStrategy = "class_weight";

    @Column(name = "max_combinations", nullable = false)
    @Builder.Default
    private int maxCombinations = 1;

    @Column(name = "hyperparameters_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String hyperparametersJson = "{}";

    @Column(name = "training_config_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String trainingConfigJson = "{}";

    @Column(name = "dataset_checksum", length = 128)
    private String datasetChecksum;

    @Column(name = "manifest_checksum", length = 128)
    private String manifestChecksum;

    @Column(name = "artifact_checksum", length = 128)
    private String artifactChecksum;

    @Column(name = "artifact_path", length = 255)
    private String artifactPath;

    @Column(name = "metrics_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String metricsJson = "{}";

    @Column(name = "calibration_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String calibrationJson = "{}";

    @Column(name = "explainability_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String explainabilityJson = "{}";

    @Column(name = "validation_status", nullable = false, length = 40)
    @Builder.Default
    private String validationStatus = "NOT_VALIDATED";

    @Column(name = "readiness_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String readinessJson = "{}";

    @Column(name = "validation_report_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String validationReportJson = "{}";

    @Column(name = "benchmark_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String benchmarkJson = "{}";

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "QUEUED";

    @Column(name = "failure_reason", length = 500)
    private String failureReason;

    @Column(name = "training_duration_ms")
    private Double trainingDurationMs;

    @Column(name = "inference_latency_ms")
    private Double inferenceLatencyMs;

    @Column(name = "p95_latency_ms")
    private Double p95LatencyMs;

    @Column(name = "artifact_size_bytes")
    private Long artifactSizeBytes;

    @Column(name = "python_version", length = 30)
    private String pythonVersion;

    @Column(name = "library_versions_json", columnDefinition = "TEXT")
    private String libraryVersionsJson;

    @Column(name = "created_by", nullable = false, length = 100)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "completed_at")
    private Instant completedAt;
}
