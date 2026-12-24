package com.securecommerce.platform.fraud.entity;

import com.securecommerce.platform.order.entity.Order;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_adjudication_history", indexes = {
        @Index(name = "idx_adj_hist_order", columnList = "order_id, adjudicated_at DESC"),
        @Index(name = "idx_adj_hist_alert", columnList = "alert_id, adjudicated_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudAdjudicationHistory {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @ManyToOne(fetch = FetchType.LAZY, optional = false)
    @JoinColumn(name = "order_id", nullable = false)
    private Order order;

    @ManyToOne(fetch = FetchType.LAZY)
    @JoinColumn(name = "alert_id")
    private FraudAlert alert;

    @Column(name = "previous_outcome", length = 30)
    private String previousOutcome;

    @Column(name = "new_outcome", nullable = false, length = 30)
    private String newOutcome;

    @Column(name = "label_maturity", nullable = false, length = 30)
    @Builder.Default
    private String labelMaturity = "REVIEWED";

    @Column(name = "evidence_reference", length = 255)
    private String evidenceReference;

    @Column(name = "reason", columnDefinition = "TEXT")
    private String reason;

    @Column(name = "adjudicated_by", nullable = false, length = 100)
    private String adjudicatedBy;

    @CreationTimestamp
    @Column(name = "adjudicated_at", nullable = false, updatable = false)
    private Instant adjudicatedAt;
}
