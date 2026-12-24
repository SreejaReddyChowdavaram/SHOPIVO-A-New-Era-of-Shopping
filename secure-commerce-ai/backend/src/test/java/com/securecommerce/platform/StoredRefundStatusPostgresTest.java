package com.securecommerce.platform;

import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import com.securecommerce.platform.returns.repository.RefundRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** One unreadable status makes every page that lists refunds fail (e2e_test only). */
@SpringBootTest
@ActiveProfiles({"e2e", "postgres-e2e-test"})
@Tag("postgres")
class StoredRefundStatusPostgresTest {

    @Autowired private RefundRepository refunds;
    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private E2eDatabaseIsolationGuard guard;

    @BeforeEach
    void proveIsolation() {
        PostgresTestIsolationSupport.assertExactE2eTestDatabase(dataSource, environment, guard);
    }

    @Test
    void refundsCreatedByTheMigrationsCanBeRead() {
        assertThat(refunds.count()).isPositive();
        assertThatCode(refunds::findAll).doesNotThrowAnyException();
    }
}
