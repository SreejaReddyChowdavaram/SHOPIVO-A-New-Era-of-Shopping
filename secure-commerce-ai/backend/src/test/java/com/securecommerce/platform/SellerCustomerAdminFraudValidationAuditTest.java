package com.securecommerce.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.FraudAlertResponse;
import com.securecommerce.platform.fraud.dto.FraudEvaluationResult;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.CreateInvestigationRequest;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.InvestigationDto;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.UpdateInvestigationStatusRequest;
import com.securecommerce.platform.fraud.dto.FraudResolveAlertRequest;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import com.securecommerce.platform.fraud.entity.FraudAlert;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.service.AdminFraudNetworkService;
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
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Isolated Seller-Customer-Admin Fraud Detection Validation Audit.
 * Evaluates the authoritative rule-based fraud engine + admin alert/investigation workflows
 * across 12 labeled synthetic scenarios (7 positive fraud scenarios, 5 negative legitimate scenarios)
 * on an isolated H2 database with ML scoring disabled.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "shopivo.fraud.outbox.enabled=false",
        "fraud.ml.inference.enabled=false",
        "fraud.ml.inference.shadow-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:sca_fraud_audit;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"
})
@Transactional
public class SellerCustomerAdminFraudValidationAuditTest {

    private static final int ALERT_THRESHOLD = 50;

    @Autowired private FraudDetectionService fraudDetectionService;
    @Autowired private AdminFraudNetworkService fraudNetworkService;
    @Autowired private FraudAlertRepository fraudAlertRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private UserLoginEventRepository userLoginEventRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private ObjectMapper objectMapper;

    record AuditCase(String id, String category, boolean actualFraud, int score, boolean predictedFlagged, String outcomeType, String notes) {}

    @Test
    @DisplayName("Seller-Customer-Admin Fraud Detection Validation Audit (12 Synthetic Scenarios + Admin Dashboard + Metrics)")
    void runFullSellerCustomerAdminValidationAudit() throws Exception {
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        User admin = createUser("audit_admin_" + uniq + "@shopivo.test", User.Role.ADMIN, Instant.now().minus(90, ChronoUnit.DAYS));
        User legitSeller = createUser("audit_seller_ok_" + uniq + "@shopivo.test", User.Role.SELLER, Instant.now().minus(60, ChronoUnit.DAYS));
        User colludingSeller = createUser("audit_seller_bad_" + uniq + "@shopivo.test", User.Role.SELLER, Instant.now().minus(1, ChronoUnit.DAYS));

        Category cat = categoryRepository.save(Category.builder()
                .name("Audit Electronics " + uniq)
                .slug("audit-elec-" + uniq)
                .build());
        Product legitProduct = createProduct(legitSeller, cat, "Legit Laptop " + uniq, new BigDecimal("52000.00"));
        Product colludeProduct = createProduct(colludingSeller, cat, "Collude Item " + uniq, new BigDecimal("3000.00"));

        List<AuditCase> cases = new ArrayList<>();

        // 1. C-FRAUD-01: Customer velocity + payment failure burst (Positive)
        User cf1 = createUser("cf1_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(30, ChronoUnit.MINUTES));
        Order o1 = createOrder(cf1, legitProduct, new BigDecimal("12000.00"));
        addFailedPayments(cf1, o1, 3);
        cases.add(evaluate("C-FRAUD-01", "Customer Payment Failure + New Account", true, fraudDetectionService.evaluateOrder(o1, cf1)));

        // 2. C-FRAUD-02: Disposable email + first-time high-value order (Positive)
        User cf2 = createUser("cf2_" + uniq + "@mailinator.com", User.Role.CUSTOMER, Instant.now().minus(10, ChronoUnit.DAYS));
        Order o2 = createOrder(cf2, legitProduct, new BigDecimal("20000.00"));
        cases.add(evaluate("C-FRAUD-02", "Customer Disposable Email + First-Time High Value", true, fraudDetectionService.evaluateOrder(o2, cf2)));

        // 3. C-FRAUD-03: New account + exceptionally high value (Positive)
        User cf3 = createUser("cf3_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(20, ChronoUnit.MINUTES));
        Order o3 = createOrder(cf3, legitProduct, new BigDecimal("60000.00"));
        cases.add(evaluate("C-FRAUD-03", "Customer New Account + Exceptionally High Value", true, fraudDetectionService.evaluateOrder(o3, cf3)));

        // 4. C-FRAUD-04: IP burst + failed logins + first-time high value (Positive)
        User cf4 = createUser("cf4_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(15, ChronoUnit.DAYS));
        addLoginEvents(cf4.getEmail(), "SUCCESS", List.of("198.51.100.1", "198.51.100.2", "198.51.100.3"), 30);
        addFailedLogins(cf4.getEmail(), 5, "198.51.100.4");
        Order o4 = createOrder(cf4, legitProduct, new BigDecimal("18000.00"));
        cases.add(evaluate("C-FRAUD-04", "Customer IP Burst + Failed Logins", true, fraudDetectionService.evaluateOrder(o4, cf4)));

        // 5. P-FRAUD-01: Suspicious payment failure burst + high-value order (Positive)
        User pf1 = createUser("pf1_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(40, ChronoUnit.DAYS));
        Order o5 = createOrder(pf1, legitProduct, new BigDecimal("55000.00"));
        addFailedPayments(pf1, o5, 4);
        cases.add(evaluate("P-FRAUD-01", "Suspicious Payment Failure Burst", true, fraudDetectionService.evaluateOrder(o5, pf1)));

        // 6. D-FRAUD-01: Multi-account shared device ring (Cross-account normal-sized order — tests rule engine gap / FN)
        User df1 = createUser("df1_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(10, ChronoUnit.DAYS));
        User df2 = createUser("df2_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(10, ChronoUnit.DAYS));
        addLoginEvents(df1.getEmail(), "SUCCESS", List.of("203.0.113.10"), 20);
        addLoginEvents(df2.getEmail(), "SUCCESS", List.of("203.0.113.11"), 15);
        Order o6 = createOrder(df2, colludeProduct, new BigDecimal("2500.00"));
        cases.add(evaluate("D-FRAUD-01", "Multi-Account Shared Device (Cross-Account)", true, fraudDetectionService.evaluateOrder(o6, df2)));

        // 7. S-FRAUD-01: Multi-account shared IP + colluding seller activity (Cross-account — tests rule engine gap / FN)
        User sf1 = createUser("sf1_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(10, ChronoUnit.DAYS));
        User sf2 = createUser("sf2_" + uniq + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(10, ChronoUnit.DAYS));
        addLoginEvents(sf1.getEmail(), "SUCCESS", List.of("198.51.100.77"), 25);
        addLoginEvents(sf2.getEmail(), "SUCCESS", List.of("198.51.100.77"), 10);
        Order o7 = createOrder(sf2, colludeProduct, new BigDecimal("3000.00"));
        cases.add(evaluate("S-FRAUD-01", "Shared IP + Colluding Seller Activity", true, fraudDetectionService.evaluateOrder(o7, sf2)));

        // 8. C-LEGIT-01: Normal returning customer low-value order (Negative)
        User cl1 = createUser("cl1_" + uniq + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(45, ChronoUnit.DAYS));
        createDeliveredPriorOrders(cl1, legitProduct, 3, new BigDecimal("1500.00"));
        Order o8 = createOrder(cl1, legitProduct, new BigDecimal("1800.00"));
        cases.add(evaluate("C-LEGIT-01", "Normal Returning Customer Low Value", false, fraudDetectionService.evaluateOrder(o8, cl1)));

        // 9. C-LEGIT-02: Normal returning customer moderate order (Negative)
        User cl2 = createUser("cl2_" + uniq + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(60, ChronoUnit.DAYS));
        createDeliveredPriorOrders(cl2, legitProduct, 5, new BigDecimal("3500.00"));
        Order o9 = createOrder(cl2, legitProduct, new BigDecimal("4500.00"));
        cases.add(evaluate("C-LEGIT-02", "Normal Returning Customer Moderate Value", false, fraudDetectionService.evaluateOrder(o9, cl2)));

        // 10. C-LEGIT-03: Normal new customer small order (Negative)
        User cl3 = createUser("cl3_" + uniq + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(40, ChronoUnit.MINUTES));
        Order o10 = createOrder(cl3, colludeProduct, new BigDecimal("950.00"));
        cases.add(evaluate("C-LEGIT-03", "Normal New Customer Small Order", false, fraudDetectionService.evaluateOrder(o10, cl3)));

        // 11. C-LEGIT-04: Normal returning customer legitimate high-value purchase (Negative — tests FP boundary)
        User cl4 = createUser("cl4_" + uniq + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(90, ChronoUnit.DAYS));
        createDeliveredPriorOrders(cl4, legitProduct, 6, new BigDecimal("18000.00"));
        Order o11 = createOrder(cl4, legitProduct, new BigDecimal("52000.00"));
        cases.add(evaluate("C-LEGIT-04", "Normal Returning Customer High Value", false, fraudDetectionService.evaluateOrder(o11, cl4)));

        // 12. S-LEGIT-01: Normal seller fulfilling legitimate customer order (Negative)
        User cl5 = createUser("cl5_" + uniq + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(50, ChronoUnit.DAYS));
        createDeliveredPriorOrders(cl5, legitProduct, 2, new BigDecimal("2000.00"));
        Order o12 = createOrder(cl5, legitProduct, new BigDecimal("2200.00"));
        cases.add(evaluate("S-LEGIT-01", "Normal Seller Legitimate Order", false, fraudDetectionService.evaluateOrder(o12, cl5)));

        // Verify Admin Investigation Dashboard surfacing & alert resolution
        Page<FraudAlertResponse> openAlerts = fraudDetectionService.getAlerts(AlertStatus.OPEN, null, PageRequest.of(0, 50));
        assertThat(openAlerts.getTotalElements()).isGreaterThanOrEqualTo(1);
        Long sampleAlertId = openAlerts.getContent().get(0).id();
        FraudAlertResponse resolved = fraudDetectionService.resolveAlert(
                sampleAlertId,
                new FraudResolveAlertRequest(AlertStatus.RESOLVED, "Verified during validation audit", FraudAdjudicationOutcome.CONFIRMED_FRAUD),
                admin
        );
        assertThat(resolved.status()).isEqualTo(AlertStatus.RESOLVED);

        // Verify Fraud Network Investigation status workflow
        InvestigationDto inv = fraudNetworkService.createInvestigation(
                new CreateInvestigationRequest("Audit Shared-Device Check", "Audit synthetic cluster", "USER-108", List.of("USER-108")),
                admin.getEmail()
        );
        InvestigationDto updatedInv = fraudNetworkService.updateInvestigationStatus(
                inv.id(),
                new UpdateInvestigationStatusRequest("ESCALATED"),
                admin.getEmail()
        );
        assertThat(updatedInv.status()).isEqualTo("ESCALATED");

        // Compute confusion matrix & metrics
        int tp = 0, fp = 0, tn = 0, fn = 0;
        for (AuditCase c : cases) {
            if (c.actualFraud() && c.predictedFlagged()) tp++;
            else if (!c.actualFraud() && c.predictedFlagged()) fp++;
            else if (!c.actualFraud() && !c.predictedFlagged()) tn++;
            else fn++;
        }

        int total = cases.size();
        double accuracy = (double) (tp + tn) / total;
        double precision = (tp + fp) > 0 ? (double) tp / (tp + fp) : 0.0;
        double recall = (tp + fn) > 0 ? (double) tp / (tp + fn) : 0.0;
        double f1 = (precision + recall) > 0 ? 2 * precision * recall / (precision + recall) : 0.0;
        double fpr = (fp + tn) > 0 ? (double) fp / (fp + tn) : 0.0;
        double fnr = (fn + tp) > 0 ? (double) fn / (fn + tp) : 0.0;
        double rocAuc = computeRocAuc(cases);
        double prAuc = computePrAuc(cases);

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("total_scenarios", total);
        report.put("alert_threshold", ALERT_THRESHOLD);
        report.put("confusion_matrix", Map.of("TP", tp, "FP", fp, "TN", tn, "FN", fn));
        report.put("accuracy", round4(accuracy));
        report.put("precision", round4(precision));
        report.put("recall", round4(recall));
        report.put("f1_score", round4(f1));
        report.put("roc_auc", round4(rocAuc));
        report.put("pr_auc", round4(prAuc));
        report.put("false_positive_rate", round4(fpr));
        report.put("false_negative_rate", round4(fnr));
        report.put("admin_alerts_surfaced", openAlerts.getTotalElements());
        report.put("admin_alert_resolution_verified", true);
        report.put("fraud_network_investigation_status_verified", true);
        report.put("scenarios", cases);

        System.out.println("FRAUD_VALIDATION_AUDIT_JSON=" + objectMapper.writeValueAsString(report));
    }

    private AuditCase evaluate(String id, String category, boolean actualFraud, FraudEvaluationResult res) {
        boolean flagged = res.riskScore() >= ALERT_THRESHOLD;
        String outcome = actualFraud ? (flagged ? "TP" : "FN") : (flagged ? "FP" : "TN");
        return new AuditCase(id, category, actualFraud, res.riskScore(), flagged, outcome, res.decision().name());
    }

    private double computeRocAuc(List<AuditCase> cases) {
        List<AuditCase> sorted = cases.stream()
                .sorted(Comparator.comparingInt(AuditCase::score).reversed())
                .toList();
        long pos = cases.stream().filter(AuditCase::actualFraud).count();
        long neg = cases.size() - pos;
        if (pos == 0 || neg == 0) return 0.0;

        double tp = 0, fp = 0, prevTp = 0, prevFp = 0, auc = 0;
        int prevScore = Integer.MIN_VALUE;
        for (AuditCase c : sorted) {
            if (c.score() != prevScore && prevScore != Integer.MIN_VALUE) {
                auc += (fp - prevFp) * (tp + prevTp) / 2.0;
                prevTp = tp;
                prevFp = fp;
            }
            if (c.actualFraud()) tp++; else fp++;
            prevScore = c.score();
        }
        auc += (fp - prevFp) * (tp + prevTp) / 2.0;
        return auc / (pos * neg);
    }

    private double computePrAuc(List<AuditCase> cases) {
        List<AuditCase> sorted = cases.stream()
                .sorted(Comparator.comparingInt(AuditCase::score).reversed())
                .toList();
        long totalPos = cases.stream().filter(AuditCase::actualFraud).count();
        if (totalPos == 0) return 0.0;

        double tp = 0, fp = 0, prevRecall = 0, auc = 0;
        for (AuditCase c : sorted) {
            if (c.actualFraud()) tp++; else fp++;
            double recall = tp / totalPos;
            double precision = tp / (tp + fp);
            auc += (recall - prevRecall) * precision;
            prevRecall = recall;
        }
        return auc;
    }

    private double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }

    private User createUser(String email, User.Role role, Instant createdAt) {
        User u = userRepository.save(User.builder()
                .email(email)
                .passwordHash(passwordEncoder.encode("AuditPass123!"))
                .firstName("Audit")
                .lastName(role.name())
                .role(role)
                .enabled(true)
                .build());
        u.setCreatedAt(createdAt);
        return userRepository.save(u);
    }

    private Product createProduct(User seller, Category cat, String name, BigDecimal price) {
        return productRepository.save(Product.builder()
                .seller(seller)
                .category(cat)
                .name(name)
                .slug(name.toLowerCase().replaceAll("[^a-z0-9]+", "-") + "-" + UUID.randomUUID().toString().substring(0, 4))
                .description("Synthetic audit product")
                .price(price)
                .stockQuantity(100)
                .status(Product.Status.APPROVED)
                .build());
    }

    private Order createOrder(User customer, Product product, BigDecimal total) {
        Order order = Order.builder()
                .orderReference("AUD-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .customer(customer)
                .subtotalAmount(total)
                .totalAmount(total)
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Audit User")
                .shippingPhone("9999999999")
                .shippingLine1("100 Audit Street")
                .shippingCity("Bengaluru")
                .shippingState("KA")
                .shippingPostalCode("560001")
                .shippingCountry("India")
                .build();
        order.getItems().add(OrderItem.builder()
                .order(order)
                .product(product)
                .seller(product.getSeller())
                .priceSnapshot(total)
                .productNameSnapshot(product.getName())
                .quantity(1)
                .lineTotal(total)
                .build());
        return orderRepository.save(order);
    }

    private void createDeliveredPriorOrders(User customer, Product product, int count, BigDecimal amount) {
        for (int i = 0; i < count; i++) {
            Order o = createOrder(customer, product, amount);
            o.setStatus(OrderStatus.DELIVERED);
            orderRepository.save(o);
        }
    }

    private void addFailedPayments(User customer, Order order, int count) {
        for (int i = 0; i < count; i++) {
            paymentRepository.save(Payment.builder()
                    .order(order)
                    .customer(customer)
                    .paymentMethod(PaymentMethod.CARD)
                    .paymentStatus(PaymentStatus.FAILED)
                    .transactionId("aud_fail_" + UUID.randomUUID())
                    .amount(order.getTotalAmount())
                    .build());
        }
    }

    private void addLoginEvents(String email, String result, List<String> ips, int minsAgo) {
        for (int i = 0; i < ips.size(); i++) {
            userLoginEventRepository.save(UserLoginEvent.builder()
                    .userEmail(email)
                    .authMethod("LOCAL")
                    .loginResult(result)
                    .ipAddress(ips.get(i))
                    .ipVersion("IPv4")
                    .country("India")
                    .loginTimestamp(Instant.now().minus(minsAgo - i, ChronoUnit.MINUTES))
                    .build());
        }
    }

    private void addFailedLogins(String email, int count, String ip) {
        for (int i = 0; i < count; i++) {
            userLoginEventRepository.save(UserLoginEvent.builder()
                    .userEmail(email)
                    .authMethod("LOCAL")
                    .loginResult("FAILURE")
                    .ipAddress(ip)
                    .ipVersion("IPv4")
                    .country("India")
                    .loginTimestamp(Instant.now().minus(20 - i, ChronoUnit.MINUTES))
                    .build());
        }
    }
}
