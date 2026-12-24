package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_hybrid_score_experiments", indexes = {
        @Index(name = "idx_hybrid_exp_order", columnList = "order_id"),
        @Index(name = "idx_hybrid_exp_computed", columnList = "computed_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudHybridScoreExperiment {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @Column(name = "rule_score", nullable = false)
    private int ruleScore;

    @Column(name = "ml_probability")
    private Double mlProbability;

    @Column(name = "rule_weight", nullable = false)
    private double ruleWeight;

    @Column(name = "ml_weight", nullable = false)
    private double mlWeight;

    @Column(name = "hybrid_score")
    private Integer hybridScore;

    @Column(name = "status", nullable = false, length = 30)
    private String status;

    @Column(name = "model_id", nullable = false, length = 64)
    private String modelId;

    @Column(name = "model_version", nullable = false, length = 30)
    private String modelVersion;

    @Column(name = "feature_schema_version", nullable = false, length = 20)
    @Builder.Default
    private String featureSchemaVersion = "1.0.0";

    @CreationTimestamp
    @Column(name = "computed_at", nullable = false, updatable = false)
    private Instant computedAt;
}
