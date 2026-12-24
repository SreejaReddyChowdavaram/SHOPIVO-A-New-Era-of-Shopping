package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.user.entity.User;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

/**
 * FraudAlert — Administrative alert record for suspicious transactions or anomalous activity.
 * Workflow status (OPEN, INVESTIGATING, RESOLVED, FALSE_POSITIVE) is maintained independently
 * from ground-truth adjudication outcomes (CONFIRMED_FRAUD, LEGITIMATE_TRANSACTION, etc.).
 */
@Entity
@Table(name = "fraud_alerts", indexes = {
        @Index(name = "idx_fraud_alerts_user", columnList = "user_id"),
        @Index(name = "idx_fraud_alerts_order", columnList = "order_id"),
        @Index(name = "idx_fraud_alerts_status", columnList = "status"),
        @Index(name = "idx_fraud_alerts_severity", columnList = "severity"),
        @Index(name = "idx_fraud_alerts_created_at", columnList = "created_at DESC"),
        @Index(name = "idx_fraud_alerts_order_status", columnList = "order_id, status"),
        @Index(name = "idx_fraud_alerts_adjudication_outcome", columnList = "adjudication_outcome")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudAlert {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "user_id", nullable = false)
    private User user;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "order_id")
    private Order order;

    @Column(name = "alert_type", nullable = false, length = 50)
    private String alertType;

    @Enumerated(EnumType.STRING)
    @Column(name = "severity", nullable = false, length = 20)
    private AlertSeverity severity;

    @Column(nullable = false, columnDefinition = "TEXT")
    private String description;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 30)
    @Builder.Default
    private AlertStatus status = AlertStatus.OPEN;

    @Column(name = "resolution_note", columnDefinition = "TEXT")
    private String resolutionNote;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "resolved_by")
    private User resolvedBy;

    @Column(name = "resolved_at")
    private Instant resolvedAt;

    // Ground-Truth Adjudication Model
    @Enumerated(EnumType.STRING)
    @Column(name = "adjudication_outcome", nullable = false, length = 30)
    @Builder.Default
    private FraudAdjudicationOutcome adjudicationOutcome = FraudAdjudicationOutcome.UNVERIFIED;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "adjudicated_by")
    private User adjudicatedBy;

    @Column(name = "adjudicated_at")
    private Instant adjudicatedAt;

    @Column(name = "adjudication_notes", columnDefinition = "TEXT")
    private String adjudicationNotes;

    @Column(name = "label_maturity", nullable = false, length = 30)
    @Builder.Default
    private String labelMaturity = "NOT_REVIEWED";

    @Column(name = "evidence_reference", length = 255)
    private String evidenceReference;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
