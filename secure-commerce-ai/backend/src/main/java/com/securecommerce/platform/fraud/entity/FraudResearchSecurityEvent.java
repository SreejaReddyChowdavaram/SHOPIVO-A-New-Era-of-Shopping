package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_security_events", indexes = {
        @Index(name = "idx_res_sec_ev_cat", columnList = "category, created_at DESC"),
        @Index(name = "idx_res_sec_ev_out", columnList = "outcome, created_at DESC"),
        @Index(name = "idx_res_sec_ev_created", columnList = "created_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchSecurityEvent {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "event_id", nullable = false, unique = true, length = 64)
    private String eventId;

    @Column(name = "category", nullable = false, length = 40)
    private String category;

    @Column(name = "event_type", nullable = false, length = 60)
    private String eventType;

    @Column(name = "actor_ref", nullable = false, length = 120)
    private String actorRef;

    @Column(name = "operation", nullable = false, length = 120)
    private String operation;

    @Column(name = "resource_type", length = 60)
    private String resourceType;

    @Column(name = "resource_ref", length = 120)
    private String resourceRef;

    @Column(name = "outcome", nullable = false, length = 30)
    private String outcome;

    @Column(name = "correlation_id", length = 64)
    private String correlationId;

    @Column(name = "reason", length = 500)
    private String reason;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private Instant createdAt;
}
