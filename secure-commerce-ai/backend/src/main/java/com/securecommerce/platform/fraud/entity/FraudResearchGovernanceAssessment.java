package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_governance_assessments", indexes = {
        @Index(name = "idx_res_gov_ds", columnList = "dataset_version, created_at DESC"),
        @Index(name = "idx_res_gov_status", columnList = "decision_status, created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchGovernanceAssessment {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "assessment_id", nullable = false, unique = true, length = 64)
    private String assessmentId;

    @Column(name = "policy_id", nullable = false, length = 64)
    private String policyId;

    @Column(name = "policy_version", nullable = false, length = 30)
    private String policyVersion;

    @Column(name = "dataset_version", nullable = false, length = 64)
    private String datasetVersion;

    @Column(name = "run_id", length = 64)
    private String runId;

    @Column(name = "bundle_id", length = 64)
    private String bundleId;

    @Column(name = "decision_status", nullable = false, length = 30)
    private String decisionStatus;

    @Column(name = "research_quality_score")
    private Double researchQualityScore;

    @Column(name = "checks_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String checksJson = "[]";

    @Column(name = "remediation_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String remediationJson = "[]";

    @Column(name = "missing_evidence_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String missingEvidenceJson = "[]";

    @Column(name = "created_by", nullable = false, length = 120)
    private String createdBy;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
