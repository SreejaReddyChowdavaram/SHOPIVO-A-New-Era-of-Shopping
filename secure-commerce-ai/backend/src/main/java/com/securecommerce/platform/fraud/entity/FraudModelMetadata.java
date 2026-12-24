package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_model_metadata", indexes = {
        @Index(name = "idx_fraud_models_status", columnList = "status")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudModelMetadata {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "model_id", nullable = false, unique = true, length = 50)
    private String modelId;

    @Column(name = "model_name", nullable = false, length = 100)
    private String modelName;

    @Column(name = "model_version", nullable = false, length = 30)
    private String modelVersion;

    @Column(name = "model_type", nullable = false, length = 50)
    private String modelType;

    @Column(name = "feature_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String featureSchemaVersion = "1.0.0";

    @Column(name = "training_dataset_version", length = 50)
    private String trainingDatasetVersion;

    @Column(name = "evaluation_metrics", columnDefinition = "TEXT")
    private String evaluationMetrics;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "INACTIVE"; // ACTIVE, SHADOW, INACTIVE

    @Column(name = "description", columnDefinition = "TEXT")
    private String description;

    @Column(name = "governance_status", nullable = false, length = 30)
    @Builder.Default
    private String governanceStatus = "REGISTERED";

    @Column(name = "validation_status", nullable = false, length = 40)
    @Builder.Default
    private String validationStatus = "NOT_VALIDATED";

    @Column(name = "validation_report_ref", length = 100)
    private String validationReportRef;

    @Column(name = "experiment_id", length = 64)
    private String experimentId;

    @Column(name = "dataset_checksum", length = 64)
    private String datasetChecksum;

    @Column(name = "feature_manifest_checksum", length = 64)
    private String featureManifestChecksum;

    @Column(name = "artifact_checksum", length = 64)
    private String artifactChecksum;

    @Column(name = "validated_at")
    private Instant validatedAt;

    @Column(name = "approved_at")
    private Instant approvedAt;

    @Column(name = "approved_by", length = 100)
    private String approvedBy;

    @Column(name = "rejected_at")
    private Instant rejectedAt;

    @Column(name = "rejection_reason", columnDefinition = "TEXT")
    private String rejectionReason;

    @Column(name = "archived_at")
    private Instant archivedAt;

    @Column(name = "governance_notes", columnDefinition = "TEXT")
    private String governanceNotes;

    @Version
    @Column(name = "version", nullable = false)
    @Builder.Default
    private Long version = 0L;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
