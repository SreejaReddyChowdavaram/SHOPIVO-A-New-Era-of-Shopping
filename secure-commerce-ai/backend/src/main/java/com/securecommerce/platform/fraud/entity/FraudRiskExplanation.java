package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * FraudRiskExplanation — Historical snapshot of explainable fraud factors,
 * feature values, and administrator summary generated at evaluation time.
 */
@Entity
@Table(name = "fraud_risk_explanations", indexes = {
        @Index(name = "idx_fraud_explanations_order", columnList = "order_id"),
        @Index(name = "idx_fraud_explanations_risk_score", columnList = "risk_score_id"),
        @Index(name = "idx_fraud_explanations_eval_at", columnList = "evaluated_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudRiskExplanation {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "risk_score_id")
    private FraudRiskScore riskScore;

    @Column(name = "risk_score", nullable = false)
    private int score;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 20)
    private RiskLevel riskLevel;

    @Column(name = "engine_version", nullable = false, length = 20)
    @Builder.Default
    private String engineVersion = "2.0";

    @Column(name = "explanation_summary", nullable = false, columnDefinition = "TEXT")
    private String explanationSummary;

    @Column(name = "rule_contributions", nullable = false, columnDefinition = "TEXT")
    private String ruleContributions;

    @Column(name = "feature_snapshot", nullable = false, columnDefinition = "TEXT")
    private String featureSnapshot;

    @CreationTimestamp
    @Column(name = "evaluated_at", nullable = false, updatable = false)
    private Instant evaluatedAt;
}
