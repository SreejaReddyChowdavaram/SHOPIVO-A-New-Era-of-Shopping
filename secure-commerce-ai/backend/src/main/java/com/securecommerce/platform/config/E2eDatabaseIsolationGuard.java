package com.securecommerce.platform.config;

import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Locale;

/**
 * Sprint 27 — Fail-Closed Runtime Database & Safety Guard for the 'e2e' profile.
 *
 * Refuses to boot the backend if the datasource could touch the developer
 * 'securecommerce' database, default PostgreSQL port 5432, production hosts,
 * live Razorpay mode, or active ML inference.
 */
@Component
@Profile("e2e")
@RequiredArgsConstructor
@Slf4j
public class E2eDatabaseIsolationGuard {

    private final DataSource dataSource;
    private final Environment environment;

    @PostConstruct
    public void verifyStrictE2eIsolation() {
        boolean hasE2eProfile = Arrays.stream(environment.getActiveProfiles())
                .anyMatch(p -> p.equalsIgnoreCase("e2e"));
        if (!hasE2eProfile) {
            throw new IllegalStateException("SPRINT 27 GUARD ABORT: 'e2e' profile must be active.");
        }

        if (Boolean.parseBoolean(environment.getProperty("app.razorpay.live-enabled", "false"))
                || "LIVE".equalsIgnoreCase(environment.getProperty("app.razorpay.mode", "TEST"))) {
            throw new IllegalStateException("SPRINT 27 GUARD ABORT: Live payment mode is strictly prohibited in E2E.");
        }

        if (Boolean.parseBoolean(environment.getProperty("fraud.ml.inference.enabled", "false"))
                || Boolean.parseBoolean(environment.getProperty("fraud.ml.inference.shadow-enabled", "false"))) {
            throw new IllegalStateException("SPRINT 27 GUARD ABORT: ML inference must remain DISABLED in E2E.");
        }

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            String jdbcUrl = conn.getMetaData().getURL();
            String lower = jdbcUrl != null ? jdbcUrl.toLowerCase(Locale.ROOT) : "";

            if (lower.contains("securecommerce") || lower.contains("prod") || lower.contains("onrender.com")) {
                throw new IllegalStateException("SPRINT 27 GUARD ABORT: Protected database URL rejected: " + jdbcUrl);
            }
            if (!(lower.startsWith("jdbc:postgresql://127.0.0.1:") || lower.startsWith("jdbc:postgresql://localhost:"))) {
                throw new IllegalStateException("SPRINT 27 GUARD ABORT: E2E database must be localhost PostgreSQL: " + jdbcUrl);
            }
            if (lower.contains(":5432/")) {
                throw new IllegalStateException("SPRINT 27 GUARD ABORT: Default PostgreSQL port 5432 is blocked for E2E isolation.");
            }
            if (!lower.contains("e2e_test")) {
                throw new IllegalStateException("SPRINT 27 GUARD ABORT: Database name must contain 'e2e_test': " + jdbcUrl);
            }

            try (ResultSet rs = stmt.executeQuery("SELECT current_database(), inet_server_port()")) {
                if (rs.next()) {
                    String dbName = rs.getString(1);
                    int pgPort = rs.getInt(2);
                    if (dbName == null || !dbName.toLowerCase(Locale.ROOT).contains("e2e_test") || pgPort == 5432) {
                        throw new IllegalStateException(
                                "SPRINT 27 GUARD ABORT: PostgreSQL server check failed (db=" + dbName + ", port=" + pgPort + ")");
                    }
                    log.info("SPRINT 27 E2E ISOLATION VERIFIED: db={}, port={}, url={}", dbName, pgPort, jdbcUrl);
                }
            }
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("SPRINT 27 GUARD ABORT: Failed to verify isolated PostgreSQL: " + e.getMessage(), e);
        }
    }
}
