package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_dataset_versions", indexes = {
        @Index(name = "idx_dataset_ver_created", columnList = "created_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudDatasetVersion {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "dataset_version", nullable = false, unique = true, length = 64)
    private String datasetVersion;

    @Column(name = "schema_version", nullable = false, length = 20)
    @Builder.Default
    private String schemaVersion = "1.0.0";

    @Column(name = "feature_manifest_version", nullable = false, length = 20)
    @Builder.Default
    private String featureManifestVersion = "1.0.0";

    @Column(name = "source_period_start")
    private Instant sourcePeriodStart;

    @Column(name = "source_period_end")
    private Instant sourcePeriodEnd;

    @Column(name = "eligible_count", nullable = false)
    private int eligibleCount;

    @Column(name = "excluded_count", nullable = false)
    private int excludedCount;

    @Column(name = "fraud_count", nullable = false)
    private int fraudCount;

    @Column(name = "legitimate_count", nullable = false)
    private int legitimateCount;

    @Column(name = "label_coverage_pct", nullable = false)
    private double labelCoveragePct;

    @Column(name = "class_distribution_json", nullable = false, columnDefinition = "TEXT")
    private String classDistributionJson;

    @Column(name = "exclusion_summary_json", nullable = false, columnDefinition = "TEXT")
    private String exclusionSummaryJson;

    @Column(name = "data_quality_json", nullable = false, columnDefinition = "TEXT")
    private String dataQualityJson;

    @Column(name = "export_checksum", nullable = false, length = 128)
    private String exportChecksum;

    @Column(name = "export_format", nullable = false, length = 20)
    @Builder.Default
    private String exportFormat = "CSV";

    @Column(name = "methodology", nullable = false, columnDefinition = "TEXT")
    private String methodology;

    @Column(name = "created_by", nullable = false, length = 100)
    private String createdBy;

    @Column(name = "label_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String labelSchemaVersion = "1.0.0";

    @Column(name = "construction_mode", nullable = false, length = 40)
    @Builder.Default
    private String constructionMode = "STRICT_ADJUDICATED";

    @Column(name = "split_strategy", nullable = false, length = 40)
    @Builder.Default
    private String splitStrategy = "GROUP_CHRONOLOGICAL";

    @Column(name = "temporal_cutoff")
    private Instant temporalCutoff;

    @Column(name = "label_availability_cutoff")
    private Instant labelAvailabilityCutoff;

    @Column(name = "feature_manifest_checksum", length = 128)
    private String featureManifestChecksum;

    @Column(name = "manifest_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String manifestJson = "{}";

    @Column(name = "leakage_report_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String leakageReportJson = "{}";

    @Column(name = "readiness_report_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String readinessReportJson = "{}";

    @Column(name = "generation_status", nullable = false, length = 30)
    @Builder.Default
    private String generationStatus = "COMPLETED";

    @Column(name = "leakage_status", nullable = false, length = 30)
    @Builder.Default
    private String leakageStatus = "PASSED";

    @Column(name = "readiness_status", nullable = false, length = 30)
    @Builder.Default
    private String readinessStatus = "NOT_READY";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
