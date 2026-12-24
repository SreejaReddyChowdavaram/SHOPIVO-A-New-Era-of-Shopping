package com.securecommerce.platform.fraud.entity;

import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.UpdateTimestamp;

import java.time.Instant;

@Entity
@Table(name = "fraud_ml_monitoring_configs")
@Getter
@Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FraudMlMonitoringConfig {

    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "config_key", nullable = false, unique = true, length = 50)
    @Builder.Default
    private String configKey = "DEFAULT";

    @Column(name = "config_version", nullable = false, length = 20)
    @Builder.Default
    private String configVersion = "1.0.0";

    @Column(name = "psi_warning_threshold", nullable = false)
    @Builder.Default
    private double psiWarningThreshold = 0.10;

    @Column(name = "psi_critical_threshold", nullable = false)
    @Builder.Default
    private double psiCriticalThreshold = 0.25;

    @Column(name = "ks_alpha", nullable = false)
    @Builder.Default
    private double ksAlpha = 0.05;

    @Column(name = "js_warning_threshold", nullable = false)
    @Builder.Default
    private double jsWarningThreshold = 0.10;

    @Column(name = "max_missing_pct", nullable = false)
    @Builder.Default
    private double maxMissingPct = 10.0;

    @Column(name = "max_staleness_hours", nullable = false)
    @Builder.Default
    private double maxStalenessHours = 48.0;

    @Column(name = "min_sample_size", nullable = false)
    @Builder.Default
    private int minSampleSize = 30;

    @Column(name = "alert_cooldown_minutes", nullable = false)
    @Builder.Default
    private int alertCooldownMinutes = 60;

    @Column(name = "updated_by", nullable = false, length = 100)
    @Builder.Default
    private String updatedBy = "SYSTEM";

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private Instant updatedAt;
}
