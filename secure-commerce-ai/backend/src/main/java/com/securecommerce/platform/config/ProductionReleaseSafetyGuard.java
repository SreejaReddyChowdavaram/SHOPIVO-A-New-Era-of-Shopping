package com.securecommerce.platform.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

/**
 * Sprint 31 — Fail-Fast Release Configuration Guard for 'prod' profile.
 * Prevents booting with unsafe JPA DDL modes, disabled Flyway, or half-configured live payment/ML flags.
 */
@Component
@Profile("prod")
@RequiredArgsConstructor
@Slf4j
public class ProductionReleaseSafetyGuard {

    private final Environment environment;

    @PostConstruct
    public void validateProductionSafety() {
        String ddlAuto = environment.getProperty("spring.jpa.hibernate.ddl-auto", "");
        if (!"validate".equalsIgnoreCase(ddlAuto)) {
            throw new IllegalStateException("PROD GUARD ABORT: spring.jpa.hibernate.ddl-auto must be 'validate', got: " + ddlAuto);
        }

        boolean flywayEnabled = Boolean.parseBoolean(environment.getProperty("spring.flyway.enabled", "true"));
        if (!flywayEnabled) {
            throw new IllegalStateException("PROD GUARD ABORT: Flyway migrations must remain enabled in prod.");
        }

        boolean liveEnabled = Boolean.parseBoolean(environment.getProperty("app.razorpay.live-enabled", "false"));
        String mode = environment.getProperty("app.razorpay.mode", "TEST");
        if (liveEnabled && !"LIVE".equalsIgnoreCase(mode)) {
            throw new IllegalStateException("PROD GUARD ABORT: app.razorpay.live-enabled=true requires mode=LIVE.");
        }

        boolean mlEnabled = Boolean.parseBoolean(environment.getProperty("fraud.ml.inference.enabled", "false"));
        boolean shadowEnabled = Boolean.parseBoolean(environment.getProperty("fraud.ml.inference.shadow-enabled", "false"));
        if (mlEnabled || shadowEnabled) {
            throw new IllegalStateException("PROD GUARD ABORT: ML inference and shadow scoring must remain disabled.");
        }

        log.info("SPRINT 31 PROD SAFETY GUARD VERIFIED: ddl-auto=validate, flyway=enabled, paymentMode={}, mlDisabled=true", mode);
    }
}
