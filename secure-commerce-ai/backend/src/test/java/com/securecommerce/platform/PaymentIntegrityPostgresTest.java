package com.securecommerce.platform;

import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import com.securecommerce.platform.payment.gateway.MockPaymentGatewayService;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

/** The same guarantees on the real schema, constraints and row locks (e2e_test only, mock gateway only). */
@SpringBootTest
@ActiveProfiles({"e2e", "postgres-e2e-test"})
@Tag("postgres")
class PaymentIntegrityPostgresTest extends AbstractPaymentIntegrityTest {

    @TestConfiguration
    static class MockGateway {
        @Bean
        @Primary
        MockPaymentGatewayService mockGateway() {
            return new MockPaymentGatewayService();
        }
    }

    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private E2eDatabaseIsolationGuard guard;

    @BeforeEach
    void proveIsolation() {
        PostgresTestIsolationSupport.assertExactE2eTestDatabase(dataSource, environment, guard);
    }
}
