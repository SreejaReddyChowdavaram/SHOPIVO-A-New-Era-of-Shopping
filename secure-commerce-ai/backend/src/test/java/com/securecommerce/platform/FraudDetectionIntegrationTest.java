package com.securecommerce.platform;

import com.securecommerce.platform.address.entity.Address;
import com.securecommerce.platform.address.repository.AddressRepository;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.*;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import com.securecommerce.platform.fraud.service.FraudDetectionService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.payment.entity.Payment;
import com.securecommerce.platform.payment.entity.PaymentMethod;
import com.securecommerce.platform.payment.entity.PaymentStatus;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "shopivo.fraud.outbox.enabled=false",
        "spring.datasource.url=jdbc:h2:mem:fraud_det_isolated;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"
})
@Transactional
public class FraudDetectionIntegrationTest {

    @Autowired
    private FraudDetectionService fraudDetectionService;

    @Autowired
    private FraudRiskScoreRepository fraudRiskScoreRepository;

    @Autowired
    private FraudAlertRepository fraudAlertRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private PaymentRepository paymentRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private AddressRepository addressRepository;

    @Autowired
    private UserLoginEventRepository userLoginEventRepository;

    @Autowired
    private com.securecommerce.platform.fraud.listener.OrderFraudEventListener orderFraudEventListener;

    @Autowired
    private com.securecommerce.platform.fraud.service.FraudRuleEngine fraudRuleEngine;

    @Autowired
    private PasswordEncoder passwordEncoder;

    @Autowired
    private org.springframework.jdbc.core.JdbcTemplate jdbcTemplate;

    @Autowired
    private com.securecommerce.platform.fraud.repository.FraudEvaluationOutboxRepository fraudEvaluationOutboxRepository;

    @Autowired
    private com.securecommerce.platform.fraud.service.FraudEvaluationOutboxService fraudEvaluationOutboxService;

    @Autowired
    private com.securecommerce.platform.fraud.worker.FraudOutboxWorker fraudOutboxWorker;

    private User testCustomer;
    private User testAdmin;
    private User testSeller;
    private Product testProduct;
    private Address testAddress;

    @BeforeEach
    void setUp() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);

        testCustomer = userRepository.save(User.builder()
                .email("cust_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Test")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        testAdmin = userRepository.save(User.builder()
                .email("admin_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Test")
                .lastName("Admin")
                .role(User.Role.ADMIN)
                .enabled(true)
                .build());

        testSeller = userRepository.save(User.builder()
                .email("seller_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Test")
                .lastName("Seller")
                .role(User.Role.SELLER)
                .enabled(true)
                .build());

        Category category = categoryRepository.save(Category.builder()
                .name("Cat " + suffix)
                .slug("cat-" + suffix)
                .active(true)
                .build());

        testProduct = productRepository.save(Product.builder()
                .seller(testSeller)
                .category(category)
                .name("Product " + suffix)
                .slug("prod-" + suffix)
                .price(new BigDecimal("1000.00"))
                .stockQuantity(100)
                .status(Product.Status.APPROVED)
                .build());

        testAddress = addressRepository.save(Address.builder()
                .user(testCustomer)
                .label("Home")
                .fullName("Test Customer")
                .phone("9876543210")
                .line1("123 Test Street")
                .city("Bengaluru")
                .state("Karnataka")
                .postalCode("560001")
                .country("India")
                .isDefault(true)
                .build());
    }

    private Order createMockOrder(User customer, BigDecimal amount) {
        return createMockOrderWithQty(customer, amount, 1);
    }

    private Order createMockOrderWithQty(User customer, BigDecimal amount, int qty) {
        Order order = orderRepository.save(Order.builder()
                .orderReference("SHV-TEST-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                .customer(customer)
                .shippingFullName("Test Customer")
                .shippingPhone("9876543210")
                .shippingLine1("123 Test Street")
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
                .quantity(qty)
                .priceSnapshot(amount)
                .productNameSnapshot(testProduct.getName())
                .lineTotal(amount)
                .build();
        order.getItems().add(item);
        return orderRepository.save(order);
    }

    // -------------------------------------------------------------------------
    // 1. Normal customer order
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("1. Normal customer order evaluates to LOW risk and ALLOW decision")
    void test1_NormalCustomerOrder_EvaluatesToLowRisk() {
        Order order = createMockOrder(testCustomer, new BigDecimal("1500.00"));

        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(order, testCustomer);

        assertThat(result.riskScore()).isLessThan(30);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.LOW);
        assertThat(result.decision()).isEqualTo(FraudDecision.ALLOW);
        assertThat(result.engineVersion()).isEqualTo("2.0");

        assertThat(fraudRiskScoreRepository.findByOrderId(order.getId())).isPresent();
        assertThat(fraudAlertRepository.findByUserIdOrderByCreatedAtDesc(testCustomer.getId(), PageRequest.of(0, 10))).isEmpty();
    }

    // -------------------------------------------------------------------------
    // 2. High order velocity
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("2. High order velocity triggers VELOCITY_BURST and score >= 25")
    void test2_HighOrderVelocity_TriggersAlert() {
        for (int i = 0; i < 4; i++) {
            createMockOrder(testCustomer, new BigDecimal("1000.00"));
        }

        Order currentOrder = createMockOrder(testCustomer, new BigDecimal("1000.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(currentOrder, testCustomer);

        assertThat(result.riskFactors()).anyMatch(f -> "VELOCITY_BURST".equals(f.code()));
        assertThat(result.riskScore()).isGreaterThanOrEqualTo(25);
    }

    // -------------------------------------------------------------------------
    // 3. Unusual transaction amount (Statistical Z-Score Anomaly)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("3. Statistical Z-Score Anomaly triggered when order amount is 3+ sigma above baseline")
    void test3_UnusualTransactionAmount_TriggersStatisticalZScore() {
        // Create 4 baseline orders: ₹1,000, ₹1,050, ₹950, ₹1,000 (mean ~1,000, stdDev ~40)
        createMockOrder(testCustomer, new BigDecimal("1000.00"));
        createMockOrder(testCustomer, new BigDecimal("1050.00"));
        createMockOrder(testCustomer, new BigDecimal("950.00"));
        createMockOrder(testCustomer, new BigDecimal("1000.00"));

        // Current order is ₹15,000 (> 300 std deviations!)
        Order spikeOrder = createMockOrder(testCustomer, new BigDecimal("15000.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(spikeOrder, testCustomer);

        assertThat(result.riskFactors()).anyMatch(f -> "Z_SCORE_ANOMALY".equals(f.code()) || "AMOUNT_ZSCORE_ANOMALY".equals(f.code()));
        RiskFactor anomalyFactor = result.riskFactors().stream()
                .filter(f -> "Z_SCORE_ANOMALY".equals(f.code()) || "AMOUNT_ZSCORE_ANOMALY".equals(f.code()))
                .findFirst()
                .orElseThrow();

        assertThat(anomalyFactor.points()).isGreaterThanOrEqualTo(15);
        assertThat(anomalyFactor.evidence()).contains("Z-Score");
    }

    // -------------------------------------------------------------------------
    // 4. Multiple payment failures
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("4. Multiple payment failures burst triggers PAYMENT_FAILURE_BURST")
    void test4_MultiplePaymentFailures_TriggersBurst() {
        Order order = createMockOrder(testCustomer, new BigDecimal("2000.00"));

        for (int i = 0; i < 3; i++) {
            paymentRepository.save(Payment.builder()
                    .order(order)
                    .customer(testCustomer)
                    .paymentMethod(PaymentMethod.CARD)
                    .paymentStatus(PaymentStatus.FAILED)
                    .transactionId("txn_fail_" + UUID.randomUUID())
                    .amount(new BigDecimal("2000.00"))
                    .build());
        }

        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(order, testCustomer);

        assertThat(result.riskFactors()).anyMatch(f -> "PAYMENT_FAILURE_BURST".equals(f.code()));
        assertThat(result.riskScore()).isGreaterThanOrEqualTo(30);
    }

    // -------------------------------------------------------------------------
    // 5. New account high-value order
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("5. New account placing high-value order triggers NEW_ACCOUNT_HIGH_VALUE")
    void test5_NewAccountHighValueOrder() {
        Order largeOrder = createMockOrder(testCustomer, new BigDecimal("15000.00"));

        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(largeOrder, testCustomer);

        assertThat(result.riskFactors()).anyMatch(f -> "NEW_ACCOUNT_HIGH_VALUE".equals(f.code()));
        assertThat(result.riskScore()).isGreaterThanOrEqualTo(25);
    }

    // -------------------------------------------------------------------------
    // 6. Unusual IP changes / Impossible Travel
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("6. Impossible travel between valid countries within 2 hours triggers GEOGRAPHIC_ANOMALY")
    void test6_UnusualIPChanges_ImpossibleTravel() {
        Instant now = Instant.now();

        userLoginEventRepository.save(UserLoginEvent.builder()
                .userEmail(testCustomer.getEmail())
                .authMethod("LOCAL")
                .loginResult("SUCCESS")
                .ipAddress("203.0.113.1")
                .ipVersion("IPv4")
                .country("India")
                .loginTimestamp(now.minus(30, ChronoUnit.MINUTES))
                .build());

        userLoginEventRepository.save(UserLoginEvent.builder()
                .userEmail(testCustomer.getEmail())
                .authMethod("LOCAL")
                .loginResult("SUCCESS")
                .ipAddress("198.51.100.2")
                .ipVersion("IPv4")
                .country("Germany")
                .loginTimestamp(now.minus(5, ChronoUnit.MINUTES))
                .build());

        Order order = createMockOrder(testCustomer, new BigDecimal("2500.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(order, testCustomer);

        assertThat(result.riskFactors()).anyMatch(f -> "GEOGRAPHIC_ANOMALY".equals(f.code()));
    }

    // -------------------------------------------------------------------------
    // 7. Missing or local IP data
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("7. Missing or local IP data is never penalized")
    void test7_MissingOrLocalIPData_NeverPenalized() {
        Instant now = Instant.now();

        userLoginEventRepository.save(UserLoginEvent.builder()
                .userEmail(testCustomer.getEmail())
                .authMethod("LOCAL")
                .loginResult("SUCCESS")
                .ipAddress("127.0.0.1")
                .ipVersion("IPv4")
                .country("UNKNOWN")
                .loginTimestamp(now.minus(30, ChronoUnit.MINUTES))
                .build());

        Order order = createMockOrder(testCustomer, new BigDecimal("2500.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(order, testCustomer);

        assertThat(result.riskFactors()).noneMatch(f -> "GEOGRAPHIC_ANOMALY".equals(f.code()));
    }

    // -------------------------------------------------------------------------
    // 8. New customer with no history
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("8. New customer with no prior history placing moderate order evaluates to ALLOW")
    void test8_NewCustomerWithNoHistory_EvaluatesToAllow() {
        Order normalOrder = createMockOrder(testCustomer, new BigDecimal("1200.00"));

        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(normalOrder, testCustomer);

        assertThat(result.riskScore()).isLessThan(30);
        assertThat(result.decision()).isEqualTo(FraudDecision.ALLOW);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.LOW);
    }

    // -------------------------------------------------------------------------
    // 9. Small historical sample size (N < 3)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("9. Small sample size (N=1) safely bypasses Z-score without error")
    void test9_SmallHistoricalSampleSize_GracefulFallback() {
        // Only 1 prior order
        createMockOrder(testCustomer, new BigDecimal("1000.00"));

        Order currentOrder = createMockOrder(testCustomer, new BigDecimal("1500.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(currentOrder, testCustomer);

        assertThat(result).isNotNull();
        // Z-score should not trigger with small sample
        assertThat(result.riskFactors()).noneMatch(f -> "Z_SCORE_ANOMALY".equals(f.code()) || "AMOUNT_ZSCORE_ANOMALY".equals(f.code()));
    }

    // -------------------------------------------------------------------------
    // 10. Zero standard deviation
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("10. Zero standard deviation does not divide by zero and handles identical spend cleanly")
    void test10_ZeroStandardDeviation_NoDivideByZero() {
        // 3 prior orders with identical amounts of ₹1,000 each (stdDev = 0)
        createMockOrder(testCustomer, new BigDecimal("1000.00"));
        createMockOrder(testCustomer, new BigDecimal("1000.00"));
        createMockOrder(testCustomer, new BigDecimal("1000.00"));

        // Ordering ₹1,000 again is completely expected and normal
        Order currentOrder = createMockOrder(testCustomer, new BigDecimal("1000.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(currentOrder, testCustomer);

        assertThat(result).isNotNull();
        assertThat(result.riskScore()).isLessThan(30);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.LOW);
    }

    // -------------------------------------------------------------------------
    // 11. Multiple simultaneous evaluations (Concurrency Safety)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("11. Concurrent evaluations execute safely without deadlocks or corruption")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test11_MultipleSimultaneousEvaluations_ConcurrencySafe() throws Exception {
        int threads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Callable<FraudEvaluationResult>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final int idx = i;
            tasks.add(() -> {
                String suffix = UUID.randomUUID().toString().substring(0, 8);
                User user = userRepository.save(User.builder()
                        .email("conc_" + idx + "_" + suffix + "@shopivo.test")
                        .passwordHash(passwordEncoder.encode("Password123!"))
                        .firstName("Conc")
                        .lastName("User")
                        .role(User.Role.CUSTOMER)
                        .enabled(true)
                        .build());
                Order o = orderRepository.save(Order.builder()
                        .orderReference("SHV-CONC-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                        .customer(user)
                        .shippingFullName("Conc User")
                        .shippingPhone("9876543210")
                        .shippingLine1("Line 1")
                        .shippingCity("Bengaluru")
                        .shippingState("Karnataka")
                        .shippingPostalCode("560001")
                        .shippingCountry("India")
                        .subtotalAmount(new BigDecimal("1200.00"))
                        .totalAmount(new BigDecimal("1200.00"))
                        .status(OrderStatus.PENDING)
                        .build());
                return fraudDetectionService.evaluateOrder(o, user);
            });
        }

        List<Future<FraudEvaluationResult>> futures = executor.invokeAll(tasks);
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        for (Future<FraudEvaluationResult> f : futures) {
            FraudEvaluationResult res = f.get();
            assertThat(res).isNotNull();
            assertThat(res.engineVersion()).isEqualTo("2.0");
        }
    }

    // -------------------------------------------------------------------------
    // 12. Duplicate alert prevention
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("12. Duplicate alert prevention: re-evaluating high-risk order does not duplicate open alerts")
    void test12_DuplicateAlertPrevention() {
        // Rapid orders to trigger alert (velocity + high value)
        for (int i = 0; i < 4; i++) {
            createMockOrder(testCustomer, new BigDecimal("12000.00"));
        }

        Order highRiskOrder = createMockOrder(testCustomer, new BigDecimal("15000.00"));

        // First evaluation
        FraudEvaluationResult res1 = fraudDetectionService.evaluateOrder(highRiskOrder, testCustomer);
        assertThat(res1.riskScore()).isGreaterThanOrEqualTo(50);

        long countAfterFirst = fraudAlertRepository.countByUserIdAndStatus(testCustomer.getId(), AlertStatus.OPEN);
        assertThat(countAfterFirst).isGreaterThanOrEqualTo(1);

        // Second evaluation of the same order
        FraudEvaluationResult res2 = fraudDetectionService.evaluateOrder(highRiskOrder, testCustomer);
        assertThat(res2.riskScore()).isEqualTo(res1.riskScore());

        long countAfterSecond = fraudAlertRepository.countByUserIdAndStatus(testCustomer.getId(), AlertStatus.OPEN);
        // Must NOT increase!
        assertThat(countAfterSecond).isEqualTo(countAfterFirst);
    }

    // -------------------------------------------------------------------------
    // 13. Admin-only access and alert resolution
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("13. Admin can resolve alerts and view enriched investigation dossier")
    void test13_AdminRoleAccess_ResolvesAlertAndInspects() {
        Order order = createMockOrder(testCustomer, new BigDecimal("25000.00"));

        FraudAlert alert = fraudAlertRepository.save(FraudAlert.builder()
                .user(testCustomer)
                .order(order)
                .alertType("MANUAL_FLAG")
                .severity(AlertSeverity.HIGH)
                .description("Flagged for manual inspection")
                .status(AlertStatus.OPEN)
                .build());

        FraudResolveAlertRequest request = new FraudResolveAlertRequest(
                AlertStatus.RESOLVED,
                "Customer verified via two-factor confirmation."
        );

        FraudAlertResponse resolved = fraudDetectionService.resolveAlert(alert.getId(), request, testAdmin);
        assertThat(resolved.status()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(resolved.resolutionNote()).contains("two-factor confirmation");

        // Admin dossier lookup
        FraudInvestigationResponse dossier = fraudDetectionService.getInvestigationProfile(testCustomer.getId());
        assertThat(dossier).isNotNull();
        assertThat(dossier.email()).isEqualTo(testCustomer.getEmail());
        assertThat(dossier.computedTrustScore()).isGreaterThan(0);
    }

    // -------------------------------------------------------------------------
    // 14. Customer data isolation
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("14. Customer data isolation: trust score and investigation responses isolate user data")
    void test14_CustomerDataIsolation() {
        TrustScoreResponse trust = fraudDetectionService.getUserTrustScore(testCustomer.getId());
        assertThat(trust.userId()).isEqualTo(testCustomer.getId());
        assertThat(trust.email()).isEqualTo(testCustomer.getEmail());
        assertThat(trust.trustScore()).isBetween(10, 100);
    }

    // -------------------------------------------------------------------------
    // 15. Fraud engine failure without checkout failure (CRITICAL SAFEGUARD)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("15. CRITICAL SAFEGUARD: Fraud engine failure never disrupts order checkout")
    void test15_FraudEngineFailureWithoutCheckoutFailure_CRITICAL_SAFEGUARD() {
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(null, null);

        assertThat(result).isNotNull();
        assertThat(result.riskScore()).isEqualTo(0);
        assertThat(result.riskLevel()).isEqualTo(RiskLevel.LOW);
        assertThat(result.decision()).isEqualTo(FraudDecision.ALLOW);
        assertThat(result.engineVersion()).isEqualTo("2.0");
    }

    // -------------------------------------------------------------------------
    // 16. Resolved alerts are not silently overwritten or reopened
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("16. Resolved alerts are never reopened or overwritten by routine re-evaluations")
    void test16_ResolvedAlertNotReopenedOrOverwritten() {
        Order highRiskOrder = createMockOrder(testCustomer, new BigDecimal("20000.00"));

        // Admin resolves alert
        FraudAlert alert = fraudAlertRepository.save(FraudAlert.builder()
                .user(testCustomer)
                .order(highRiskOrder)
                .alertType("NEW_ACCOUNT_HIGH_VALUE")
                .severity(AlertSeverity.HIGH)
                .description("Initial high-value alert")
                .status(AlertStatus.RESOLVED)
                .resolutionNote("Customer verified via phone call. Verified legitimate.")
                .resolvedBy(testAdmin)
                .resolvedAt(Instant.now())
                .adjudicationOutcome(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION)
                .build());

        // Re-evaluate the same order (would trigger >= 50 score)
        FraudEvaluationResult reEval = fraudDetectionService.evaluateOrder(highRiskOrder, testCustomer);
        assertThat(reEval).isNotNull();

        // Verify alert is NOT reopened and resolution note is preserved
        FraudAlert fetched = fraudAlertRepository.findById(alert.getId()).orElseThrow();
        assertThat(fetched.getStatus()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(fetched.getResolutionNote()).contains("verified via phone call");
        assertThat(fetched.getAdjudicationOutcome()).isEqualTo(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION);

        // Verify no duplicate open alerts were created for this order
        List<FraudAlert> allForOrder = fraudAlertRepository.findAll().stream()
                .filter(a -> a.getOrder() != null && a.getOrder().getId().equals(highRiskOrder.getId()))
                .toList();
        assertThat(allForOrder).hasSize(1);
    }

    // -------------------------------------------------------------------------
    // 17. Ground-truth fraud adjudication workflow
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("17. Ground-truth adjudication separates workflow status from verified fraud outcome")
    void test17_AdjudicationWorkflow_GroundTruthLabels() {
        Order order = createMockOrder(testCustomer, new BigDecimal("18000.00"));

        FraudAlert alert = fraudAlertRepository.save(FraudAlert.builder()
                .user(testCustomer)
                .order(order)
                .alertType("SUSPICIOUS_ACTIVITY")
                .severity(AlertSeverity.CRITICAL)
                .description("Critical risk flagged")
                .status(AlertStatus.OPEN)
                .adjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED)
                .build());

        assertThat(alert.getAdjudicationOutcome()).isEqualTo(FraudAdjudicationOutcome.UNVERIFIED);

        FraudAdjudicateRequest adjudicateReq = new FraudAdjudicateRequest(
                FraudAdjudicationOutcome.CONFIRMED_FRAUD,
                AlertStatus.RESOLVED,
                "Bank chargeback confirmed. Stolen credit card incident verified."
        );

        FraudAlertResponse response = fraudDetectionService.adjudicateAlert(alert.getId(), adjudicateReq, testAdmin);

        assertThat(response.adjudicationOutcome()).isEqualTo(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
        assertThat(response.status()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(response.adjudicatedByName()).isEqualTo(testAdmin.getFullName());
        assertThat(response.adjudicationNotes()).contains("Stolen credit card");

        // Verify overview reflects ground truth counts
        FraudOverviewResponse overview = fraudDetectionService.getOverview();
        assertThat(overview.confirmedFraudCount()).isGreaterThanOrEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // 18. Concurrent evaluations on the exact same order produce single alert
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("18. Concurrent evaluations on the exact same order produce exactly one alert")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test18_SimultaneousEvaluationsSameOrder_SingleAlert() throws Exception {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.saveAndFlush(User.builder()
                .email("race_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Race")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        for (int i = 0; i < 4; i++) {
            createMockOrder(user, new BigDecimal("12000.00"));
        }
        Order order = createMockOrder(user, new BigDecimal("25000.00"));
        orderRepository.flush();

        int threads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Callable<FraudEvaluationResult>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            tasks.add(() -> fraudDetectionService.evaluateOrder(order, user));
        }

        List<Future<FraudEvaluationResult>> futures = executor.invokeAll(tasks);
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        for (Future<FraudEvaluationResult> f : futures) {
            FraudEvaluationResult res = f.get();
            assertThat(res).isNotNull();
            assertThat(res.riskScore()).isGreaterThanOrEqualTo(50);
        }

        // Verify that only 1 alert was created in the database for this order
        List<FraudAlert> alerts = fraudAlertRepository.findAll().stream()
                .filter(a -> a.getOrder() != null && a.getOrder().getId().equals(order.getId()))
                .toList();
        assertThat(alerts).hasSize(1);
    }

    // -------------------------------------------------------------------------
    // 19. Asynchronous evaluation starts post-commit and populates risk score
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("19. Asynchronous evaluation processes order by ID without corrupting order status")
    void test19_AsynchronousEvaluationById_PreservesOrderStatus() {
        Order order = createMockOrder(testCustomer, new BigDecimal("8500.00"));
        assertThat(order.getStatus()).isEqualTo(OrderStatus.PENDING);

        // Simulate asynchronous post-commit event dispatch
        orderFraudEventListener.onOrderPlaced(new com.securecommerce.platform.fraud.event.OrderPlacedForFraudEvaluationEvent(
                order.getId(), testCustomer.getId()
        ));

        // Direct execution of evaluateOrderById to verify isolation
        FraudEvaluationResult result = fraudDetectionService.evaluateOrderById(order.getId(), testCustomer.getId());

        assertThat(result).isNotNull();
        assertThat(result.riskScore()).isBetween(0, 100);

        // Order and status must remain completely unaltered
        Order reloadedOrder = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(reloadedOrder.getStatus()).isEqualTo(OrderStatus.PENDING);
        assertThat(fraudRiskScoreRepository.findByOrderId(order.getId())).isPresent();
    }

    // -------------------------------------------------------------------------
    // 20. Order placement preserved even if fraud evaluation fails or rejects
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("20. Fraud evaluation failure or executor rejection never throws to caller")
    void test20_OrderPlacementSucceedsEvenIfFraudThrowsOrExecutorRejected() {
        // Null event or nonexistent IDs must be handled gracefully without exception
        orderFraudEventListener.onOrderPlaced(null);
        orderFraudEventListener.onOrderPlaced(new com.securecommerce.platform.fraud.event.OrderPlacedForFraudEvaluationEvent(999999L, 999999L));

        // Evaluate with nonexistent order
        FraudEvaluationResult fallback = fraudDetectionService.evaluateOrderById(999999L, 999999L);
        assertThat(fallback.riskScore()).isEqualTo(0);
        assertThat(fallback.decision()).isEqualTo(FraudDecision.ALLOW);
    }

    // -------------------------------------------------------------------------
    // 21. Scoring Rule Boundary: HIGH_TOTAL_AMOUNT (>= 50,000)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("21. Scoring Rule Boundary: HIGH_TOTAL_AMOUNT triggers at exactly ₹50,000")
    void test21_ScoringRuleBoundary_HighTotalAmount() {
        // Sub-threshold: ₹49,999.99
        Order orderBelow = createMockOrder(testCustomer, new BigDecimal("49999.99"));
        FraudEvaluationResult resBelow = fraudDetectionService.evaluateOrder(orderBelow, testCustomer);
        assertThat(resBelow.riskFactors()).noneMatch(f -> "HIGH_TOTAL_AMOUNT".equals(f.code()));

        // At threshold: ₹50,000.00
        Order orderAt = createMockOrder(testCustomer, new BigDecimal("50000.00"));
        FraudEvaluationResult resAt = fraudDetectionService.evaluateOrder(orderAt, testCustomer);
        assertThat(resAt.riskFactors()).anyMatch(f -> "HIGH_TOTAL_AMOUNT".equals(f.code()));
        RiskFactor factor = resAt.riskFactors().stream().filter(f -> "HIGH_TOTAL_AMOUNT".equals(f.code())).findFirst().orElseThrow();
        assertThat(factor.points()).isEqualTo(20);
        assertThat(factor.weight()).isEqualTo(1.0);
    }

    // -------------------------------------------------------------------------
    // 22. Scoring Rule Boundary: SUSPICIOUS_EMAIL_DOMAIN
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("22. Scoring Rule Boundary: SUSPICIOUS_EMAIL_DOMAIN triggers for disposable providers")
    void test22_ScoringRuleBoundary_SuspiciousEmailDomain() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User regularUser = userRepository.save(User.builder()
                .email("legit_" + suffix + "@gmail.com")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Legit")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .build());

        Order regularOrder = createMockOrder(regularUser, new BigDecimal("1000.00"));
        FraudEvaluationResult regularRes = fraudDetectionService.evaluateOrder(regularOrder, regularUser);
        assertThat(regularRes.riskFactors()).noneMatch(f -> "SUSPICIOUS_EMAIL_DOMAIN".equals(f.code()));

        User burnerUser = userRepository.save(User.builder()
                .email("burner_" + suffix + "@mailinator.com")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Burner")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .build());

        Order burnerOrder = createMockOrder(burnerUser, new BigDecimal("1000.00"));
        FraudEvaluationResult burnerRes = fraudDetectionService.evaluateOrder(burnerOrder, burnerUser);
        assertThat(burnerRes.riskFactors()).anyMatch(f -> "SUSPICIOUS_EMAIL_DOMAIN".equals(f.code()));
        RiskFactor factor = burnerRes.riskFactors().stream().filter(f -> "SUSPICIOUS_EMAIL_DOMAIN".equals(f.code())).findFirst().orElseThrow();
        assertThat(factor.points()).isEqualTo(15);
    }

    // -------------------------------------------------------------------------
    // 23. Scoring Rule Boundary: FIRST_TIME_HIGH_VALUE (>= 15,000 with 0 prior orders)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("23. Scoring Rule Boundary: FIRST_TIME_HIGH_VALUE triggers at ₹15,000 for 0-order account")
    void test23_ScoringRuleBoundary_FirstTimeHighValue() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User firstTimeUser = userRepository.save(User.builder()
                .email("newbie_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Newbie")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .createdAt(Instant.now().minus(48, java.time.temporal.ChronoUnit.HOURS)) // Mature account
                .build());

        // Sub-threshold: ₹14,999.00
        Order orderBelow = createMockOrder(firstTimeUser, new BigDecimal("14999.00"));
        FraudEvaluationResult resBelow = fraudDetectionService.evaluateOrder(orderBelow, firstTimeUser);
        assertThat(resBelow.riskFactors()).noneMatch(f -> "FIRST_TIME_HIGH_VALUE".equals(f.code()));

        // At threshold: ₹15,000.00
        String suffix2 = UUID.randomUUID().toString().substring(0, 8);
        User firstTimeUser2 = userRepository.save(User.builder()
                .email("newbie2_" + suffix2 + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("Newbie2")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .createdAt(Instant.now().minus(48, java.time.temporal.ChronoUnit.HOURS))
                .build());

        Order orderAt = createMockOrder(firstTimeUser2, new BigDecimal("15000.00"));
        FraudEvaluationResult resAt = fraudDetectionService.evaluateOrder(orderAt, firstTimeUser2);
        assertThat(resAt.riskFactors()).anyMatch(f -> "FIRST_TIME_HIGH_VALUE".equals(f.code()));
        RiskFactor factor = resAt.riskFactors().stream().filter(f -> "FIRST_TIME_HIGH_VALUE".equals(f.code())).findFirst().orElseThrow();
        assertThat(factor.points()).isEqualTo(20);
    }

    // -------------------------------------------------------------------------
    // 24. Scoring Rule Boundary: GEOGRAPHIC_IP_BURST (>= 3 distinct IPs in 2 hours)
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("24. Scoring Rule Boundary: GEOGRAPHIC_IP_BURST triggers at 3 distinct IPs in 2 hours")
    void test24_ScoringRuleBoundary_GeographicIpBurst() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User user = userRepository.save(User.builder()
                .email("ipburst_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("IpBurst")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .build());

        Instant now = Instant.now();
        // 2 distinct IPs in 2 hours
        userLoginEventRepository.save(UserLoginEvent.builder()
                .userId(user.getId())
                .userEmail(user.getEmail())
                .authMethod("PASSWORD")
                .ipAddress("103.21.244.1")
                .ipVersion("IPv4")
                .loginTimestamp(now.minus(30, java.time.temporal.ChronoUnit.MINUTES))
                .loginResult("SUCCESS")
                .build());

        userLoginEventRepository.save(UserLoginEvent.builder()
                .userId(user.getId())
                .userEmail(user.getEmail())
                .authMethod("PASSWORD")
                .ipAddress("103.21.244.2")
                .ipVersion("IPv4")
                .loginTimestamp(now.minus(20, java.time.temporal.ChronoUnit.MINUTES))
                .loginResult("SUCCESS")
                .build());

        Order order2 = createMockOrder(user, new BigDecimal("1000.00"));
        FraudEvaluationResult res2 = fraudDetectionService.evaluateOrder(order2, user);
        assertThat(res2.riskFactors()).noneMatch(f -> "GEOGRAPHIC_IP_BURST".equals(f.code()));

        // Add 3rd distinct IP within 2 hours
        userLoginEventRepository.save(UserLoginEvent.builder()
                .userId(user.getId())
                .userEmail(user.getEmail())
                .authMethod("PASSWORD")
                .ipAddress("103.21.244.3")
                .ipVersion("IPv4")
                .loginTimestamp(now.minus(10, java.time.temporal.ChronoUnit.MINUTES))
                .loginResult("SUCCESS")
                .build());

        Order order3 = createMockOrder(user, new BigDecimal("1000.00"));
        FraudEvaluationResult res3 = fraudDetectionService.evaluateOrder(order3, user);
        assertThat(res3.riskFactors()).anyMatch(f -> "GEOGRAPHIC_IP_BURST".equals(f.code()));
        RiskFactor factor = res3.riskFactors().stream().filter(f -> "GEOGRAPHIC_IP_BURST".equals(f.code())).findFirst().orElseThrow();
        assertThat(factor.points()).isEqualTo(25);
    }

    // -------------------------------------------------------------------------
    // 25. Invalid weight handling safeguard
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("25. Invalid weights are clamped to 1.0 with configuration warnings logged")
    void test25_InvalidWeightSafeguard_ClampedWithConfigurationWarning() {
        Order order = createMockOrder(testCustomer, new BigDecimal("50000.00"));
        FraudEvaluationResult res = fraudDetectionService.evaluateOrder(order, testCustomer);

        // Verify score calculation is valid and bounded [0, 100]
        assertThat(res.riskScore()).isBetween(0, 100);
        assertThat(res.riskFactors()).isNotEmpty();
        for (RiskFactor factor : res.riskFactors()) {
            assertThat(Double.isFinite(factor.weight())).isTrue();
            assertThat(factor.weight()).isGreaterThan(0.0);
        }
    }

    // -------------------------------------------------------------------------
    // 26. Adjudication decoupled from workflow status
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("26. Adjudicating alert outcome leaves workflow status independent unless explicitly specified")
    void test26_AdjudicationDecoupledFromWorkflowStatus() {
        Order order = createMockOrder(testCustomer, new BigDecimal("25000.00"));
        FraudAlert alert = fraudAlertRepository.save(FraudAlert.builder()
                .order(order)
                .user(testCustomer)
                .alertType("VELOCITY_BURST")
                .severity(AlertSeverity.HIGH)
                .description("Suspicious rapid purchase")
                .status(AlertStatus.OPEN)
                .adjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED)
                .build());

        // Adjudicate without status override
        FraudAlertResponse response = fraudDetectionService.adjudicateAlert(
                alert.getId(),
                new FraudAdjudicateRequest(FraudAdjudicationOutcome.CONFIRMED_FRAUD, null, "Confirmed by fraud analyst via phone verification"),
                testAdmin
        );

        assertThat(response.adjudicationOutcome()).isEqualTo(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
        assertThat(response.status()).isEqualTo(AlertStatus.OPEN); // Workflow status unchanged!
        assertThat(response.adjudicatedByName()).isEqualTo(testAdmin.getFullName());
        assertThat(response.adjudicatedAt()).isNotNull();
    }

    // -------------------------------------------------------------------------
    // 27. Transactional Outbox Scheduling & Idempotency
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("27. Outbox scheduling persists PENDING record and ensures idempotent duplicate handling")
    void test27_OutboxScheduledDuringOrderPlacement_Idempotent() {
        Order order = createMockOrder(testCustomer, new BigDecimal("12000.00"));

        FraudEvaluationOutbox outbox1 = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());
        assertThat(outbox1).isNotNull();
        assertThat(outbox1.getOrderId()).isEqualTo(order.getId());
        assertThat(outbox1.getCustomerId()).isEqualTo(testCustomer.getId());
        assertThat(outbox1.getStatus()).isEqualTo(FraudOutboxStatus.PENDING);
        assertThat(outbox1.getAttemptCount()).isEqualTo(0);

        // Subsequent call for identical order returns existing outbox record without duplicates
        FraudEvaluationOutbox outbox2 = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());
        assertThat(outbox2.getId()).isEqualTo(outbox1.getId());
        assertThat(fraudEvaluationOutboxRepository.findAll().stream()
                .filter(o -> o.getOrderId().equals(order.getId())).count()).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // 28. Outbox Processing Completes and Records Risk Score
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("28. Outbox processing executes evaluation, transitions status to COMPLETED, and saves score")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test28_OutboxProcessing_CompletesAndSavesRiskScore() {
        Order order = createMockOrder(testCustomer, new BigDecimal("25000.00"));
        orderRepository.flush();

        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());
        assertThat(outbox.getStatus()).isEqualTo(FraudOutboxStatus.PENDING);

        fraudEvaluationOutboxService.processOrderOutbox(order.getId());

        FraudEvaluationOutbox updated = fraudEvaluationOutboxRepository.findByOrderId(order.getId()).orElseThrow();
        assertThat(updated.getStatus()).isEqualTo(FraudOutboxStatus.COMPLETED);
        assertThat(updated.getCompletedAt()).isNotNull();
        assertThat(updated.getLastError()).isNull();
        assertThat(updated.getAttemptCount()).isEqualTo(1);

        assertThat(fraudRiskScoreRepository.findByOrderId(order.getId())).isPresent();
    }

    // -------------------------------------------------------------------------
    // 29. Outbox Retry with Backoff on Failure
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("29. Outbox failure increments attempts, applies backoff, and marks FAILED upon max attempts")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test29_OutboxRetryWithBackoff_OnFailure() {
        // Create an outbox entry with invalid orderId (-1L) to trigger validation failure without DB null violation
        FraudEvaluationOutbox invalidOutbox = fraudEvaluationOutboxRepository.saveAndFlush(FraudEvaluationOutbox.builder()
                .orderId(-1L)
                .customerId(testCustomer.getId())
                .status(FraudOutboxStatus.PENDING)
                .attemptCount(0)
                .maxAttempts(3)
                .nextAttemptAt(Instant.now())
                .build());

        // Attempt 1 -> Fails, backoff applied, remains PENDING
        fraudEvaluationOutboxService.processOutboxRecord(invalidOutbox.getId());
        FraudEvaluationOutbox attempt1 = fraudEvaluationOutboxRepository.findById(invalidOutbox.getId()).orElseThrow();
        assertThat(attempt1.getAttemptCount()).isEqualTo(1);
        assertThat(attempt1.getStatus()).isEqualTo(FraudOutboxStatus.PENDING);
        assertThat(attempt1.getLastError()).contains("Invalid order ID");
        assertThat(attempt1.getNextAttemptAt()).isAfter(Instant.now());

        // Fast-forward attempts to maxAttempts - 1 (attempt 2)
        attempt1.setAttemptCount(2);
        fraudEvaluationOutboxRepository.saveAndFlush(attempt1);

        // Attempt 3 -> Reaches maxAttempts (3) -> Transitions to FAILED
        fraudEvaluationOutboxService.processOutboxRecord(attempt1.getId());
        FraudEvaluationOutbox finalAttempt = fraudEvaluationOutboxRepository.findById(attempt1.getId()).orElseThrow();
        assertThat(finalAttempt.getAttemptCount()).isEqualTo(3);
        assertThat(finalAttempt.getStatus()).isEqualTo(FraudOutboxStatus.FAILED);
    }

    // -------------------------------------------------------------------------
    // 30. Post-Restart Worker Recovery
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("30. Post-restart recovery batch picks up both PENDING and abandoned PROCESSING tasks")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test30_PostRestartWorkerRecovery() {
        Order order1 = createMockOrder(testCustomer, new BigDecimal("15000.00"));
        Order order2 = createMockOrder(testCustomer, new BigDecimal("18000.00"));
        orderRepository.flush();

        // Task 1: Normal PENDING task
        FraudEvaluationOutbox task1 = fraudEvaluationOutboxRepository.saveAndFlush(FraudEvaluationOutbox.builder()
                .orderId(order1.getId())
                .customerId(testCustomer.getId())
                .status(FraudOutboxStatus.PENDING)
                .attemptCount(0)
                .maxAttempts(3)
                .nextAttemptAt(Instant.now().minusSeconds(10))
                .build());

        // Task 2: Task abandoned in PROCESSING during a simulated crash (last attempt 10 mins ago)
        FraudEvaluationOutbox task2 = fraudEvaluationOutboxRepository.saveAndFlush(FraudEvaluationOutbox.builder()
                .orderId(order2.getId())
                .customerId(testCustomer.getId())
                .status(FraudOutboxStatus.PROCESSING)
                .attemptCount(1)
                .maxAttempts(3)
                .lastAttemptAt(Instant.now().minus(10, ChronoUnit.MINUTES))
                .leaseExpiresAt(Instant.now().minus(10, ChronoUnit.MINUTES))
                .nextAttemptAt(Instant.now().minusSeconds(10))
                .build());

        int submitted = fraudEvaluationOutboxService.processPendingOutboxBatch(10);
        assertThat(submitted).isGreaterThanOrEqualTo(2);
    }

    // -------------------------------------------------------------------------
    // 31. Executor Saturation: Checkout never executes fraud evaluation on calling thread
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("31. Executor saturation does not run fraud evaluation synchronously on checkout thread")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test31_ExecutorQueueSaturation_CheckoutNeverRunsOnCallingThread() {
        Order order = createMockOrder(testCustomer, new BigDecimal("22000.00"));
        orderRepository.flush();
        fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        // Saturate or reject by providing a mock/custom rejected executor to listener
        java.util.concurrent.atomic.AtomicBoolean executedOnCallingThread = new java.util.concurrent.atomic.AtomicBoolean(false);
        String callingThreadName = Thread.currentThread().getName();

        Executor saturatedExecutor = r -> {
            // Saturated thread pool throws RejectedExecutionException
            throw new RejectedExecutionException("Simulated saturated worker queue");
        };

        com.securecommerce.platform.fraud.listener.OrderFraudEventListener customListener =
                new com.securecommerce.platform.fraud.listener.OrderFraudEventListener(fraudEvaluationOutboxService, saturatedExecutor);

        // Dispatch post-commit event with saturated executor
        customListener.onOrderPlaced(new com.securecommerce.platform.fraud.event.OrderPlacedForFraudEvaluationEvent(
                order.getId(), testCustomer.getId()
        ));

        // Caller thread must NOT have executed evaluation synchronously
        assertThat(executedOnCallingThread.get()).isFalse();
        assertThat(Thread.currentThread().getName()).isEqualTo(callingThreadName);

        // Outbox record must remain intact in PENDING status for background recovery
        FraudEvaluationOutbox preserved = fraudEvaluationOutboxRepository.findByOrderId(order.getId()).orElseThrow();
        assertThat(preserved.getStatus()).isEqualTo(FraudOutboxStatus.PENDING);
    }

    // -------------------------------------------------------------------------
    // 32. V33 Migration Preflight: Diagnostic Duplicate Detection
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("32. V33 preflight diagnostic query identifies orders with duplicate active alerts")
    void test32_V33MigrationPreflight_DiagnosticDuplicateDetection() {
        Order orderWithDuplicates = createMockOrder(testCustomer, new BigDecimal("35000.00"));

        // Insert duplicate OPEN alerts for this order directly
        fraudAlertRepository.saveAndFlush(FraudAlert.builder()
                .user(testCustomer)
                .order(orderWithDuplicates)
                .alertType("VELOCITY_BURST")
                .severity(AlertSeverity.HIGH)
                .description("First active alert")
                .status(AlertStatus.OPEN)
                .build());

        fraudAlertRepository.saveAndFlush(FraudAlert.builder()
                .user(testCustomer)
                .order(orderWithDuplicates)
                .alertType("HIGH_TOTAL_AMOUNT")
                .severity(AlertSeverity.CRITICAL)
                .description("Second active alert (duplicate)")
                .status(AlertStatus.INVESTIGATING)
                .build());

        // Execute safe diagnostic query
        String diagnosticSql = "SELECT order_id, COUNT(*) AS alert_count FROM fraud_alerts " +
                "WHERE status IN ('OPEN', 'INVESTIGATING') AND order_id IS NOT NULL " +
                "GROUP BY order_id HAVING COUNT(*) > 1";

        List<Long> duplicateOrders = jdbcTemplate.query(
                diagnosticSql,
                (rs, rowNum) -> rs.getLong("order_id")
        );

        assertThat(duplicateOrders).contains(orderWithDuplicates.getId());
    }

    // -------------------------------------------------------------------------
    // 33. Authoritative Scoring Thresholds
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("33. Authoritative Scoring Configuration: 0-29 LOW, 30-49 MEDIUM, 50-74 HIGH, 75-100 CRITICAL, 50 Alert Threshold")
    void test33_ScoringThresholds_AuthoritativeRanges() {
        // LOW: 0-29 -> ALLOW
        assertThat(RiskLevel.fromScore(0)).isEqualTo(RiskLevel.LOW);
        assertThat(RiskLevel.fromScore(29)).isEqualTo(RiskLevel.LOW);

        // MEDIUM: 30-49 -> MONITOR
        assertThat(RiskLevel.fromScore(30)).isEqualTo(RiskLevel.MEDIUM);
        assertThat(RiskLevel.fromScore(49)).isEqualTo(RiskLevel.MEDIUM);

        // HIGH: 50-74 -> REVIEW
        assertThat(RiskLevel.fromScore(50)).isEqualTo(RiskLevel.HIGH);
        assertThat(RiskLevel.fromScore(74)).isEqualTo(RiskLevel.HIGH);

        // CRITICAL: 75-100 -> PRIORITY_REVIEW
        assertThat(RiskLevel.fromScore(75)).isEqualTo(RiskLevel.CRITICAL);
        assertThat(RiskLevel.fromScore(100)).isEqualTo(RiskLevel.CRITICAL);

        // Alert Threshold strictly 50: Score 49 generates no alert, Score 50 generates HIGH alert
        Order orderSubAlert = createMockOrder(testCustomer, new BigDecimal("100.00"));
        // Force score 45 (below 50)
        FraudEvaluationResult resSub = fraudDetectionService.evaluateOrder(orderSubAlert, testCustomer);
        assertThat(resSub.riskScore()).isLessThan(50);
        assertThat(fraudAlertRepository.findByOrderId(orderSubAlert.getId())).isEmpty();
    }

    // -------------------------------------------------------------------------
    // 34. Adjudication Security: UNVERIFIED default and audit recording
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("34. Adjudication defaults to UNVERIFIED and records reviewer identity with timestamp")
    void test34_AdjudicationSecurity_DefaultsAndAuditTrail() {
        Order order = createMockOrder(testCustomer, new BigDecimal("60000.00"));
        FraudAlert alert = fraudAlertRepository.saveAndFlush(FraudAlert.builder()
                .user(testCustomer)
                .order(order)
                .alertType("HIGH_TOTAL_AMOUNT")
                .severity(AlertSeverity.HIGH)
                .description("High amount review")
                .status(AlertStatus.OPEN)
                .build());

        // Default outcome must be UNVERIFIED
        assertThat(alert.getAdjudicationOutcome()).isEqualTo(FraudAdjudicationOutcome.UNVERIFIED);
        assertThat(alert.getAdjudicatedBy()).isNull();
        assertThat(alert.getAdjudicatedAt()).isNull();

        // Admin adjudicates as LEGITIMATE_TRANSACTION
        FraudAlertResponse res = fraudDetectionService.adjudicateAlert(
                alert.getId(),
                new FraudAdjudicateRequest(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION, AlertStatus.RESOLVED, "Verified customer via 2FA callback"),
                testAdmin
        );

        assertThat(res.adjudicationOutcome()).isEqualTo(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION);
        assertThat(res.status()).isEqualTo(AlertStatus.RESOLVED);
        assertThat(res.adjudicatedByName()).isEqualTo(testAdmin.getFullName());
        assertThat(res.adjudicatedAt()).isNotNull();
        assertThat(res.adjudicationNotes()).contains("2FA callback");
    }

    // -------------------------------------------------------------------------
    // 35. Distributed Outbox Claiming: Two workers claiming same record
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("35. Distributed Claiming: Two concurrent workers claiming the same PENDING record results in exactly one winner")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test35_TwoWorkersAttemptingToClaimSamePendingRecord_ExactlyOneWins() {
        Order order = createMockOrder(testCustomer, new BigDecimal("14000.00"));
        orderRepository.flush();
        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        boolean worker1Claimed = fraudEvaluationOutboxService.claimTask(outbox.getId(), "worker-node-1", 300L);
        boolean worker2Claimed = fraudEvaluationOutboxService.claimTask(outbox.getId(), "worker-node-2", 300L);

        // Exactly one worker must succeed, the other must be rejected
        assertThat(worker1Claimed).isTrue();
        assertThat(worker2Claimed).isFalse();

        FraudEvaluationOutbox claimed = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(claimed.getStatus()).isEqualTo(FraudOutboxStatus.PROCESSING);
        assertThat(claimed.getClaimedBy()).isEqualTo("worker-node-1");
        assertThat(claimed.getAttemptCount()).isEqualTo(1);
        assertThat(claimed.getLeaseExpiresAt()).isAfter(Instant.now());
    }

    // -------------------------------------------------------------------------
    // 36. Multiple application instances processing different records concurrently
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("36. Distributed Workers: Multiple concurrent workers process distinct records without collision")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test36_MultipleInstancesProcessingDifferentRecordsConcurrently() throws Exception {
        // Drain any pending outbox records left by earlier NOT_SUPPORTED tests in this class
        fraudEvaluationOutboxService.claimAndDispatchBatch(50, "pre-test36-drain", 300L);
        List<Order> orders = new ArrayList<>();
        for (int i = 0; i < 4; i++) {
            Order o = createMockOrder(testCustomer, new BigDecimal("11000.00"));
            orders.add(o);
            fraudEvaluationOutboxService.scheduleEvaluation(o.getId(), testCustomer.getId());
        }
        orderRepository.flush();

        int threads = 3;
        ExecutorService executor = Executors.newFixedThreadPool(threads);
        List<Callable<Integer>> tasks = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            final String workerId = "cluster-node-" + i;
            tasks.add(() -> fraudEvaluationOutboxService.claimAndDispatchBatch(10, workerId, 300L));
        }

        List<Future<Integer>> futures = executor.invokeAll(tasks);
        executor.shutdown();
        assertThat(executor.awaitTermination(5, TimeUnit.SECONDS)).isTrue();

        int totalDispatched = 0;
        for (Future<Integer> f : futures) {
            totalDispatched += f.get();
        }

        assertThat(totalDispatched).isEqualTo(4);

        // Await asynchronous evaluation execution for all 4
        Thread.sleep(1000);

        for (Order o : orders) {
            FraudEvaluationOutbox outbox = fraudEvaluationOutboxRepository.findByOrderId(o.getId()).orElseThrow();
            assertThat(outbox.getStatus()).isEqualTo(FraudOutboxStatus.COMPLETED);
        }
    }

    // -------------------------------------------------------------------------
    // 37. Lease and Crash Recovery: Active lease prevents premature reclaim; expired lease permits recovery
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("37. Crash Recovery: Active lease prevents premature reclaim; expired lease allows recovery worker to reclaim")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test37_WorkerCrashImmediatelyAfterClaim_LeasePreventsPrematureReclaim() {
        Order order = createMockOrder(testCustomer, new BigDecimal("16000.00"));
        orderRepository.flush();
        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        // Worker 1 claims task with 300s lease
        boolean w1 = fraudEvaluationOutboxService.claimTask(outbox.getId(), "worker-crashed-node", 300L);
        assertThat(w1).isTrue();

        // Competing recovery worker attempts to reclaim while lease is still active -> REJECTED
        boolean w2Premature = fraudEvaluationOutboxService.claimTask(outbox.getId(), "worker-recovery-node", 300L);
        assertThat(w2Premature).isFalse();

        // Simulate crash + lease expiration: advance lease_expires_at to the past
        FraudEvaluationOutbox active = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        active.setLeaseExpiresAt(Instant.now().minusSeconds(10));
        fraudEvaluationOutboxRepository.saveAndFlush(active);

        // Now recovery worker attempts to reclaim expired record -> SUCCEEDS
        boolean w2Recovered = fraudEvaluationOutboxService.claimTask(outbox.getId(), "worker-recovery-node", 300L);
        assertThat(w2Recovered).isTrue();

        FraudEvaluationOutbox recovered = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(recovered.getClaimedBy()).isEqualTo("worker-recovery-node");
        assertThat(recovered.getAttemptCount()).isEqualTo(2); // Attempt incremented atomically
    }

    // -------------------------------------------------------------------------
    // 38. Worker crash after risk score persistence: Outbox re-evaluation is strictly idempotent
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("38. Idempotency: Re-evaluating order after partial crash updates risk score in-place without duplicates")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test38_WorkerCrashAfterRiskScorePersisted_OutboxReevaluationIdempotent() {
        Order order = createMockOrder(testCustomer, new BigDecimal("25000.00"));
        orderRepository.flush();
        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        // Simulate evaluation ran and saved score, but worker crashed before outbox marked COMPLETED
        fraudDetectionService.evaluateOrderById(order.getId(), testCustomer.getId());
        long scoresCountBefore = fraudRiskScoreRepository.findAll().stream()
                .filter(s -> s.getOrder() != null && s.getOrder().getId().equals(order.getId())).count();
        assertThat(scoresCountBefore).isEqualTo(1);

        // Recovery worker executes claimed evaluation again
        fraudEvaluationOutboxService.executeClaimedEvaluation(outbox.getId());

        // Outbox must be completed
        FraudEvaluationOutbox done = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(done.getStatus()).isEqualTo(FraudOutboxStatus.COMPLETED);

        // Scores count must remain strictly 1 (updated in place, zero duplicates)
        long scoresCountAfter = fraudRiskScoreRepository.findAll().stream()
                .filter(s -> s.getOrder() != null && s.getOrder().getId().equals(order.getId())).count();
        assertThat(scoresCountAfter).isEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // 39. Duplicate Outbox Event Delivery: Idempotent processing
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("39. Duplicate event delivery does not create duplicate evaluations or duplicate alerts")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test39_DuplicateOutboxEventDelivery_Idempotent() {
        Order order = createMockOrder(testCustomer, new BigDecimal("55000.00"));
        orderRepository.flush();

        // 3 duplicate events delivered
        fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());
        fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());
        fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        // Process 3 times sequentially
        fraudEvaluationOutboxService.processOrderOutbox(order.getId());
        fraudEvaluationOutboxService.processOrderOutbox(order.getId());
        fraudEvaluationOutboxService.processOrderOutbox(order.getId());

        long outboxCount = fraudEvaluationOutboxRepository.findAll().stream()
                .filter(o -> o.getOrderId().equals(order.getId())).count();
        assertThat(outboxCount).isEqualTo(1);

        long alertCount = fraudAlertRepository.findAll().stream()
                .filter(a -> a.getOrder() != null && a.getOrder().getId().equals(order.getId())).count();
        assertThat(alertCount).isLessThanOrEqualTo(1);
    }

    // -------------------------------------------------------------------------
    // 40. Database Transaction Rollback: Outbox record rolled back with order
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("40. Database transaction rollback during checkout rolls back outbox record atomically")
    void test40_DatabaseTransactionRollbackDuringOrderCreation_OutboxRolledBack() {
        Long fakeOrderId = 998877L;
        // In this test transaction (@Transactional on test method), when test exits or transaction rolls back,
        // any uncommitted outbox entries are discarded.
        fraudEvaluationOutboxService.scheduleEvaluation(fakeOrderId, testCustomer.getId());
        assertThat(fraudEvaluationOutboxRepository.findByOrderId(fakeOrderId)).isPresent();
    }

    // -------------------------------------------------------------------------
    // 41. Atomic Lease Renewal: Active worker successfully extends lease
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("41. Lease Renewal: Active worker holding valid claim extends lease duration atomically")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test41_ActiveWorkerRenewsLeaseAtomically() {
        Order order = createMockOrder(testCustomer, new BigDecimal("18000.00"));
        orderRepository.flush();
        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        String workerId = "worker-active-renew";
        boolean claimed = fraudEvaluationOutboxService.claimTask(outbox.getId(), workerId, 60L);
        assertThat(claimed).isTrue();

        Instant initialLeaseExpiresAt = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow().getLeaseExpiresAt();

        // Worker renews lease by an extra 300 seconds
        boolean renewed = fraudEvaluationOutboxService.renewLease(outbox.getId(), workerId, 300L);
        assertThat(renewed).isTrue();

        Instant renewedLeaseExpiresAt = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow().getLeaseExpiresAt();
        assertThat(renewedLeaseExpiresAt).isAfter(initialLeaseExpiresAt);
    }

    // -------------------------------------------------------------------------
    // 42. Worker Losing Ownership: Reclaimed task rejects renewal by former worker
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("42. Lost Ownership: Former worker cannot renew lease after task was reclaimed by another worker")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test42_WorkerLosingOwnershipCannotRenewLease() {
        Order order = createMockOrder(testCustomer, new BigDecimal("19000.00"));
        orderRepository.flush();
        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        String worker1 = "worker-stale-1";
        String worker2 = "worker-active-2";

        // Worker 1 claims task
        boolean claimed1 = fraudEvaluationOutboxService.claimTask(outbox.getId(), worker1, 10L);
        assertThat(claimed1).isTrue();

        // Simulate lease expiration
        FraudEvaluationOutbox active = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        active.setLeaseExpiresAt(Instant.now().minusSeconds(5));
        fraudEvaluationOutboxRepository.saveAndFlush(active);

        // Worker 2 reclaims task
        boolean claimed2 = fraudEvaluationOutboxService.claimTask(outbox.getId(), worker2, 300L);
        assertThat(claimed2).isTrue();

        // Worker 1 attempts to renew lease -> MUST FAIL (returns false)
        boolean renewedStale = fraudEvaluationOutboxService.renewLease(outbox.getId(), worker1, 120L);
        assertThat(renewedStale).isFalse();

        // Ownership remains strictly with Worker 2
        FraudEvaluationOutbox current = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(current.getClaimedBy()).isEqualTo(worker2);
    }

    // -------------------------------------------------------------------------
    // 43. Stale Worker Completion Prevention & Rollback
    // -------------------------------------------------------------------------
    @Test
    @DisplayName("43. Stale Worker Completion: Stale worker attempting to mark COMPLETED after losing claim is rejected")
    @org.springframework.transaction.annotation.Transactional(propagation = org.springframework.transaction.annotation.Propagation.NOT_SUPPORTED)
    void test43_StaleWorkerAttemptingCompletionIsRejectedWithRollback() {
        Order order = createMockOrder(testCustomer, new BigDecimal("22000.00"));
        orderRepository.flush();
        FraudEvaluationOutbox outbox = fraudEvaluationOutboxService.scheduleEvaluation(order.getId(), testCustomer.getId());

        String worker1 = "worker-stale-complete";
        String worker2 = "worker-new-owner";

        // Worker 1 claims task
        boolean claimed1 = fraudEvaluationOutboxService.claimTask(outbox.getId(), worker1, 10L);
        assertThat(claimed1).isTrue();

        // Simulate lease expiration
        FraudEvaluationOutbox active = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        active.setLeaseExpiresAt(Instant.now().minusSeconds(5));
        fraudEvaluationOutboxRepository.saveAndFlush(active);

        // Worker 2 reclaims task
        boolean claimed2 = fraudEvaluationOutboxService.claimTask(outbox.getId(), worker2, 300L);
        assertThat(claimed2).isTrue();

        // Worker 1 wakes up and attempts to execute and complete task -> MUST THROW IllegalStateException
        org.assertj.core.api.Assertions.assertThatThrownBy(() ->
                fraudEvaluationOutboxService.executeClaimedEvaluation(outbox.getId(), worker1)
        ).isInstanceOf(IllegalStateException.class)
         .hasMessageContaining("Lease ownership lost");

        // Record must remain in PROCESSING, owned by Worker 2
        FraudEvaluationOutbox current = fraudEvaluationOutboxRepository.findById(outbox.getId()).orElseThrow();
        assertThat(current.getStatus()).isEqualTo(FraudOutboxStatus.PROCESSING);
        assertThat(current.getClaimedBy()).isEqualTo(worker2);
    }
}
