package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_shadow_evaluations", indexes = {
        @Index(name = "idx_fraud_shadow_order", columnList = "order_id"),
        @Index(name = "idx_fraud_shadow_model", columnList = "model_id, evaluated_at DESC"),
        @Index(name = "idx_fraud_shadow_disagreement", columnList = "score_disagreement DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudShadowEvaluation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "rule_risk_score", nullable = false)
    private int ruleRiskScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "rule_risk_level", nullable = false, length = 20)
    private RiskLevel ruleRiskLevel;

    @Column(name = "model_id", nullable = false, length = 50)
    private String modelId;

    @Column(name = "model_version", nullable = false, length = 30)
    private String modelVersion;

    @Column(name = "model_score", nullable = false)
    private int modelScore;

    @Column(name = "model_confidence")
    private Double modelConfidence;

    @Column(name = "score_disagreement", nullable = false)
    private int scoreDisagreement;

    @Column(name = "inference_time_ms", nullable = false)
    @Builder.Default
    private long inferenceTimeMs = 0L;

    @Column(name = "ml_probability")
    private Double mlProbability;

    @Column(name = "ml_threshold")
    private Double mlThreshold;

    @Column(name = "ml_prediction", length = 30)
    private String mlPrediction;

    @Column(name = "feature_schema_version", length = 20)
    private String featureSchemaVersion;

    @Column(name = "agreement")
    private Boolean agreement;

    @Column(name = "disagreement_type", length = 40)
    private String disagreementType;

    @Enumerated(EnumType.STRING)
    @Column(name = "evaluation_status", nullable = false, length = 40)
    @Builder.Default
    private ShadowEvaluationStatus evaluationStatus = ShadowEvaluationStatus.COMPLETED;

    @Column(name = "failure_reason", length = 255)
    private String failureReason;

    @CreationTimestamp
    @Column(name = "evaluated_at", nullable = false, updatable = false)
    private Instant evaluatedAt;
}
