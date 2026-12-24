package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_canary_monitoring_snapshots", indexes = {
        @Index(name = "idx_canary_mon_snap_at", columnList = "snapshot_at DESC")
})
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudCanaryMonitoringSnapshot {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "monitoring_status", nullable = false, length = 30)
    private String monitoringStatus;

    @Column(name = "canary_orders", nullable = false)
    private long canaryOrders;

    @Column(name = "non_canary_orders", nullable = false)
    private long nonCanaryOrders;

    @Column(name = "inference_success_rate", nullable = false)
    private double inferenceSuccessRate;

    @Column(name = "inference_failure_rate", nullable = false)
    private double inferenceFailureRate;

    @Column(name = "avg_latency_ms", nullable = false)
    private double avgLatencyMs;

    @Column(name = "p95_latency_ms", nullable = false)
    private double p95LatencyMs;

    @Column(name = "disagreement_rate", nullable = false)
    private double disagreementRate;

    @Column(name = "rollback_recommended", nullable = false)
    private boolean rollbackRecommended;

    @Column(name = "rollback_reasons_json", nullable = false, columnDefinition = "TEXT")
    @Builder.Default
    private String rollbackReasonsJson = "[]";

    @Column(name = "model_id", nullable = false, length = 64)
    @Builder.Default
    private String modelId = "NONE";

    @Column(name = "model_version", nullable = false, length = 30)
    @Builder.Default
    private String modelVersion = "0.0.0";

    @CreationTimestamp
    @Column(name = "snapshot_at", nullable = false, updatable = false)
    private Instant snapshotAt;
}
