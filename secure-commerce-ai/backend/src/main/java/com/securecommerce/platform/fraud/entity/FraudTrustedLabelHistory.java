package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_trusted_label_history", indexes = {
        @Index(name = "idx_trusted_label_hist_label", columnList = "label_id, label_version DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudTrustedLabelHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "label_id", nullable = false)
    private FraudTrustedLabel label;

    @Column(name = "label_version", nullable = false)
    private int labelVersion;

    @Column(name = "previous_outcome", length = 40)
    private String previousOutcome;

    @Column(name = "new_outcome", nullable = false, length = 40)
    private String newOutcome;

    @Column(name = "previous_review_status", length = 30)
    private String previousReviewStatus;

    @Column(name = "new_review_status", nullable = false, length = 30)
    private String newReviewStatus;

    @Column(name = "actor_ref", nullable = false, length = 120)
    private String actorRef;

    @Column(name = "correction_reason", columnDefinition = "TEXT")
    private String correctionReason;

    @Column(name = "evidence_reference", length = 255)
    private String evidenceReference;

    @Column(name = "correlation_id", nullable = false, length = 64)
    private String correlationId;

    @CreationTimestamp
    @Column(name = "changed_at", nullable = false, updatable = false)
    private Instant changedAt;
}
