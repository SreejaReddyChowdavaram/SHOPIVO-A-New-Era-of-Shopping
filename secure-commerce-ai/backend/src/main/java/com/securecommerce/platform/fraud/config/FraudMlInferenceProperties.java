package com.securecommerce.platform.fraud.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.stereotype.Component;

@Getter
@Setter
@Component
@ConfigurationProperties(prefix = "fraud.ml.inference")
public class FraudMlInferenceProperties {

    /**
     * Master switch for the isolated ML inference client.
     * Remains false by default; rule-based engine is authoritative.
     */
    private boolean enabled = false;

    /**
     * Master switch for passive shadow-mode ML integration.
     * Remains false by default.
     */
    private boolean shadowEnabled = false;

    private String baseUrl = "http://localhost:8090";

    private String apiToken = "";

    private long connectTimeoutMs = 1000L;

    private long readTimeoutMs = 2000L;

    private String expectedFeatureSchemaVersion = "1.0.0";

    /**
     * Circuit-breaker consecutive failure threshold before temporarily opening.
     */
    private int failureThreshold = 5;

    /**
     * Circuit-breaker open cooldown in seconds.
     */
    private long cooldownSeconds = 60L;
}
