package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_research_perf_metrics", indexes = {
        @Index(name = "idx_res_perf_op", columnList = "operation_name, recorded_at DESC")
})
@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder
public class FraudResearchPerfMetric {
    @Id @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "metric_id", nullable = false, unique = true, length = 64)
    private String metricId;

    @Column(name = "operation_name", nullable = false, length = 80)
    private String operationName;

    @Column(name = "duration_ms", nullable = false)
    private double durationMs;

    @Column(name = "status", nullable = false, length = 20)
    @Builder.Default
    private String status = "SUCCESS";

    @CreationTimestamp
    @Column(name = "recorded_at", nullable = false, updatable = false)
    private Instant recordedAt;
}
