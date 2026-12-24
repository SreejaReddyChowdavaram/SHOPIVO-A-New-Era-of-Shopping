package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_model_promotion_requests", indexes = {
        @Index(name = "idx_promo_req_status", columnList = "request_status, created_at DESC"),
        @Index(name = "idx_promo_req_model", columnList = "model_id, model_version")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudModelPromotionRequest {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "request_id", nullable = false, unique = true, length = 64)
    private String requestId;

    @Column(name = "model_id", nullable = false, length = 64)
    private String modelId;

    @Column(name = "model_version", nullable = false, length = 30)
    private String modelVersion;

    @Column(name = "current_status", nullable = false, length = 20)
    private String currentStatus;

    @Column(name = "target_status", nullable = false, length = 20)
    private String targetStatus;

    @Column(name = "deployment_mode", nullable = false, length = 30)
    private String deploymentMode;

    @Column(name = "canary_percentage", nullable = false)
    @Builder.Default
    private int canaryPercentage = 0;

    @Column(name = "rule_weight", nullable = false)
    @Builder.Default
    private double ruleWeight = 1.0;

    @Column(name = "ml_weight", nullable = false)
    @Builder.Default
    private double mlWeight = 0.0;

    @Column(name = "evaluation_id", nullable = false, length = 64)
    private String evaluationId;

    @Column(name = "reason", nullable = false, columnDefinition = "TEXT")
    private String reason;

    @Column(name = "requested_by", nullable = false, length = 100)
    private String requestedBy;

    @Column(name = "request_status", nullable = false, length = 20)
    @Builder.Default
    private String requestStatus = "PENDING";

    @Column(name = "reviewed_by", length = 100)
    private String reviewedBy;

    @Column(name = "review_notes", columnDefinition = "TEXT")
    private String reviewNotes;

    @Column(name = "reviewed_at")
    private Instant reviewedAt;

    @Column(name = "expires_at", nullable = false)
    private Instant expiresAt;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
