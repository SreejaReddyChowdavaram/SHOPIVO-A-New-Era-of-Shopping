package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_ml_monitoring_runs", indexes = {
        @Index(name = "idx_ml_mon_runs_created", columnList = "created_at DESC"),
        @Index(name = "idx_ml_mon_runs_status", columnList = "overall_status, created_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudMlMonitoringRun {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "run_id", nullable = false, unique = true, length = 64)
    private String runId;

    @Column(name = "config_version", nullable = false, length = 20)
    @Builder.Default
    private String configVersion = "1.0.0";

    @Column(name = "dataset_version", length = 64)
    private String datasetVersion;

    @Column(name = "dataset_checksum", length = 64)
    private String datasetChecksum;

    @Column(name = "model_id", length = 64)
    private String modelId;

    @Column(name = "model_version", length = 30)
    private String modelVersion;

    @Column(name = "feature_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String featureSchemaVersion = "1.0.0";

    @Column(name = "data_origin", nullable = false, length = 30)
    @Builder.Default
    private String dataOrigin = "REAL_PERSISTED";

    @Column(name = "reference_sample_size", nullable = false)
    @Builder.Default
    private int referenceSampleSize = 0;

    @Column(name = "current_sample_size", nullable = false)
    @Builder.Default
    private int currentSampleSize = 0;

    @Column(name = "data_quality_score", nullable = false)
    @Builder.Default
    private double dataQualityScore = 0.0;

    @Column(name = "data_quality_status", nullable = false, length = 30)
    @Builder.Default
    private String dataQualityStatus = "NO_DATA";

    @Column(name = "drift_status", nullable = false, length = 30)
    @Builder.Default
    private String driftStatus = "INSUFFICIENT_SAMPLE";

    @Column(name = "performance_status", nullable = false, length = 30)
    @Builder.Default
    private String performanceStatus = "INSUFFICIENT_LABELS";

    @Column(name = "overall_status", nullable = false, length = 30)
    @Builder.Default
    private String overallStatus = "COMPLETED";

    @Column(name = "drift_report_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String driftReportJson = "{}";

    @Column(name = "data_quality_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String dataQualityJson = "{}";

    @Column(name = "performance_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String performanceJson = "{}";

    @Column(name = "alert_summary_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String alertSummaryJson = "{}";

    @Column(name = "execution_duration_ms")
    private Double executionDurationMs;

    @Column(name = "failure_details", columnDefinition = "TEXT")
    private String failureDetails;

    @Column(name = "triggered_by", nullable = false, length = 100)
    @Builder.Default
    private String triggeredBy = "ADMIN";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
