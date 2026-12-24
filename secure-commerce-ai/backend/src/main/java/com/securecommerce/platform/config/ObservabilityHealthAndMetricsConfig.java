package com.securecommerce.platform.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.actuate.health.Health;
import org.springframework.boot.actuate.health.HealthIndicator;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Sprint 30 — Safe Operational Health Indicators.
 * Never exposes secrets, credentials, JDBC URLs, or internal hostnames.
 */
@Configuration
public class ObservabilityHealthAndMetricsConfig {

    @Bean
    public HealthIndicator paymentModeHealthIndicator(
            @Value("${app.razorpay.mode:TEST}") String mode,
            @Value("${app.razorpay.live-enabled:false}") boolean liveEnabled) {
        return () -> Health.up()
                .withDetail("mode", mode)
                .withDetail("liveEnabled", liveEnabled)
                .build();
    }

    @Bean
    public HealthIndicator fraudGovernanceHealthIndicator(
            @Value("${fraud.ml.inference.enabled:false}") boolean mlEnabled,
            @Value("${fraud.ml.inference.shadow-enabled:false}") boolean shadowEnabled) {
        return () -> Health.up()
                .withDetail("ruleEngine", "ACTIVE")
                .withDetail("mlScoringEnabled", mlEnabled)
                .withDetail("shadowScoringEnabled", shadowEnabled)
                .build();
    }
}
