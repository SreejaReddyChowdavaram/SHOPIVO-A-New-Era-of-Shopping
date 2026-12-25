package com.securecommerce.platform;

import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import com.securecommerce.platform.returns.repository.RefundRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;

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

    @Test
    void reportTotalsIncludeEveryFinishedRefund() {
        Instant start = Instant.EPOCH, end = Instant.now().plus(1, ChronoUnit.DAYS);
        JdbcTemplate sql = new JdbcTemplate(dataSource);
        String finished = "FROM refunds r JOIN return_requests q ON q.id = r.return_id "
                + "JOIN order_items i ON i.id = q.order_item_id WHERE r.refund_status IN ('REFUNDED', 'SUCCESS')";
        Map<String, Object> sample = sql.queryForMap("SELECT r.customer_id, i.seller_id " + finished + " LIMIT 1");
        Long customer = ((Number) sample.get("customer_id")).longValue();
        Long seller = ((Number) sample.get("seller_id")).longValue();

        BigDecimal all = sql.queryForObject("SELECT SUM(refund_amount) FROM refunds "
                + "WHERE refund_status IN ('REFUNDED', 'SUCCESS')", BigDecimal.class);
        BigDecimal ofCustomer = sql.queryForObject("SELECT SUM(refund_amount) FROM refunds "
                + "WHERE refund_status IN ('REFUNDED', 'SUCCESS') AND customer_id = ?", BigDecimal.class, customer);
        BigDecimal ofSeller = sql.queryForObject("SELECT SUM(r.refund_amount) " + finished
                + " AND i.seller_id = ?", BigDecimal.class, seller);

        assertThat(refunds.sumRefundedAmountBetween(start, end)).isEqualByComparingTo(all);
        assertThat(refunds.sumRefundedAmountByCustomerIdBetween(customer, start, end)).isEqualByComparingTo(ofCustomer);
        assertThat(refunds.sumRefundedAmountBySellerItemBetween(seller, start, end)).isEqualByComparingTo(ofSeller);
        assertThat(refunds.sumRefundedAmountBySellerItem(seller, start)).isEqualByComparingTo(ofSeller);
    }
}
