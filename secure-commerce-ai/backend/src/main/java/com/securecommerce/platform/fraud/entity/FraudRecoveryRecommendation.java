package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_recovery_recommendations", indexes = {
        @Index(name = "idx_rec_rec_category", columnList = "failure_category, recovery_status, created_at DESC"),
        @Index(name = "idx_rec_rec_severity", columnList = "severity, recovery_status, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudRecoveryRecommendation {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "recommendation_id", nullable = false, unique = true, length = 64)
    private String recommendationId;

    @Column(name = "failure_category", nullable = false, length = 60)
    private String failureCategory;

    @Column(name = "affected_resource", length = 60)
    private String affectedResource;

    @Column(name = "resource_id", length = 64)
    private String resourceId;

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "observed_evidence", nullable = false, columnDefinition = "TEXT")
    private String observedEvidence;

    @Column(name = "recommended_action", nullable = false, columnDefinition = "TEXT")
    private String recommendedAction;

    @Column(name = "recovery_status", nullable = false, length = 30)
    @Builder.Default
    private String recoveryStatus = "OPEN";

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @Column(name = "resolved_at")
    private Instant resolvedAt;
}
