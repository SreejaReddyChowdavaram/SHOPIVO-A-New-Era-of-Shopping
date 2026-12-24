package com.securecommerce.platform;

import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.sql.Connection;
import java.util.Arrays;
import java.util.Locale;

/**
 * Sprint 26 — Mandatory Database Isolation Guard.
 *
 * Fails closed if the active datasource or Spring profile could target a live,
 * developer ('securecommerce'), or production database.
 */
public final class DatabaseIsolationGuard {

    private DatabaseIsolationGuard() {}

    public static String assertIsolatedTestDatabase(DataSource dataSource, Environment env) {
        if (env == null || Arrays.stream(env.getActiveProfiles()).noneMatch(p -> p.equalsIgnoreCase("test"))) {
            throw new IllegalStateException("ISOLATION GUARD ABORT: 'test' Spring profile must be active.");
        }
        try (Connection conn = dataSource.getConnection()) {
            String jdbcUrl = conn.getMetaData().getURL();
            String lower = jdbcUrl != null ? jdbcUrl.toLowerCase(Locale.ROOT) : "";
            if (lower.contains("securecommerce") || lower.contains("onrender.com") || lower.contains("prod")) {
                throw new IllegalStateException("ISOLATION GUARD ABORT: Refusing to run mutating integration tests on protected JDBC URL: " + jdbcUrl);
            }
            boolean isH2Mem = lower.startsWith("jdbc:h2:mem:");
            boolean isExplicitTestPg = lower.startsWith("jdbc:postgresql:") && (lower.contains("_test") || lower.contains("testdb"));
            if (!isH2Mem && !isExplicitTestPg) {
                throw new IllegalStateException("ISOLATION GUARD ABORT: Unrecognized non-isolated database URL: " + jdbcUrl);
            }
            return jdbcUrl;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("ISOLATION GUARD ABORT: Unable to verify database isolation: " + e.getMessage(), e);
        }
    }
}
