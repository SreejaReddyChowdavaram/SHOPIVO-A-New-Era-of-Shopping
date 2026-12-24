package com.securecommerce.platform;

import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

/** The same guarantees on the real schema, row locks and isolation level (e2e_test only). */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"e2e", "postgres-e2e-test"})
@Tag("postgres")
class PasswordResetSecurityPostgresTest extends AbstractPasswordResetSecurityTest {

    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private E2eDatabaseIsolationGuard guard;

    @BeforeEach
    void proveIsolation() {
        PostgresTestIsolationSupport.assertExactE2eTestDatabase(dataSource, environment, guard);
    }
}
