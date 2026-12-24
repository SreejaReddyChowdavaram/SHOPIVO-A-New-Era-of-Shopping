package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_insights", indexes = {
        @Index(name = "idx_res_ins_status", columnList = "status, last_detected_at DESC"),
        @Index(name = "idx_res_ins_cat", columnList = "category, severity")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchInsight {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "insight_id", nullable = false, unique = true, length = 64)
    private String insightId;

    @Column(name = "dedup_key", nullable = false, unique = true, length = 180)
    private String dedupKey;

    @Column(name = "category", nullable = false, length = 40)
    private String category;

    @Column(name = "title", nullable = false, length = 200)
    private String title;

    @Column(name = "observed_facts", nullable = false, columnDefinition = "TEXT")
    private String observedFacts;

    @Column(name = "system_interpretation", nullable = false, columnDefinition = "TEXT")
    private String systemInterpretation;

    @Column(name = "recommended_action", nullable = false, columnDefinition = "TEXT")
    private String recommendedAction;

    @Column(name = "severity", nullable = false, length = 20)
    private String severity;

    @Column(name = "priority", nullable = false, length = 10)
    private String priority;

    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private String status = "ACTIVE";

    @Column(name = "rule_id", nullable = false, length = 40)
    private String ruleId;

    @Column(name = "rule_version", nullable = false, length = 20)
    @Builder.Default
    private String ruleVersion = "1.0.0";

    @Column(name = "confidence_classification", nullable = false, length = 40)
    @Builder.Default
    private String confidenceClassification = "HIGH_EVIDENCE";

    @Column(name = "evidence_refs_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String evidenceRefsJson = "[]";

    @Column(name = "related_entities_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String relatedEntitiesJson = "{}";

    @Column(name = "occurrence_count", nullable = false)
    @Builder.Default
    private int occurrenceCount = 1;

    @Column(name = "first_detected_at", nullable = false)
    private Instant firstDetectedAt;

    @Column(name = "last_detected_at", nullable = false)
    private Instant lastDetectedAt;

    @Column(name = "dismissal_reason", columnDefinition = "TEXT")
    private String dismissalReason;

    @Column(name = "updated_by", length = 120)
    private String updatedBy;

    @Version
    @Column(name = "version", nullable = false)
    private long version;
}
