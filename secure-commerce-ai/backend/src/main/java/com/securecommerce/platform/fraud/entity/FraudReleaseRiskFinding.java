package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_release_risk_findings", indexes = {
        @Index(name = "idx_rel_risk_assess", columnList = "assessment_id, created_at DESC"),
        @Index(name = "idx_rel_risk_severity", columnList = "severity, category, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudReleaseRiskFinding {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "finding_id", nullable = false, unique = true, length = 64)
    private String findingId;

    @Column(name = "assessment_id", nullable = false, length = 64)
    private String assessmentId;

    @Column(name = "category", nullable = false, length = 40)
    private String category;

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "description", nullable = false, columnDefinition = "TEXT")
    private String description;

    @Column(name = "evidence", nullable = false, columnDefinition = "TEXT")
    private String evidence;

    @Column(name = "affected_component", nullable = false, length = 120)
    private String affectedComponent;

    @Column(name = "remediation", nullable = false, columnDefinition = "TEXT")
    private String remediation;

    @Column(name = "validation_status", nullable = false, length = 30)
    private String validationStatus;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
