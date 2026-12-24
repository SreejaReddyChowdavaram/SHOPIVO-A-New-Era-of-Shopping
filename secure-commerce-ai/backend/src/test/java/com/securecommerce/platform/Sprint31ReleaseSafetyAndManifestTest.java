package com.securecommerce.platform;

import com.securecommerce.platform.config.ProductionReleaseSafetyGuard;
import org.junit.jupiter.api.Test;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sprint 31 — Fail-Fast Production Release Configuration Guard Unit Tests.
 */
class Sprint31ReleaseSafetyAndManifestTest {

    @Test
    void safeProductionConfigurationPassesGuard() {
        MockEnvironment env = new MockEnvironment()
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true")
                .withProperty("app.razorpay.mode", "TEST")
                .withProperty("app.razorpay.live-enabled", "false")
                .withProperty("fraud.ml.inference.enabled", "false")
                .withProperty("fraud.ml.inference.shadow-enabled", "false");

        assertThatCode(() -> new ProductionReleaseSafetyGuard(env).validateProductionSafety())
                .doesNotThrowAnyException();
    }

    @Test
    void unsafeDdlAutoOrMlOrHalfLivePaymentFailsClosed() {
        MockEnvironment badDdl = new MockEnvironment()
                .withProperty("spring.jpa.hibernate.ddl-auto", "update")
                .withProperty("spring.flyway.enabled", "true");
        assertThatThrownBy(() -> new ProductionReleaseSafetyGuard(badDdl).validateProductionSafety())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("validate");

        MockEnvironment mlOn = new MockEnvironment()
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true")
                .withProperty("fraud.ml.inference.enabled", "true");
        assertThatThrownBy(() -> new ProductionReleaseSafetyGuard(mlOn).validateProductionSafety())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("ML inference");

        MockEnvironment halfLive = new MockEnvironment()
                .withProperty("spring.jpa.hibernate.ddl-auto", "validate")
                .withProperty("spring.flyway.enabled", "true")
                .withProperty("app.razorpay.live-enabled", "true")
                .withProperty("app.razorpay.mode", "TEST");
        assertThatThrownBy(() -> new ProductionReleaseSafetyGuard(halfLive).validateProductionSafety())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("mode=LIVE");
    }
}
