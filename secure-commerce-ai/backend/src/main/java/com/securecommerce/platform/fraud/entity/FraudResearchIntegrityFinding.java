package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_integrity_findings", indexes = {
        @Index(name = "idx_res_int_find_run", columnList = "run_id, severity"),
        @Index(name = "idx_res_int_find_stat", columnList = "resolution_status, detected_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchIntegrityFinding {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "finding_id", nullable = false, unique = true, length = 64)
    private String findingId;

    @Column(name = "run_id", nullable = false, length = 64)
    private String runId;

    @Column(name = "category", nullable = false, length = 40)
    private String category;

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "entity_type", nullable = false, length = 50)
    private String entityType;

    @Column(name = "entity_ref", nullable = false, length = 120)
    private String entityRef;

    @Column(name = "observed_issue", nullable = false, columnDefinition = "TEXT")
    private String observedIssue;

    @Column(name = "recommended_action", nullable = false, columnDefinition = "TEXT")
    private String recommendedAction;

    @Column(name = "resolution_status", nullable = false, length = 30)
    @Builder.Default
    private String resolutionStatus = "OPEN";

    @CreationTimestamp
    @Column(name = "detected_at", nullable = false, updatable = false)
    private Instant detectedAt;
}
