package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudEvaluationOutbox;
import com.securecommerce.platform.fraud.entity.FraudOutboxStatus;
import com.securecommerce.platform.fraud.repository.FraudEvaluationOutboxRepository;
import com.securecommerce.platform.fraud.service.FraudEvaluationOutboxService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Sprint 32 — Repeatable 20x Concurrent Fraud Outbox Dispatch & Isolation Validation.
 * Isolates its own H2 database and disables the background @Scheduled poller so
 * concurrent worker dispatch assertions are 100% deterministic.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.datasource.url=jdbc:h2:mem:s32_concurrency_db;DB_CLOSE_DELAY=-1;MODE=PostgreSQL",
        "shopivo.fraud.outbox.enabled=false"
})
class Sprint32ConcurrencyValidationTest {

    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private FraudEvaluationOutboxService outboxService;
    @Autowired private FraudEvaluationOutboxRepository outboxRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private User customer;

    @BeforeEach
    void setup() {
        DatabaseIsolationGuard.assertIsolatedTestDatabase(dataSource, environment);
        customer = userRepository.save(User.builder()
                .email("s32_conc_" + UUID.randomUUID().toString().substring(0, 8) + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Sprint32!Pass123"))
                .firstName("S32")
                .lastName("Tester")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());
    }

    @RepeatedTest(20)
    void concurrentWorkersDispatchDistinctOutboxRecordsDeterministically() throws Exception {
        List<Order> orders = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Order o = orderRepository.save(Order.builder()
                    .customer(customer)
                    .orderReference("SHV-S32-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                    .shippingFullName("S32 Tester")
                    .shippingPhone("9876543210")
                    .shippingLine1("100 Test Ave")
                    .shippingCity("Hyderabad")
                    .shippingState("Telangana")
                    .shippingPostalCode("500001")
                    .shippingCountry("India")
                    .status(OrderStatus.PENDING)
                    .subtotalAmount(new BigDecimal("11000.00"))
                    .discountAmount(BigDecimal.ZERO)
                    .totalAmount(new BigDecimal("11000.00"))
                    .build());
            orders.add(o);
            outboxService.scheduleEvaluation(o.getId(), customer.getId());
        }

        int threads = 3;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final String workerId = "s32-worker-" + i;
            tasks.add(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                return outboxService.claimAndDispatchBatch(10, workerId, 300L);
            });
        }

        List<Future<Integer>> futures = new ArrayList<>();
        for (Callable<Integer> t : tasks) {
            futures.add(pool.submit(t));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        pool.shutdown();
        assertThat(pool.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        int dispatched = 0;
        for (Future<Integer> f : futures) {
            dispatched += f.get();
        }
        assertThat(dispatched).isEqualTo(4);

        // Wait up to 3s for async evaluation completion
        long deadline = System.currentTimeMillis() + 3000;
        for (Order o : orders) {
            FraudEvaluationOutbox ob = outboxRepository.findByOrderId(o.getId()).orElseThrow();
            while (ob.getStatus() != FraudOutboxStatus.COMPLETED && System.currentTimeMillis() < deadline) {
                Thread.sleep(50);
                ob = outboxRepository.findByOrderId(o.getId()).orElseThrow();
            }
            assertThat(ob.getStatus()).isEqualTo(FraudOutboxStatus.COMPLETED);
        }
    }
}
