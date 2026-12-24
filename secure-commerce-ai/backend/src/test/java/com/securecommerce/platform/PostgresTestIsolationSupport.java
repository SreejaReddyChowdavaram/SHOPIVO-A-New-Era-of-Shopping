package com.securecommerce.platform;

import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import org.springframework.core.env.Environment;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.ResultSet;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Locale;

/**
 * Centralized fail-closed verification for PostgreSQL integration tests.
 * Ensures tests run ONLY against an isolated localhost PostgreSQL database
 * named exactly 'e2e_test' with E2eDatabaseIsolationGuard active, without
 * silently falling back to another database or logging credentials.
 */
public final class PostgresTestIsolationSupport {

    private PostgresTestIsolationSupport() {}

    public static String assertExactE2eTestDatabase(
            DataSource dataSource,
            Environment env,
            E2eDatabaseIsolationGuard e2eGuard
    ) {
        if (e2eGuard == null) {
            throw new IllegalStateException("POSTGRES ISOLATION ABORT: E2eDatabaseIsolationGuard bean must be active.");
        }
        if (env == null) {
            throw new IllegalStateException("POSTGRES ISOLATION ABORT: Spring Environment is required.");
        }
        boolean hasE2e = Arrays.stream(env.getActiveProfiles()).anyMatch(p -> p.equalsIgnoreCase("e2e"));
        boolean hasPgTest = Arrays.stream(env.getActiveProfiles()).anyMatch(p -> p.equalsIgnoreCase("postgres-e2e-test"));
        if (!hasE2e || !hasPgTest) {
            throw new IllegalStateException("POSTGRES ISOLATION ABORT: Profiles 'e2e' and 'postgres-e2e-test' must both be active.");
        }

        try (Connection conn = dataSource.getConnection();
             Statement stmt = conn.createStatement()) {
            String jdbcUrl = conn.getMetaData().getURL();
            String lower = jdbcUrl != null ? jdbcUrl.toLowerCase(Locale.ROOT) : "";
            String sanitizedUrl = jdbcUrl != null ? jdbcUrl.replaceAll("\\?.*$", "") : "null";

            if (lower.contains("securecommerce") || lower.contains("prod") || lower.contains("onrender.com")) {
                throw new IllegalStateException("POSTGRES ISOLATION ABORT: Protected database URL rejected: " + sanitizedUrl);
            }
            if (!(lower.startsWith("jdbc:postgresql://127.0.0.1:") || lower.startsWith("jdbc:postgresql://localhost:"))) {
                throw new IllegalStateException("POSTGRES ISOLATION ABORT: Must target localhost PostgreSQL: " + sanitizedUrl);
            }
            if (lower.contains(":5432/")) {
                throw new IllegalStateException("POSTGRES ISOLATION ABORT: Port 5432 is prohibited.");
            }
            if (!sanitizedUrl.toLowerCase(Locale.ROOT).endsWith("/e2e_test")) {
                throw new IllegalStateException("POSTGRES ISOLATION ABORT: Database name in JDBC URL must be exactly 'e2e_test': " + sanitizedUrl);
            }

            try (ResultSet rs = stmt.executeQuery("SELECT current_database(), inet_server_port()")) {
                if (!rs.next()) {
                    throw new IllegalStateException("POSTGRES ISOLATION ABORT: Failed to query current_database().");
                }
                String dbName = rs.getString(1);
                int port = rs.getInt(2);
                if (!"e2e_test".equals(dbName) || port == 5432) {
                    throw new IllegalStateException(
                            "POSTGRES ISOLATION ABORT: Server check failed (db=" + dbName + ", port=" + port + ")");
                }
            }
            return sanitizedUrl;
        } catch (IllegalStateException e) {
            throw e;
        } catch (Exception e) {
            throw new IllegalStateException("POSTGRES ISOLATION ABORT: Unable to verify PostgreSQL isolation: " + e.getMessage(), e);
        }
    }
}
