package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_insight_history", indexes = {
        @Index(name = "idx_res_ins_hist_id", columnList = "insight_id, changed_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchInsightHistory {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "insight_id", nullable = false, length = 64)
    private String insightId;

    @Column(name = "previous_status", length = 30)
    private String previousStatus;

    @Column(name = "new_status", nullable = false, length = 30)
    private String newStatus;

    @Column(name = "action_type", nullable = false, length = 40)
    private String actionType;

    @Column(name = "actor_ref", nullable = false, length = 120)
    private String actorRef;

    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "rule_version", nullable = false, length = 20)
    @Builder.Default
    private String ruleVersion = "1.0.0";

    @CreationTimestamp
    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;
}
