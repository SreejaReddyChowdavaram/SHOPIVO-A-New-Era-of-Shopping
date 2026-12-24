package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_deployment_readiness_assessments", indexes = {
        @Index(name = "idx_dep_assess_created", columnList = "created_at DESC"),
        @Index(name = "idx_dep_assess_status", columnList = "readiness_status, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudDeploymentReadinessAssessment {

    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "assessment_id", nullable = false, unique = true, length = 64)
    private String assessmentId;

    @Column(name = "active_profile", nullable = false, length = 64)
    private String activeProfile;

    @Column(name = "readiness_status", nullable = false, length = 30)
    private String readinessStatus;

    @Column(name = "total_checks", nullable = false)
    private int totalChecks;

    @Column(name = "pass_count", nullable = false)
    private int passCount;

    @Column(name = "warning_count", nullable = false)
    private int warningCount;

    @Column(name = "fail_count", nullable = false)
    private int failCount;

    @Column(name = "not_verified_count", nullable = false)
    private int notVerifiedCount;

    @Column(name = "summary_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String summaryJson = "{}";

    @Column(name = "evidence_checksum", length = 128)
    private String evidenceChecksum;

    @Column(name = "assessed_by", nullable = false, length = 120)
    @Builder.Default
    private String assessedBy = "SYSTEM";

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
