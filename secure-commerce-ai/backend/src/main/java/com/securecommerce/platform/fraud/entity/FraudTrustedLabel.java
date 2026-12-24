package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_trusted_labels", indexes = {
        @Index(name = "idx_trusted_labels_outcome", columnList = "adjudication_outcome"),
        @Index(name = "idx_trusted_labels_review", columnList = "review_status"),
        @Index(name = "idx_trusted_labels_available", columnList = "label_available_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudTrustedLabel {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "label_uuid", nullable = false, unique = true, length = 64)
    private String labelUuid;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false, unique = true)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alert_id")
    private FraudAlert alert;

    @Column(name = "adjudication_outcome", nullable = false, length = 40)
    private String adjudicationOutcome;

    @Column(name = "review_status", nullable = false, length = 30)
    @Builder.Default
    private String reviewStatus = "PENDING_REVIEW";

    @Column(name = "label_source", nullable = false, length = 40)
    @Builder.Default
    private String labelSource = "ADMIN_ADJUDICATION";

    @Column(name = "adjudicator_ref", nullable = false, length = 120)
    private String adjudicatorRef;

    @Column(name = "adjudicated_at", nullable = false)
    private Instant adjudicatedAt;

    @Column(name = "label_available_at", nullable = false)
    private Instant labelAvailableAt;

    @Column(name = "evidence_reference", length = 255)
    private String evidenceReference;

    @Column(name = "confidence_score")
    private Double confidenceScore;

    @Column(name = "label_version", nullable = false)
    @Builder.Default
    private int labelVersion = 1;

    @Column(name = "correlation_id", nullable = false, length = 64)
    private String correlationId;

    @Column(name = "dispute_flag", nullable = false)
    @Builder.Default
    private boolean disputeFlag = false;

    @Column(name = "dispute_reason", columnDefinition = "TEXT")
    private String disputeReason;

    @Version
    @Column(name = "version", nullable = false)
    private long version;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
