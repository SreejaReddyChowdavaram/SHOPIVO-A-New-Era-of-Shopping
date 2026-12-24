package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_canary_configurations")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudCanaryConfiguration {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "config_key", nullable = false, unique = true, length = 50)
    @Builder.Default
    private String configKey = "DEFAULT";

    @Column(name = "canary_enabled", nullable = false)
    @Builder.Default
    private boolean canaryEnabled = false;

    @Column(name = "canary_status", nullable = false, length = 30)
    @Builder.Default
    private String canaryStatus = "DISABLED";

    @Column(name = "canary_percentage", nullable = false)
    @Builder.Default
    private int canaryPercentage = 0;

    @Column(name = "model_id", nullable = false, length = 64)
    @Builder.Default
    private String modelId = "NONE";

    @Column(name = "model_version", nullable = false, length = 30)
    @Builder.Default
    private String modelVersion = "0.0.0";

    @Column(name = "rule_weight", nullable = false)
    @Builder.Default
    private double ruleWeight = 1.0;

    @Column(name = "ml_weight", nullable = false)
    @Builder.Default
    private double mlWeight = 0.0;

    @Column(name = "min_eligible_sample_size", nullable = false)
    @Builder.Default
    private int minEligibleSampleSize = 30;

    @Column(name = "max_failure_rate", nullable = false)
    @Builder.Default
    private double maxFailureRate = 0.10;

    @Column(name = "max_p95_latency_ms", nullable = false)
    @Builder.Default
    private double maxP95LatencyMs = 500.0;

    @Column(name = "max_disagreement_rate", nullable = false)
    @Builder.Default
    private double maxDisagreementRate = 0.40;

    @Column(name = "approved_request_id", length = 64)
    private String approvedRequestId;

    @Column(name = "start_time")
    private Instant startTime;

    @Column(name = "end_time")
    private Instant endTime;

    @Column(name = "updated_by", nullable = false, length = 100)
    @Builder.Default
    private String updatedBy = "SYSTEM";

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
