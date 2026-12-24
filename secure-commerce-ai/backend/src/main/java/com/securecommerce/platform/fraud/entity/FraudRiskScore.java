package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.payment.entity.Payment;
import com.securecommerce.platform.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * FraudRiskScore — Stores transaction risk scoring decisions and explainable factor breakdown.
 */
@Entity
@Table(name = "fraud_risk_scores", indexes = {
        @Index(name = "idx_fraud_scores_order", columnList = "order_id"),
        @Index(name = "idx_fraud_scores_user", columnList = "user_id"),
        @Index(name = "idx_fraud_scores_level", columnList = "risk_level"),
        @Index(name = "idx_fraud_scores_evaluated_at", columnList = "evaluated_at DESC"),
        @Index(name = "idx_fraud_scores_user_time", columnList = "user_id, evaluated_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudRiskScore {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "payment_id")
    private Payment payment;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @Column(name = "risk_score", nullable = false)
    private int riskScore;

    @Enumerated(EnumType.STRING)
    @Column(name = "risk_level", nullable = false, length = 20)
    private RiskLevel riskLevel;

    /**
     * JSON string containing the array of RiskFactor breakdown items.
     */
    @Column(name = "risk_factors", nullable = false, columnDefinition = "TEXT")
    private String riskFactors;

    @Enumerated(EnumType.STRING)
    @Column(name = "decision", nullable = false, length = 30)
    @Builder.Default
    private FraudDecision decision = FraudDecision.MONITOR;

    @Column(name = "engine_version", length = 20)
    @Builder.Default
    private String engineVersion = "2.0";

    @CreationTimestamp
    @Column(name = "evaluated_at", nullable = false, updatable = false)
    private Instant evaluatedAt;
}
