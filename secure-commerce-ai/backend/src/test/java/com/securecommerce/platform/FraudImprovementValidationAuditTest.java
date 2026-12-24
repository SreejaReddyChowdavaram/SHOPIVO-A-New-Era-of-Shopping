package com.securecommerce.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.FraudAlertResponse;
import com.securecommerce.platform.fraud.dto.FraudEvaluationResult;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.CreateInvestigationRequest;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.InvestigationDto;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.UpdateInvestigationStatusRequest;
import com.securecommerce.platform.fraud.dto.FraudResolveAlertRequest;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import com.securecommerce.platform.fraud.entity.FraudDecision;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.service.AdminFraudNetworkService;
import com.securecommerce.platform.fraud.service.FraudDetectionService;
import com.securecommerce.platform.fraud.service.FraudFeatureExtractor;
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
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Reproducible 520-Scenario Fraud Improvement Validation Audit (Isolated H2, ML Disabled).
 * Compares baseline rule-set vs. improved rule-set on identical synthetic scenarios
 * using deterministic seed 20261203L, and verifies Admin alert + investigation workflows.
 */
@SpringBootTest
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "shopivo.fraud.outbox.enabled=false",
        "fraud.ml.inference.enabled=false",
        "fraud.ml.inference.shadow-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:sca_fraud_520;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"
})
@Transactional
public class FraudImprovementValidationAuditTest {

    private static final int ALERT_THRESHOLD = 50;
    private static final long SEED = 20261203L;
    private static final int PER_CATEGORY = 40; // 13 categories * 40 = 520 scenarios

    private static final Set<String> DISPOSABLE_DOMAINS = Set.of(
            "mailinator.com", "tempmail.com", "yopmail.com", "guerrillamail.com", "10minutemail.com"
    );

    @Autowired private FraudDetectionService fraudDetectionService;
    @Autowired private FraudFeatureExtractor featureExtractor;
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

    record EvalRow(
            String id,
            String category,
            String actorScope,
            boolean actualFraud,
            int baselineScore,
            boolean baselineFlagged,
            int improvedScore,
            boolean improvedFlagged,
            String decision
    ) {}

    @Test
    @DisplayName("520-Scenario Deterministic Fraud Rule Validation & Admin Workflow Audit")
    void run520ScenarioValidationAudit() throws Exception {
        Random rng = new Random(SEED);
        String uniq = "s520";
        User admin = createUser("admin_" + uniq + "@shopivo.test", User.Role.ADMIN, Instant.now().minus(120, ChronoUnit.DAYS));
        Category cat = categoryRepository.save(Category.builder()
                .name("Eval Category " + uniq)
                .slug("eval-cat-" + uniq)
                .build());
        User standardSeller = createUser("seller_std_" + uniq + "@shopivo.test", User.Role.SELLER, Instant.now().minus(120, ChronoUnit.DAYS));
        Product stdProduct = createProduct(standardSeller, cat, "Std Product", new BigDecimal("2500.00"));

        List<EvalRow> rows = new ArrayList<>(520);
        int seq = 0;

        // 1. NORMAL_CUSTOMER (40, label=0)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("nc_" + i + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(40 + rng.nextInt(100), ChronoUnit.DAYS));
            createDeliveredPriorOrders(u, stdProduct, 3 + rng.nextInt(4), new BigDecimal("2000.00"));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(1200 + rng.nextInt(2500)));
            rows.add(evalRow("SC-" + seq, "NORMAL_CUSTOMER", "CUSTOMER", false, o, u));
        }

        // 2. HIGH_VALUE_LEGIT_CUSTOMER (40, label=0)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("hvlc_" + i + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(45 + rng.nextInt(120), ChronoUnit.DAYS));
            createDeliveredPriorOrders(u, stdProduct, 4 + rng.nextInt(4), new BigDecimal("18000.00"));
            addLoginEvent(u.getEmail(), "SUCCESS", "203.0.113." + (10 + (i % 40)), "DESKTOP", "Windows", "Chrome", 20);
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(50000 + rng.nextInt(15000)));
            rows.add(evalRow("SC-" + seq, "HIGH_VALUE_LEGIT_CUSTOMER", "CUSTOMER", false, o, u));
        }

        // 3. NORMAL_SELLER_ACTIVITY (40, label=0)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User seller = createUser("nseller_" + i + "@shopivo.test", User.Role.SELLER, Instant.now().minus(90, ChronoUnit.DAYS));
            Product p = createProduct(seller, cat, "SellerProd " + i, new BigDecimal("3000.00"));
            User buyer = createUser("nsbuyer_" + i + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(60, ChronoUnit.DAYS));
            createDeliveredPriorOrders(buyer, p, 3, new BigDecimal("2500.00"));
            Order o = createOrder(buyer, p, new BigDecimal("2800.00"));
            rows.add(evalRow("SC-" + seq, "NORMAL_SELLER_ACTIVITY", "SELLER", false, o, buyer));
        }

        // 4. LEGIT_SHARED_NETWORK (40, label=0 — benign 2-account household NAT/device)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            String hhIp = "192.0.2." + (1 + i);
            User u1 = createUser("hh1_" + i + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(60, ChronoUnit.DAYS));
            User u2 = createUser("hh2_" + i + "@gmail.com", User.Role.CUSTOMER, Instant.now().minus(60, ChronoUnit.DAYS));
            addLoginEvent(u1.getEmail(), "SUCCESS", hhIp, "TABLET", "iPadOS", "Safari", 30);
            addLoginEvent(u2.getEmail(), "SUCCESS", hhIp, "TABLET", "iPadOS", "Safari", 15);
            createDeliveredPriorOrders(u2, stdProduct, 3, new BigDecimal("1800.00"));
            Order o = createOrder(u2, stdProduct, new BigDecimal("1900.00"));
            rows.add(evalRow("SC-" + seq, "LEGIT_SHARED_NETWORK", "CUSTOMER", false, o, u2));
        }

        // 5. DISPOSABLE_EMAIL_LOW_RISK_AMBIGUOUS (40, label=0 — single weak indicator, low amount)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("disp_ok_" + i + "@mailinator.com", User.Role.CUSTOMER, Instant.now().minus(10, ChronoUnit.DAYS));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(400 + rng.nextInt(600)));
            rows.add(evalRow("SC-" + seq, "DISPOSABLE_EMAIL_LOW_RISK_AMBIGUOUS", "CUSTOMER", false, o, u));
        }

        // 6. CUSTOMER_NEW_ACCOUNT_HIGH_VALUE (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("nahv_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(15 + rng.nextInt(60), ChronoUnit.MINUTES));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(50000 + rng.nextInt(20000)));
            rows.add(evalRow("SC-" + seq, "CUSTOMER_NEW_ACCOUNT_HIGH_VALUE", "CUSTOMER", true, o, u));
        }

        // 7. DISPOSABLE_EMAIL_HIGH_VALUE_FRAUD (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("disp_f_" + i + "@mailinator.com", User.Role.CUSTOMER, Instant.now().minus(5, ChronoUnit.DAYS));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(15000 + rng.nextInt(20000)));
            rows.add(evalRow("SC-" + seq, "DISPOSABLE_EMAIL_HIGH_VALUE_FRAUD", "CUSTOMER", true, o, u));
        }

        // 8. PAYMENT_FAILURE_BURST_FRAUD (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("pfb_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(1, ChronoUnit.HOURS));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(12000 + rng.nextInt(8000)));
            addFailedPayments(u, o, 3 + rng.nextInt(3));
            rows.add(evalRow("SC-" + seq, "PAYMENT_FAILURE_BURST_FRAUD", "CUSTOMER", true, o, u));
        }

        // 9. ATO_IP_LOGIN_BURST_FRAUD (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("ato_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(20, ChronoUnit.DAYS));
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.101." + (1 + i), "DESKTOP", "Linux", "Firefox", 45);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.102." + (1 + i), "DESKTOP", "Linux", "Firefox", 30);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.103." + (1 + i), "DESKTOP", "Linux", "Firefox", 15);
            addFailedLogins(u.getEmail(), 5, "198.51.104." + (1 + i));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(6000 + rng.nextInt(6000)));
            rows.add(evalRow("SC-" + seq, "ATO_IP_LOGIN_BURST_FRAUD", "CUSTOMER", true, o, u));
        }

        // 10. SHARED_DEVICE_RING_FRAUD (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            String os = "RingOS-" + i;
            User u1 = createUser("dr1_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(5, ChronoUnit.HOURS));
            User u2 = createUser("dr2_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(4, ChronoUnit.HOURS));
            User u3 = createUser("dr3_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(3, ChronoUnit.HOURS));
            addLoginEvent(u1.getEmail(), "SUCCESS", "203.0.114." + (1 + i), "MOBILE", os, "Chrome", 40);
            addLoginEvent(u2.getEmail(), "SUCCESS", "203.0.114." + (50 + i), "MOBILE", os, "Chrome", 25);
            addLoginEvent(u3.getEmail(), "SUCCESS", "203.0.114." + (100 + i), "MOBILE", os, "Chrome", 10);
            Order o = createOrder(u3, stdProduct, BigDecimal.valueOf(2500 + rng.nextInt(4000)));
            rows.add(evalRow("SC-" + seq, "SHARED_DEVICE_RING_FRAUD", "CUSTOMER", true, o, u3));
        }

        // 11. COORDINATED_SHARED_IP_FRAUD (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            String ringIp = "198.18.0." + (1 + i);
            User u1 = createUser("ipr1_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(6, ChronoUnit.HOURS));
            User u2 = createUser("ipr2_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(5, ChronoUnit.HOURS));
            User u3 = createUser("ipr3_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(4, ChronoUnit.HOURS));
            addLoginEvent(u1.getEmail(), "SUCCESS", ringIp, "DESKTOP", "Win11", "Edge", 35);
            addLoginEvent(u2.getEmail(), "SUCCESS", ringIp, "MOBILE", "Android", "Chrome", 20);
            addLoginEvent(u3.getEmail(), "SUCCESS", ringIp, "DESKTOP", "macOS", "Safari", 10);
            Order o = createOrder(u3, stdProduct, BigDecimal.valueOf(3000 + rng.nextInt(5000)));
            rows.add(evalRow("SC-" + seq, "COORDINATED_SHARED_IP_FRAUD", "CUSTOMER", true, o, u3));
        }

        // 12. SELLER_COLLUSION_SHARED_IP_FRAUD (40, label=1)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            String colIp = "198.19.0." + (1 + i);
            User seller = createUser("cseller_" + i + "@shopivo.test", User.Role.SELLER, Instant.now().minus(2, ChronoUnit.DAYS));
            Product p = createProduct(seller, cat, "ColludeProd " + i, new BigDecimal("3500.00"));
            User buyer = createUser("cbuyer_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(4, ChronoUnit.HOURS));
            addLoginEvent(seller.getEmail(), "SUCCESS", colIp, "DESKTOP", "Win11", "Chrome", 30);
            addLoginEvent(buyer.getEmail(), "SUCCESS", colIp, "MOBILE", "Android", "Chrome", 10);
            Order o = createOrder(buyer, p, new BigDecimal("3500.00"));
            rows.add(evalRow("SC-" + seq, "SELLER_COLLUSION_SHARED_IP_FRAUD", "SELLER", true, o, buyer));
        }

        // 13. MIXED_SUBTLE_FRAUD_AMBIGUOUS (40, label=1 — subtle single weak signal, expected FN honesty)
        for (int i = 0; i < PER_CATEGORY; i++) {
            seq++;
            User u = createUser("subf_" + i + "@shopivo.test", User.Role.CUSTOMER, Instant.now().minus(20, ChronoUnit.DAYS));
            Order o = createOrder(u, stdProduct, BigDecimal.valueOf(4500 + rng.nextInt(3000)));
            addFailedPayments(u, o, 1);
            rows.add(evalRow("SC-" + seq, "MIXED_SUBTLE_FRAUD_AMBIGUOUS", "CUSTOMER", true, o, u));
        }

        // Verify no automatic blocking
        assertThat(rows.stream().noneMatch(r -> "BLOCK".equalsIgnoreCase(r.decision()))).isTrue();

        // Admin Workflow Verification
        Page<FraudAlertResponse> alerts = fraudDetectionService.getAlerts(AlertStatus.OPEN, null, PageRequest.of(0, 50));
        assertThat(alerts.getTotalElements()).isGreaterThanOrEqualTo(10);
        FraudAlertResponse firstAlert = alerts.getContent().get(0);
        assertThat(firstAlert.description()).isNotBlank();
        FraudAlertResponse resolved = fraudDetectionService.resolveAlert(
                firstAlert.id(),
                new FraudResolveAlertRequest(AlertStatus.RESOLVED, "520-scenario audit resolution check", FraudAdjudicationOutcome.CONFIRMED_FRAUD),
                admin
        );
        assertThat(resolved.status()).isEqualTo(AlertStatus.RESOLVED);

        InvestigationDto inv = fraudNetworkService.createInvestigation(
                new CreateInvestigationRequest("Audit 520 Check", "520 validation verification", "USER-108", List.of("USER-108")),
                admin.getEmail()
        );
        InvestigationDto invEsc = fraudNetworkService.updateInvestigationStatus(
                inv.id(), new UpdateInvestigationStatusRequest("ESCALATED"), admin.getEmail()
        );
        assertThat(invEsc.status()).isEqualTo("ESCALATED");

        // Write scenario_results.csv
        Path outDir = Path.of("..", "ml", "reports", "graph_experiments", "fraud_improvement");
        Files.createDirectories(outDir);
        StringBuilder csv = new StringBuilder("id,category,actor_scope,actual_fraud,baseline_score,baseline_flagged,improved_score,improved_flagged,decision\n");
        for (EvalRow r : rows) {
            csv.append(String.join(",",
                    r.id(), r.category(), r.actorScope(),
                    String.valueOf(r.actualFraud()),
                    String.valueOf(r.baselineScore()), String.valueOf(r.baselineFlagged()),
                    String.valueOf(r.improvedScore()), String.valueOf(r.improvedFlagged()),
                    r.decision()
            )).append("\n");
        }
        Files.writeString(outDir.resolve("scenario_results.csv"), csv.toString(), StandardCharsets.UTF_8);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_scenarios", rows.size());
        summary.put("seed", SEED);
        summary.put("baseline", computeMetrics(rows, true));
        summary.put("improved", computeMetrics(rows, false));
        summary.put("scenario_detection_rates", computeCategoryRates(rows));
        summary.put("customer_detection", computeScopeMetrics(rows, "CUSTOMER"));
        summary.put("seller_detection", computeScopeMetrics(rows, "SELLER"));
        summary.put("admin_open_alerts_count", alerts.getTotalElements());
        summary.put("admin_alert_resolved", true);
        summary.put("fraud_network_investigation_escalated", true);
        summary.put("zero_auto_blocks", true);

        System.out.println("FRAUD_IMPROVEMENT_AUDIT_JSON=" + objectMapper.writeValueAsString(summary));
    }

    private EvalRow evalRow(String id, String category, String scope, boolean actualFraud, Order o, User u) {
        FraudFeatures f = featureExtractor.extractFeatures(o, u);
        int baseScore = computeBaselineScore(f);
        FraudEvaluationResult imp = fraudDetectionService.evaluateOrder(o, u);
        return new EvalRow(id, category, scope, actualFraud, baseScore, baseScore >= ALERT_THRESHOLD, imp.riskScore(), imp.riskScore() >= ALERT_THRESHOLD, imp.decision().name());
    }

    private int computeBaselineScore(FraudFeatures f) {
        int s = 0;
        if (f.ordersInLast60Minutes() >= 5) s += 25;
        if (f.ordersInLast10Minutes() >= 4) s += 20;
        if (f.paymentFailuresLast15Minutes() >= 3) s += 30;
        if (f.accountAgeHours() != null && f.accountAgeHours() < 2 && f.currentOrderAmount() != null && f.currentOrderAmount().compareTo(new BigDecimal("10000.00")) >= 0) s += 25;
        if (f.isGeoDataReliable() && f.hasImpossibleTravel()) s += 25;
        if (f.failedLoginsLast24Hours() >= 5) s += 15;
        if (f.currentOrderAmount() != null && f.currentOrderAmount().compareTo(new BigDecimal("50000.00")) >= 0) s += 20;
        if (f.distinctIpsLast2Hours() >= 3) s += 25;
        if (f.customerEmail() != null && f.customerEmail().contains("@")) {
            String dom = f.customerEmail().substring(f.customerEmail().indexOf('@') + 1).toLowerCase().trim();
            if (DISPOSABLE_DOMAINS.contains(dom)) s += 15;
        }
        if (f.historicalOrdersSampleSize() == 0 && f.currentOrderAmount() != null && f.currentOrderAmount().compareTo(new BigDecimal("15000.00")) >= 0) s += 20;
        // Baseline anomaly rules
        if (f.isZScoreAvailable() && f.amountZScore() != null) {
            if (f.amountZScore() >= 3.0) s += 25;
            else if (f.amountZScore() >= 2.0) s += 15;
        } else if (!f.isZScoreAvailable() && f.historicalOrdersSampleSize() >= 2 && f.currentOrderAmount() != null && f.currentOrderAmount().compareTo(new BigDecimal("5000.00")) >= 0 && f.amountDeviationRatio() != null && f.amountDeviationRatio() > 3.0) {
            s += 20;
        }
        if (f.historicalOrdersSampleSize() >= 3 && f.ordersInLast24Hours() >= 5 && (f.ordersInLast24Hours() - f.ordersInLast60Minutes()) >= 2) s += 15;
        return Math.max(0, Math.min(100, s));
    }

    private Map<String, Object> computeMetrics(List<EvalRow> rows, boolean baseline) {
        int tp = 0, fp = 0, tn = 0, fn = 0;
        for (EvalRow r : rows) {
            boolean pred = baseline ? r.baselineFlagged() : r.improvedFlagged();
            if (r.actualFraud() && pred) tp++;
            else if (!r.actualFraud() && pred) fp++;
            else if (!r.actualFraud() && !pred) tn++;
            else fn++;
        }
        double acc = (double) (tp + tn) / rows.size();
        double prec = (tp + fp) > 0 ? (double) tp / (tp + fp) : 0.0;
        double rec = (tp + fn) > 0 ? (double) tp / (tp + fn) : 0.0;
        double f1 = (prec + rec) > 0 ? 2 * prec * rec / (prec + rec) : 0.0;
        double fpr = (fp + tn) > 0 ? (double) fp / (fp + tn) : 0.0;
        double fnr = (fn + tp) > 0 ? (double) fn / (fn + tp) : 0.0;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("TP", tp); m.put("FP", fp); m.put("TN", tn); m.put("FN", fn);
        m.put("accuracy", round4(acc));
        m.put("precision", round4(prec));
        m.put("recall", round4(rec));
        m.put("f1_score", round4(f1));
        m.put("roc_auc", round4(computeRocAuc(rows, baseline)));
        m.put("pr_auc", round4(computePrAuc(rows, baseline)));
        m.put("false_positive_rate", round4(fpr));
        m.put("false_negative_rate", round4(fnr));
        return m;
    }

    private Map<String, Object> computeScopeMetrics(List<EvalRow> rows, String scope) {
        List<EvalRow> sub = rows.stream().filter(r -> scope.equals(r.actorScope())).toList();
        return computeMetrics(sub, false);
    }

    private Map<String, Map<String, Object>> computeCategoryRates(List<EvalRow> rows) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        rows.stream().map(EvalRow::category).distinct().forEach(cat -> {
            List<EvalRow> sub = rows.stream().filter(r -> cat.equals(r.category())).toList();
            long baseFlagged = sub.stream().filter(EvalRow::baselineFlagged).count();
            long impFlagged = sub.stream().filter(EvalRow::improvedFlagged).count();
            Map<String, Object> entry = new LinkedHashMap<>();
            entry.put("count", sub.size());
            entry.put("actual_fraud", sub.get(0).actualFraud());
            entry.put("baseline_flagged", baseFlagged);
            entry.put("improved_flagged", impFlagged);
            entry.put("baseline_flag_rate", round4((double) baseFlagged / sub.size()));
            entry.put("improved_flag_rate", round4((double) impFlagged / sub.size()));
            out.put(cat, entry);
        });
        return out;
    }

    private double computeRocAuc(List<EvalRow> rows, boolean baseline) {
        List<EvalRow> sorted = rows.stream()
                .sorted(Comparator.comparingInt((EvalRow r) -> baseline ? r.baselineScore() : r.improvedScore()).reversed())
                .toList();
        long pos = rows.stream().filter(EvalRow::actualFraud).count();
        long neg = rows.size() - pos;
        if (pos == 0 || neg == 0) return 0.0;
        double tp = 0, fp = 0, prevTp = 0, prevFp = 0, auc = 0;
        int prevScore = Integer.MIN_VALUE;
        for (EvalRow r : sorted) {
            int sc = baseline ? r.baselineScore() : r.improvedScore();
            if (sc != prevScore && prevScore != Integer.MIN_VALUE) {
                auc += (fp - prevFp) * (tp + prevTp) / 2.0;
                prevTp = tp; prevFp = fp;
            }
            if (r.actualFraud()) tp++; else fp++;
            prevScore = sc;
        }
        auc += (fp - prevFp) * (tp + prevTp) / 2.0;
        return auc / (pos * neg);
    }

    private double computePrAuc(List<EvalRow> rows, boolean baseline) {
        List<EvalRow> sorted = rows.stream()
                .sorted(Comparator.comparingInt((EvalRow r) -> baseline ? r.baselineScore() : r.improvedScore()).reversed())
                .toList();
        long totalPos = rows.stream().filter(EvalRow::actualFraud).count();
        if (totalPos == 0) return 0.0;
        double tp = 0, fp = 0, prevRecall = 0, auc = 0;
        for (EvalRow r : sorted) {
            if (r.actualFraud()) tp++; else fp++;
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
                .passwordHash(passwordEncoder.encode("EvalPass123!"))
                .firstName("Eval")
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
                .slug(name.toLowerCase().replaceAll("[^a-z0-9]+", "-") + "-" + UUID.randomUUID().toString().substring(0, 6))
                .description("Synthetic eval product")
                .price(price)
                .stockQuantity(500)
                .status(Product.Status.APPROVED)
                .build());
    }

    private Order createOrder(User customer, Product product, BigDecimal total) {
        Order order = Order.builder()
                .orderReference("EVL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .customer(customer)
                .subtotalAmount(total)
                .totalAmount(total)
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Eval User")
                .shippingPhone("9999999999")
                .shippingLine1("100 Eval St")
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
            o.setCreatedAt(Instant.now().minus(5 + i, ChronoUnit.DAYS));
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
                    .transactionId("evl_fail_" + UUID.randomUUID())
                    .amount(order.getTotalAmount())
                    .build());
        }
    }

    private void addLoginEvent(String email, String result, String ip, String dev, String os, String browser, int minsAgo) {
        userLoginEventRepository.save(UserLoginEvent.builder()
                .userEmail(email)
                .authMethod("LOCAL")
                .loginResult(result)
                .ipAddress(ip)
                .ipVersion("IPv4")
                .country("India")
                .deviceType(dev)
                .operatingSystem(os)
                .browser(browser)
                .loginTimestamp(Instant.now().minus(minsAgo, ChronoUnit.MINUTES))
                .build());
    }

    private void addFailedLogins(String email, int count, String ip) {
        for (int i = 0; i < count; i++) {
            addLoginEvent(email, "FAILED", ip, "DESKTOP", "Linux", "Firefox", 20 - i);
        }
    }
}
