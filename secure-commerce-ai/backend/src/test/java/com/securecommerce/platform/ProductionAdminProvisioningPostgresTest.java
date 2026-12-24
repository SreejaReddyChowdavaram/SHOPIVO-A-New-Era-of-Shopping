package com.securecommerce.platform;

import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;

import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Starts the application with the real {@code prod} profile and the real migrations, on e2e_test only,
 * and shows that the V19 administrator cannot be used there.
 */
@Tag("postgres")
@ExtendWith(OutputCaptureExtension.class)
class ProductionAdminProvisioningPostgresTest {

    private static final String URL =
            System.getenv().getOrDefault("PG_TEST_DB_URL", "jdbc:postgresql://127.0.0.1:55432/e2e_test");
    private static final String DB_USER = System.getenv().getOrDefault("PG_TEST_DB_USERNAME", "shopivo_e2e");
    private static final String DB_PASSWORD = System.getenv().getOrDefault("PG_TEST_DB_PASSWORD", "shopivo_e2e_pass");

    private JdbcTemplate jdbc;
    private List<Map<String, Object>> usersBefore;
    private String bootstrapEmail;

    @BeforeEach
    void proveIsolationAndRememberUsers() {
        assertThat(URL).matches("jdbc:postgresql://(127\\.0\\.0\\.1|localhost):(?!5432/)\\d+/e2e_test");
        jdbc = new JdbcTemplate(new DriverManagerDataSource(URL, DB_USER, DB_PASSWORD));
        assertThat(jdbc.queryForObject("SELECT current_database() || ':' || inet_server_port()", String.class))
                .startsWith("e2e_test:").isNotEqualTo("e2e_test:5432");
        bootstrapEmail = "ops-" + UUID.randomUUID() + "@provision.test";
        try (var migrated = start("e2e", "")) { // applies the migrations if this database is new
            assertThat(login(migrated)).as("demo administrator works outside prod").isEqualTo(200);
        }
        usersBefore = jdbc.queryForList("SELECT id, enabled, password_hash FROM users");
        jdbc.update("UPDATE users SET enabled = FALSE WHERE role = 'ADMIN' AND email <> ?", ShippedDemoCredentials.ADMIN_EMAIL);
    }

    @AfterEach
    void restoreUsers() {
        if (usersBefore == null) return;
        jdbc.update("DELETE FROM users WHERE email = ?", bootstrapEmail);
        usersBefore.forEach(u -> jdbc.update("UPDATE users SET enabled = ?, password_hash = ? WHERE id = ?",
                u.get("enabled"), u.get("password_hash"), u.get("id")));
    }

    @Test
    void prodStartupDisablesShippedCredentialsAndBootstrapsOnlyTheConfiguredAdministrator(CapturedOutput output) {
        try (var prod = start("prod", "")) {
            assertThat(login(prod)).as("shipped administrator password in prod").isNotEqualTo(200);
            assertThat(enabledAdmins()).isEmpty();
        }
        try (var prod = start("prod", bootstrapEmail)) {
            assertThat(login(prod)).isNotEqualTo(200);
            assertThat(enabledAdmins()).containsExactly(bootstrapEmail);
            assertThat(prod.getBean(UserRepository.class).findByEmail(bootstrapEmail)).isPresent();
        }
        String created = jdbc.queryForObject("SELECT password_hash FROM users WHERE email = ?", String.class, bootstrapEmail);
        assertThat(output.getAll().contains(created) || output.getAll().contains(ShippedDemoCredentials.adminPassword()))
                .as("a credential appears in the startup log").isFalse();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM flyway_schema_history WHERE version = '19' AND success", Integer.class))
                .isEqualTo(1);
    }

    private List<String> enabledAdmins() {
        return jdbc.queryForList("SELECT email FROM users WHERE role = 'ADMIN' AND enabled", String.class);
    }

    private static ConfigurableApplicationContext start(String profile, String bootstrapEmail) {
        return new SpringApplicationBuilder(PlatformApplication.class)
                .web(WebApplicationType.SERVLET)
                .profiles(profile, "postgres-e2e-test")
                .run("--server.port=0", "--server.address=127.0.0.1",
                        "--app.jwt.secret=" + UUID.randomUUID() + UUID.randomUUID() + UUID.randomUUID(),
                        "--spring.mail.host=", "--app.razorpay.mode=TEST", "--app.razorpay.live-enabled=false",
                        "--app.razorpay.key-id=", "--app.razorpay.key-secret=",
                        "--app.admin.bootstrap-email=" + bootstrapEmail);
    }

    private static int login(ConfigurableApplicationContext app) {
        String base = "http://127.0.0.1:" + app.getEnvironment().getProperty("local.server.port")
                + app.getEnvironment().getProperty("server.servlet.context-path", "");
        return new TestRestTemplate().postForEntity(base + "/auth/login", Map.of(
                "email", ShippedDemoCredentials.ADMIN_EMAIL, "password", ShippedDemoCredentials.adminPassword()),
                String.class).getStatusCode().value();
    }
}
