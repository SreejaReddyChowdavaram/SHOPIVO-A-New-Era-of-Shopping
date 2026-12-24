package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_model_evaluations", indexes = {
        @Index(name = "idx_fraud_model_eval_evaluated_at", columnList = "evaluated_at DESC"),
        @Index(name = "idx_fraud_model_eval_model_ver", columnList = "model_id, model_version, evaluated_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudModelEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "evaluation_id", nullable = false, unique = true, length = 64)
    private String evaluationId;

    @Column(name = "evaluation_version", nullable = false, length = 20)
    @Builder.Default
    private String evaluationVersion = "1.0.0";

    @Column(name = "model_id", nullable = false, length = 64)
    private String modelId;

    @Column(name = "model_name", nullable = false, length = 100)
    private String modelName;

    @Column(name = "model_version", nullable = false, length = 30)
    private String modelVersion;

    @Column(name = "model_checksum", length = 128)
    private String modelChecksum;

    @Column(name = "feature_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String featureSchemaVersion = "1.0.0";

    @Column(name = "dataset_version", nullable = false, length = 50)
    private String datasetVersion;

    @Column(name = "sample_size", nullable = false)
    @Builder.Default
    private int sampleSize = 0;

    @Column(name = "fraud_count", nullable = false)
    @Builder.Default
    private int fraudCount = 0;

    @Column(name = "legitimate_count", nullable = false)
    @Builder.Default
    private int legitimateCount = 0;

    @Column(name = "label_coverage_pct", nullable = false)
    @Builder.Default
    private double labelCoveragePct = 0.0;

    @Column(name = "is_sufficient_sample", nullable = false)
    @Builder.Default
    private boolean sufficientSample = false;

    @Column(name = "dataset_quality_json", nullable = false, columnDefinition = "TEXT")
    private String datasetQualityJson;

    @Column(name = "comparison_json", nullable = false, columnDefinition = "TEXT")
    private String comparisonJson;

    @Column(name = "thresholds_json", nullable = false, columnDefinition = "TEXT")
    private String thresholdsJson;

    @Column(name = "calibration_json", nullable = false, columnDefinition = "TEXT")
    private String calibrationJson;

    @Column(name = "limitations_json", nullable = false, columnDefinition = "TEXT")
    private String limitationsJson;

    @Column(name = "evaluated_at", nullable = false)
    private Instant evaluatedAt;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
