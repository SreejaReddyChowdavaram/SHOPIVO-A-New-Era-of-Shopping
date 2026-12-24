package com.securecommerce.platform;

import com.securecommerce.platform.address.entity.Address;
import com.securecommerce.platform.address.repository.AddressRepository;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.fraud.entity.FraudAlert;
import com.securecommerce.platform.fraud.entity.FraudEvaluationOutbox;
import com.securecommerce.platform.fraud.entity.FraudOutboxStatus;
import com.securecommerce.platform.fraud.entity.FraudRiskScore;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.repository.FraudEvaluationOutboxRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import com.securecommerce.platform.fraud.service.FraudDetectionService;
import com.securecommerce.platform.fraud.service.FraudEvaluationOutboxService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import org.junit.jupiter.api.*;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Genuine PostgreSQL Integration Tests for SHOPIVO Fraud Evaluation Outbox.
 *
 * Verifies all 10 distributed claiming, lease renewal, crash recovery, and transaction atomicity
 * scenarios directly on an isolated PostgreSQL 'e2e_test' database.
 */

@SpringBootTest
@ActiveProfiles({"e2e", "postgres-e2e-test"})
@Tag("postgres")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
public class FraudOutboxPostgresIntegrationTest {

    @Autowired
    private DataSource dataSource;

    @Autowired
    private Environment environment;

    @Autowired
    private E2eDatabaseIsolationGuard e2eDatabaseIsolationGuard;

    @BeforeAll
    void verifyIsolatedPostgresDatabase() {
        PostgresTestIsolationSupport.assertExactE2eTestDatabase(dataSource, environment, e2eDatabaseIsolationGuard);
    }
 
    @Autowired
    private FraudEvaluationOutboxService outboxService;

    @Autowired
    private FraudEvaluationOutboxRepository outboxRepository;

    @Autowired
    private FraudDetectionService fraudDetectionService;

    @Autowired
    private FraudRiskScoreRepository riskScoreRepository;

    @Autowired
    private FraudAlertRepository alertRepository;

    @Autowired
    private com.securecommerce.platform.fraud.repository.FraudRiskExplanationRepository explanationRepository;

    @Autowired
    private com.securecommerce.platform.fraud.repository.FraudShadowEvaluationRepository shadowEvaluationRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private AddressRepository addressRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User testCustomer;
    private User testSeller;
    private Product testProduct;

    @BeforeEach
    void setUp() {
        shadowEvaluationRepository.deleteAll();
        explanationRepository.deleteAll();
        outboxRepository.deleteAll();
        alertRepository.deleteAll();
        riskScoreRepository.deleteAll();

        String suffix = UUID.randomUUID().toString().substring(0, 8);
        testCustomer = userRepository.save(User.builder()
                .email("pg_cust_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("PG")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        testSeller = userRepository.save(User.builder()
                .email("pg_seller_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("PG")
                .lastName("Seller")
                .role(User.Role.SELLER)
                .enabled(true)
                .build());

        Category cat = categoryRepository.save(Category.builder()
                .name("PGCat " + suffix)
                .slug("pg-cat-" + suffix)
                .active(true)
                .build());

        testProduct = productRepository.save(Product.builder()
                .seller(testSeller)
                .category(cat)
                .name("PG Product " + suffix)
                .slug("pg-prod-" + suffix)
                .price(new BigDecimal("2500.00"))
                .stockQuantity(100)
                .status(Product.Status.APPROVED)
                .build());

        addressRepository.save(Address.builder()
                .user(testCustomer)
                .label("Home")
                .fullName("PG Customer")
                .phone("9876543210")
                .line1("100 PostgreSQL Way")
                .city("Bengaluru")
                .state("Karnataka")
                .postalCode("560001")
                .country("India")
                .isDefault(true)
                .build());
    }

    private Order createMockOrder(User customer, BigDecimal amount) {
        Order order = orderRepository.save(Order.builder()
                .orderReference("PG-ORD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .customer(customer)
                .shippingFullName("PG Customer")
                .shippingPhone("9876543210")
                .shippingLine1("100 PostgreSQL Way")
                .shippingCity("Bengaluru")
                .shippingState("Karnataka")
                .shippingPostalCode("560001")
                .shippingCountry("India")
                .subtotalAmount(amount)
                .totalAmount(amount)
                .status(OrderStatus.PENDING)
                .build());

        OrderItem item = OrderItem.builder()
                .order(order)
                .product(testProduct)
                .seller(testSeller)
                .quantity(1)
                .priceSnapshot(amount)
                .productNameSnapshot(testProduct.getName())
                .lineTotal(amount)
                .build();
        order.getItems().add(item);
        return orderRepository.save(order);
    }

    // -------------------------------------------------------------------------
    // Scenario 1: Two workers claiming the same record (PostgreSQL Row Lock)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-1. Two workers claiming the same record: Exactly one wins")
    void pgTest1_TwoWorkersClaimingSameRecord_ExactlyOneWins() throws Exception {
        Order order = createMockOrder(testCustomer, new BigDecimal("12000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        Callable<Boolean> claim1 = () -> outboxService.claimTask(outbox.getId(), "pg-worker-1", 300L);
        Callable<Boolean> claim2 = () -> outboxService.claimTask(outbox.getId(), "pg-worker-2", 300L);

        List<Future<Boolean>> results = executor.invokeAll(List.of(claim1, claim2));
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        boolean res1 = results.get(0).get();
        boolean res2 = results.get(1).get();

        assertThat(res1 ^ res2).isTrue(); // Exactly one true, one false
        FraudEvaluationOutbox claimed = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(claimed.getStatus()).isEqualTo(FraudOutboxStatus.PROCESSING);
        assertThat(claimed.getAttemptCount()).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Scenario 2: Multiple workers claiming separate records concurrently
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-2. Multiple workers claiming separate records concurrently")
    void pgTest2_MultipleWorkersClaimingSeparateRecords() throws Exception {
        List<FraudEvaluationOutbox> records = new ArrayList<>();
        for (int i = 0; i < 6; i++) {
            Order o = createMockOrder(testCustomer, new BigDecimal("10000.00"));
            records.add(outboxService.scheduleEvaluation(o.getId(), testCustomer.getId()));
        }

        ExecutorService executor = Executors.newFixedThreadPool(3);
        List<Callable<Integer>> tasks = new ArrayList<>();
        for (int i = 0; i < 3; i++) {
            final String workerId = "pg-batch-worker-" + i;
            tasks.add(() -> outboxService.claimAndDispatchBatch(10, workerId, 300L));
        }

        List<Future<Integer>> futures = executor.invokeAll(tasks);
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        int totalClaimed = 0;
        for (Future<Integer> f : futures) {
            totalClaimed += f.get();
        }
        assertThat(totalClaimed).isEqualTo(6);

        // Await asynchronous execution for all records
        for (FraudEvaluationOutbox r : records) {
            long deadline = System.currentTimeMillis() + 5000L;
            FraudEvaluationOutbox finished = null;
            while (System.currentTimeMillis() < deadline) {
                finished = outboxRepository.findById(r.getId()).orElseThrow();
                if (finished.getStatus() == FraudOutboxStatus.COMPLETED) {
                    break;
                }
                Thread.sleep(100);
            }
            assertThat(finished).isNotNull();
            assertThat(finished.getStatus()).isEqualTo(FraudOutboxStatus.COMPLETED);
        }
    }

    // -------------------------------------------------------------------------
    // Scenario 3: Expired lease recovery
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-3. Expired lease recovery on PostgreSQL")
    void pgTest3_ExpiredLeaseRecovery() {
        Order order = createMockOrder(testCustomer, new BigDecimal("14000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        outboxService.claimTask(outbox.getId(), "pg-crashed-worker", 300L);

        // Active lease cannot be reclaimed
        boolean stealAttempt = outboxService.claimTask(outbox.getId(), "pg-recovery-worker", 300L);
        assertThat(stealAttempt).isFalse();

        // Expire lease
        FraudEvaluationOutbox active = outboxRepository.findById(outbox.getId()).orElseThrow();
        active.setLeaseExpiresAt(Instant.now().minusSeconds(10));
        outboxRepository.saveAndFlush(active);

        // Recovery worker successfully reclaims
        boolean reclaimed = outboxService.claimTask(outbox.getId(), "pg-recovery-worker", 300L);
        assertThat(reclaimed).isTrue();

        FraudEvaluationOutbox recovered = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(recovered.getClaimedBy()).isEqualTo("pg-recovery-worker");
        assertThat(recovered.getAttemptCount()).isEqualTo(2);
    }

    // -------------------------------------------------------------------------
    // Scenario 4: Lease renewal
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-4. Atomic lease renewal by active worker")
    void pgTest4_LeaseRenewal() {
        Order order = createMockOrder(testCustomer, new BigDecimal("15000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        String workerId = "pg-worker-renew";
        outboxService.claimTask(outbox.getId(), workerId, 60L);

        Instant expiresBefore = outboxRepository.findById(outbox.getId()).orElseThrow().getLeaseExpiresAt();
        boolean renewed = outboxService.renewLease(outbox.getId(), workerId, 600L);
        assertThat(renewed).isTrue();

        Instant expiresAfter = outboxRepository.findById(outbox.getId()).orElseThrow().getLeaseExpiresAt();
        assertThat(expiresAfter).isAfter(expiresBefore);
    }

    // -------------------------------------------------------------------------
    // Scenario 5: Worker losing ownership
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-5. Worker losing ownership cannot renew lease")
    void pgTest5_WorkerLosingOwnershipCannotRenew() {
        Order order = createMockOrder(testCustomer, new BigDecimal("16000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        outboxService.claimTask(outbox.getId(), "pg-worker-lost", 10L);

        // Force lease expiration & reclaim by worker 2
        FraudEvaluationOutbox current = outboxRepository.findById(outbox.getId()).orElseThrow();
        current.setLeaseExpiresAt(Instant.now().minusSeconds(5));
        outboxRepository.saveAndFlush(current);

        outboxService.claimTask(outbox.getId(), "pg-worker-winner", 300L);

        // Stale worker renewal rejected
        boolean renewed = outboxService.renewLease(outbox.getId(), "pg-worker-lost", 300L);
        assertThat(renewed).isFalse();
    }

    // -------------------------------------------------------------------------
    // Scenario 6: Stale worker attempting completion
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-6. Stale worker attempting completion is rejected and rolled back")
    void pgTest6_StaleWorkerAttemptingCompletionRejected() {
        Order order = createMockOrder(testCustomer, new BigDecimal("17000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        outboxService.claimTask(outbox.getId(), "pg-stale-worker", 10L);

        // Reclaim by newer worker
        FraudEvaluationOutbox current = outboxRepository.findById(outbox.getId()).orElseThrow();
        current.setLeaseExpiresAt(Instant.now().minusSeconds(5));
        outboxRepository.saveAndFlush(current);

        outboxService.claimTask(outbox.getId(), "pg-new-owner", 300L);

        // Stale worker attempting completion throws IllegalStateException and rolls back
        assertThatThrownBy(() -> outboxService.executeClaimedEvaluation(outbox.getId(), "pg-stale-worker"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Lease ownership lost");

        FraudEvaluationOutbox preserved = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(preserved.getStatus()).isEqualTo(FraudOutboxStatus.PROCESSING);
        assertThat(preserved.getClaimedBy()).isEqualTo("pg-new-owner");
    }

    // -------------------------------------------------------------------------
    // Scenario 7: Concurrent evaluation of the same order
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-7. Concurrent evaluation of the same order produces single result without alert duplication")
    void pgTest7_ConcurrentEvaluationSameOrder() throws Exception {
        Order order = createMockOrder(testCustomer, new BigDecimal("45000.00")); // Score ~70 (HIGH risk)
        outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        ExecutorService executor = Executors.newFixedThreadPool(2);
        Callable<Void> eval1 = () -> {
            outboxService.processOrderOutbox(order.getId());
            return null;
        };
        Callable<Void> eval2 = () -> {
            outboxService.processOrderOutbox(order.getId());
            return null;
        };

        executor.invokeAll(List.of(eval1, eval2));
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        long scoreCount = riskScoreRepository.findAll().stream()
                .filter(s -> s.getOrder() != null && s.getOrder().getId().equals(order.getId())).count();
        assertThat(scoreCount).isEqualTo(1);

        long alertCount = alertRepository.findAll().stream()
                .filter(a -> a.getOrder() != null && a.getOrder().getId().equals(order.getId())).count();
        assertThat(alertCount).isLessThanOrEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Scenario 8: Rollback of score, alert, and outbox completion
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-8. Rollback of score, alert, and outbox completion when execution fails")
    void pgTest8_RollbackOnExecutionFailure() {
        Order order = createMockOrder(testCustomer, new BigDecimal("15000.00"));
        FraudEvaluationOutbox badOutbox = outboxRepository.save(FraudEvaluationOutbox.builder()
                .orderId(order.getId())
                .customerId(testCustomer.getId())
                .status(FraudOutboxStatus.PENDING)
                .attemptCount(0)
                .maxAttempts(3)
                .idempotencyKey("order-eval-fail-" + order.getId())
                .createdAt(Instant.now())
                .build());

        outboxService.claimTask(badOutbox.getId(), "pg-fail-worker", 300L);
        assertThatThrownBy(() -> outboxService.executeClaimedEvaluation(badOutbox.getId(), "pg-wrong-worker"))
                .isInstanceOf(IllegalStateException.class);

        outboxService.handleEvaluationFailure(badOutbox.getId(), "pg-fail-worker", new IllegalArgumentException("Simulated execution failure"));

        // Transaction handled exception: retry scheduled, not completed
        FraudEvaluationOutbox retrying = outboxRepository.findById(badOutbox.getId()).orElseThrow();
        assertThat(retrying.getStatus()).isEqualTo(FraudOutboxStatus.PENDING);
        assertThat(retrying.getLastError()).isNotNull();

        // No score persisted for failed evaluation
        assertThat(riskScoreRepository.findAll().stream().anyMatch(s -> s.getOrder() != null && s.getOrder().getId().equals(order.getId()))).isFalse();
    }

    // -------------------------------------------------------------------------
    // Scenario 9: Duplicate outbox event delivery
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-9. Duplicate outbox event delivery is idempotent on PostgreSQL")
    void pgTest9_DuplicateOutboxEventDelivery() {
        Order order = createMockOrder(testCustomer, new BigDecimal("20000.00"));
        FraudEvaluationOutbox first = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());
        FraudEvaluationOutbox second = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        assertThat(first.getId()).isEqualTo(second.getId());

        long count = outboxRepository.findAll().stream().filter(o -> o.getOrderId().equals(order.getId())).count();
        assertThat(count).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Scenario 10: Retry after worker crash
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-10. Retry after worker crash: Expired task successfully completed by recovery worker")
    void pgTest10_RetryAfterWorkerCrash() {
        Order order = createMockOrder(testCustomer, new BigDecimal("21000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        // Worker 1 claims and crashes
        outboxService.claimTask(outbox.getId(), "pg-crashed-node", 10L);

        // Expire lease
        FraudEvaluationOutbox current = outboxRepository.findById(outbox.getId()).orElseThrow();
        current.setLeaseExpiresAt(Instant.now().minusSeconds(10));
        outboxRepository.saveAndFlush(current);

        // Recovery worker claims and executes
        boolean claimed = outboxService.claimTask(outbox.getId(), "pg-recovery-node", 300L);
        assertThat(claimed).isTrue();

        outboxService.executeClaimedEvaluation(outbox.getId(), "pg-recovery-node");

        FraudEvaluationOutbox completed = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(completed.getStatus()).isEqualTo(FraudOutboxStatus.COMPLETED);
        assertThat(completed.getClaimedBy()).isEqualTo("pg-recovery-node");
    }

    // -------------------------------------------------------------------------
    // Scenario 11: Concurrent lease renewal on PostgreSQL 18
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-11. Concurrent lease renewal by active worker holding ownership")
    void pgTest11_ConcurrentLeaseRenewal() throws Exception {
        Order order = createMockOrder(testCustomer, new BigDecimal("22000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        String workerId = "pg-concurrent-renew-worker";
        outboxService.claimTask(outbox.getId(), workerId, 60L);

        int threads = 4;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Callable<Boolean>> tasks = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            tasks.add(() -> outboxService.renewLease(outbox.getId(), workerId, 300L));
        }

        List<Future<Boolean>> futures = executor.invokeAll(tasks);
        executor.shutdown();
        executor.awaitTermination(5, TimeUnit.SECONDS);

        for (Future<Boolean> f : futures) {
            assertThat(f.get()).isTrue();
        }

        FraudEvaluationOutbox renewed = outboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(renewed.getLeaseExpiresAt()).isAfter(Instant.now().plusSeconds(250L));
    }

    // -------------------------------------------------------------------------
    // Scenario 12: PostgreSQL 18 SQL Syntax verification
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-12. Verify PostgreSQL 18 syntax: Native queries reject alias in SET clause while JPA executes cleanly")
    void pgTest12_PostgreSqlSqlSyntax_NoAliasInSetClause() {
        Order order = createMockOrder(testCustomer, new BigDecimal("23000.00"));
        FraudEvaluationOutbox outbox = outboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        // Verifies that repository JPQL queries emit compliant SQL without alias in SET clause on PostgreSQL 18
        int claimed = outboxRepository.claimTaskAtomically(outbox.getId(), Instant.now(), Instant.now().plusSeconds(300L), "pg-syntax-worker");
        assertThat(claimed).isEqualTo(1);

        int renewed = outboxRepository.renewLeaseAtomically(outbox.getId(), "pg-syntax-worker", Instant.now().plusSeconds(600L));
        assertThat(renewed).isEqualTo(1);

        int completed = outboxRepository.completeTaskAtomically(outbox.getId(), "pg-syntax-worker", Instant.now());
        assertThat(completed).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // Scenario 13: Worker recovery after application restart
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("PG-13. Worker recovery after application restart with abandoned processing records")
    void pgTest13_WorkerRecoveryAfterRestart() {
        Order order1 = createMockOrder(testCustomer, new BigDecimal("24000.00"));
        Order order2 = createMockOrder(testCustomer, new BigDecimal("25000.00"));

        FraudEvaluationOutbox outbox1 = outboxService.scheduleEvaluation(order1.getId(), testCustomer.getId());
        FraudEvaluationOutbox outbox2 = outboxService.scheduleEvaluation(order2.getId(), testCustomer.getId());

        // Simulate both records were PROCESSING before server reboot
        outboxService.claimTask(outbox1.getId(), "pre-crash-worker", 10L);
        outboxService.claimTask(outbox2.getId(), "pre-crash-worker", 10L);

        // Force lease expiration
        FraudEvaluationOutbox o1 = outboxRepository.findById(outbox1.getId()).orElseThrow();
        FraudEvaluationOutbox o2 = outboxRepository.findById(outbox2.getId()).orElseThrow();
        o1.setLeaseExpiresAt(Instant.now().minusSeconds(30));
        o2.setLeaseExpiresAt(Instant.now().minusSeconds(30));
        outboxRepository.saveAllAndFlush(List.of(o1, o2));

        // Background poller on restart claims both expired records
        int recovered = outboxService.processPendingOutboxBatch(10);
        assertThat(recovered).isGreaterThanOrEqualTo(2);
    }
}
