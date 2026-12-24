package com.securecommerce.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.FraudEvaluationResult;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAlert;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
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
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.*;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.authentication;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Phase 4-7: 1,040-Scenario Adversarial Fraud Validation, Live Evidence Projection & RBAC Audit.
 * Isolated H2 database, ML/Shadow/Canary/Hybrid disabled, rule-based engine authoritative.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "shopivo.fraud.outbox.enabled=false",
        "fraud.ml.inference.enabled=false",
        "fraud.ml.inference.shadow-enabled=false",
        "spring.datasource.url=jdbc:h2:mem:sca_adv_1040;DB_CLOSE_DELAY=-1;MODE=PostgreSQL"
})
@Transactional
public class LiveFraudEvidenceAndAdversarialValidationTest {

    private static final int ALERT_THRESHOLD = 50;
    private static final long ADV_SEED = 77777L;
    private static final int PER_CAT = 52; // 20 categories * 52 = 1,040 scenarios

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudDetectionService fraudDetectionService;
    @Autowired private FraudFeatureExtractor featureExtractor;
    @Autowired private FraudAlertRepository fraudAlertRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private UserLoginEventRepository userLoginEventRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JdbcTemplate jdbcTemplate;
    @Autowired private EntityManager entityManager;
    @Autowired private ObjectMapper objectMapper;

    record AdvRow(
            String id,
            String category,
            String generalizationType,
            String actorScope,
            boolean actualFraud,
            int score,
            boolean flagged,
            String decision,
            double extractMs,
            double evalMs
    ) {}

    @Test
    @DisplayName("1,040 Adversarial Scenarios + Live Fraud Evidence Projection + RBAC Security Audit")
    void runAdversarialAndLiveEvidenceAudit() throws Exception {
        Random rng = new Random(ADV_SEED);
        User admin = createUserWithAge("adv_admin@shopivo.test", User.Role.ADMIN, 200, ChronoUnit.DAYS);
        User customerUser = createUserWithAge("adv_cust_rbac@shopivo.test", User.Role.CUSTOMER, 50, ChronoUnit.DAYS);
        User sellerUser = createUserWithAge("adv_sell_rbac@shopivo.test", User.Role.SELLER, 50, ChronoUnit.DAYS);

        Category cat = categoryRepository.saveAndFlush(Category.builder()
                .name("Adv Validation Category")
                .slug("adv-val-cat")
                .build());

        List<AdvRow> rows = new ArrayList<>(1040);
        int seq = 0;

        // --- GROUP A: PREVIOUSLY UNTESTED FRAUD BEHAVIOURS (7 * 52 = 364 positive) ---
        // 1. ADV_ATO_LOW_VALUE
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv1_" + i, cat);
            User u = createUserWithAge("adv1_u_" + i + "@gmail.com", User.Role.CUSTOMER, 60, ChronoUnit.DAYS);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.10." + (1 + i % 200), "India", "DESKTOP", "Win", "Chrome", 30);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.11." + (1 + i % 200), "India", "DESKTOP", "Win", "Chrome", 15);
            addFailedLogins(u.getEmail(), 5, "198.51.12." + (1 + i % 200));
            Order o = createOrder(u, p, BigDecimal.valueOf(800 + rng.nextInt(1200)));
            rows.add(eval("ADV-" + seq, "ADV_ATO_LOW_VALUE", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 2. ADV_LOW_AND_SLOW_FRAUD
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv2_" + i, cat);
            User u = createUserWithAge("adv2_u_" + i + "@gmail.com", User.Role.CUSTOMER, 90, ChronoUnit.DAYS);
            createPriorOrders(u, p, 3, new BigDecimal("2000.00"), 10);
            Order o = createOrder(u, p, BigDecimal.valueOf(1800 + rng.nextInt(1000)));
            addFailedPayments(u, o, 1, 2);
            rows.add(eval("ADV-" + seq, "ADV_LOW_AND_SLOW_FRAUD", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 3. ADV_IP_ROTATION_EVASION (2 distinct IPs < 3 threshold, 2 failed logins < 5 threshold)
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv3_" + i, cat);
            User u = createUserWithAge("adv3_u_" + i + "@gmail.com", User.Role.CUSTOMER, 30, ChronoUnit.DAYS);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.20." + (1 + i % 200), "India", "DESKTOP", "Linux", "Firefox", 40);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.21." + (1 + i % 200), "India", "DESKTOP", "Linux", "Firefox", 10);
            addFailedLogins(u.getEmail(), 2, "198.51.22." + (1 + i % 200));
            Order o = createOrder(u, p, BigDecimal.valueOf(7000 + rng.nextInt(4000)));
            rows.add(eval("ADV-" + seq, "ADV_IP_ROTATION_EVASION", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 4. ADV_DEVICE_ROTATION_EVASION
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv4_" + i, cat);
            User u = createUserWithAge("adv4_u_" + i + "@gmail.com", User.Role.CUSTOMER, 45, ChronoUnit.DAYS);
            addLoginEvent(u.getEmail(), "SUCCESS", "203.0.113." + (1 + i % 200), "India", "MOBILE", "RotOS-" + i, "RotBr-" + i, 10);
            Order o = createOrder(u, p, BigDecimal.valueOf(4000 + rng.nextInt(4000)));
            rows.add(eval("ADV-" + seq, "ADV_DEVICE_ROTATION_EVASION", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 5. ADV_MULTI_PAYMENT_SPACED_DAYS (2 failed payments spaced 48h apart, below 15m burst)
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv5_" + i, cat);
            User u = createUserWithAge("adv5_u_" + i + "@gmail.com", User.Role.CUSTOMER, 40, ChronoUnit.DAYS);
            Order o = createOrder(u, p, BigDecimal.valueOf(5000 + rng.nextInt(5000)));
            addFailedPayments(u, o, 2, 48 * 60);
            rows.add(eval("ADV-" + seq, "ADV_MULTI_PAYMENT_SPACED_DAYS", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 6. ADV_SELLER_MULTI_COLLUSION_DIFF_IP
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            User seller = createUserWithAge("adv6_s_" + i + "@shopivo.test", User.Role.SELLER, 40, ChronoUnit.DAYS);
            Product p = createProduct(seller, cat, "Adv6Prod " + i, new BigDecimal("3500.00"));
            User buyer = createUserWithAge("adv6_b_" + i + "@gmail.com", User.Role.CUSTOMER, 45, ChronoUnit.DAYS);
            addLoginEvent(seller.getEmail(), "SUCCESS", "198.18.50." + (1 + i % 200), "India", "DESKTOP", "Win", "Chrome", 30);
            addLoginEvent(buyer.getEmail(), "SUCCESS", "198.18.60." + (1 + i % 200), "India", "MOBILE", "Android", "Chrome", 10);
            Order o = createOrder(buyer, p, new BigDecimal("3500.00"));
            rows.add(eval("ADV-" + seq, "ADV_SELLER_MULTI_COLLUSION_DIFF_IP", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "SELLER", true, o, buyer));
            flushPeriodically(seq);
        }

        // 7. ADV_SELLER_REFUND_FAILURE_MIX (2 failures < 4 threshold)
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            User seller = createUserWithAge("adv7_s_" + i + "@shopivo.test", User.Role.SELLER, 20, ChronoUnit.DAYS);
            Product p = createProduct(seller, cat, "Adv7Prod " + i, new BigDecimal("3200.00"));
            User buyer = createUserWithAge("adv7_b_" + i + "@gmail.com", User.Role.CUSTOMER, 35, ChronoUnit.DAYS);
            Order o = createOrder(buyer, p, new BigDecimal("3200.00"));
            addFailedPayments(buyer, o, 2, 5);
            rows.add(eval("ADV-" + seq, "ADV_SELLER_REFUND_FAILURE_MIX", "PREVIOUSLY_UNTESTED_BEHAVIOUR", "SELLER", true, o, buyer));
            flushPeriodically(seq);
        }

        // --- GROUP B: NEW COMBINATIONS OF KNOWN SIGNALS (4 * 52 = 208 positive) ---
        // 8. ADV_COMBO_DISPOSABLE_AND_2FAILS
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv8_" + i, cat);
            User u = createUserWithAge("adv8_u_" + i + "@yopmail.com", User.Role.CUSTOMER, 12, ChronoUnit.HOURS);
            Order o = createOrder(u, p, BigDecimal.valueOf(15000 + rng.nextInt(10000)));
            addFailedPayments(u, o, 2, 5);
            rows.add(eval("ADV-" + seq, "ADV_COMBO_DISPOSABLE_AND_2FAILS", "NEW_SIGNAL_COMBINATION", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 9. ADV_COMBO_SHARED_IP_MIXED_DOMAINS
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv9_" + i, cat);
            String ip = "198.18.90." + (1 + i % 200);
            User u1 = createUserWithAge("adv9_1_" + i + "@gmail.com", User.Role.CUSTOMER, 5, ChronoUnit.HOURS);
            User u2 = createUserWithAge("adv9_2_" + i + "@yahoo.com", User.Role.CUSTOMER, 4, ChronoUnit.HOURS);
            User u3 = createUserWithAge("adv9_3_" + i + "@outlook.com", User.Role.CUSTOMER, 3, ChronoUnit.HOURS);
            addLoginEvent(u1.getEmail(), "SUCCESS", ip, "India", "DESKTOP", "Win", "Edge", 30);
            addLoginEvent(u2.getEmail(), "SUCCESS", ip, "India", "MOBILE", "Android", "Chrome", 20);
            addLoginEvent(u3.getEmail(), "SUCCESS", ip, "India", "DESKTOP", "macOS", "Safari", 10);
            Order o = createOrder(u3, p, BigDecimal.valueOf(3000 + rng.nextInt(4000)));
            rows.add(eval("ADV-" + seq, "ADV_COMBO_SHARED_IP_MIXED_DOMAINS", "NEW_SIGNAL_COMBINATION", "CUSTOMER", true, o, u3));
            flushPeriodically(seq);
        }

        // 10. ADV_COMBO_SELLER_SHARED_IP_CLEAN_BUYER
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            String ip = "198.19.95." + (1 + i % 200);
            User seller = createUserWithAge("adv10_s_" + i + "@shopivo.test", User.Role.SELLER, 10, ChronoUnit.DAYS);
            Product p = createProduct(seller, cat, "Adv10Prod " + i, new BigDecimal("2900.00"));
            User buyer = createUserWithAge("adv10_b_" + i + "@gmail.com", User.Role.CUSTOMER, 60, ChronoUnit.DAYS);
            addLoginEvent(seller.getEmail(), "SUCCESS", ip, "India", "DESKTOP", "Win", "Chrome", 25);
            addLoginEvent(buyer.getEmail(), "SUCCESS", ip, "India", "DESKTOP", "Win", "Chrome", 10);
            Order o = createOrder(buyer, p, new BigDecimal("2900.00"));
            rows.add(eval("ADV-" + seq, "ADV_COMBO_SELLER_SHARED_IP_CLEAN_BUYER", "NEW_SIGNAL_COMBINATION", "SELLER", true, o, buyer));
            flushPeriodically(seq);
        }

        // 11. ADV_COMBO_AGED_ACCOUNT_ATO
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv11_" + i, cat);
            User u = createUserWithAge("adv11_u_" + i + "@gmail.com", User.Role.CUSTOMER, 90, ChronoUnit.DAYS);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.81." + (1 + i % 200), "India", "DESKTOP", "Linux", "Firefox", 45);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.82." + (1 + i % 200), "India", "DESKTOP", "Linux", "Firefox", 30);
            addLoginEvent(u.getEmail(), "SUCCESS", "198.51.83." + (1 + i % 200), "India", "DESKTOP", "Linux", "Firefox", 15);
            addFailedLogins(u.getEmail(), 5, "198.51.84." + (1 + i % 200));
            Order o = createOrder(u, p, BigDecimal.valueOf(10000 + rng.nextInt(5000)));
            rows.add(eval("ADV-" + seq, "ADV_COMBO_AGED_ACCOUNT_ATO", "NEW_SIGNAL_COMBINATION", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // --- GROUP C: NEW RANDOM EXAMPLES FROM KNOWN TEMPLATES (3 * 52 = 156 positive) ---
        // 12. ADV_KNOWN_NEW_ACCOUNT_HIGH_VALUE
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv12_" + i, cat);
            User u = createUserWithAge("adv12_u_" + i + "@shopivo.test", User.Role.CUSTOMER, 30, ChronoUnit.MINUTES);
            Order o = createOrder(u, p, BigDecimal.valueOf(50000 + rng.nextInt(40000)));
            rows.add(eval("ADV-" + seq, "ADV_KNOWN_NEW_ACCOUNT_HIGH_VALUE", "KNOWN_TEMPLATE_RANDOM", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 13. ADV_KNOWN_PAYMENT_FAILURE_BURST
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv13_" + i, cat);
            User u = createUserWithAge("adv13_u_" + i + "@shopivo.test", User.Role.CUSTOMER, 45, ChronoUnit.MINUTES);
            Order o = createOrder(u, p, BigDecimal.valueOf(11000 + rng.nextInt(7000)));
            addFailedPayments(u, o, 3 + rng.nextInt(3), 5);
            rows.add(eval("ADV-" + seq, "ADV_KNOWN_PAYMENT_FAILURE_BURST", "KNOWN_TEMPLATE_RANDOM", "CUSTOMER", true, o, u));
            flushPeriodically(seq);
        }

        // 14. ADV_KNOWN_SHARED_DEVICE_RING
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv14_" + i, cat);
            String os = "AdvRingOS-" + i;
            User u1 = createUserWithAge("adv14_1_" + i + "@shopivo.test", User.Role.CUSTOMER, 5, ChronoUnit.HOURS);
            User u2 = createUserWithAge("adv14_2_" + i + "@shopivo.test", User.Role.CUSTOMER, 4, ChronoUnit.HOURS);
            User u3 = createUserWithAge("adv14_3_" + i + "@shopivo.test", User.Role.CUSTOMER, 3, ChronoUnit.HOURS);
            addLoginEvent(u1.getEmail(), "SUCCESS", "203.0.131." + (1 + i % 200), "India", "MOBILE", os, "Chrome", 30);
            addLoginEvent(u2.getEmail(), "SUCCESS", "203.0.132." + (1 + i % 200), "India", "MOBILE", os, "Chrome", 20);
            addLoginEvent(u3.getEmail(), "SUCCESS", "203.0.133." + (1 + i % 200), "India", "MOBILE", os, "Chrome", 10);
            Order o = createOrder(u3, p, BigDecimal.valueOf(3000 + rng.nextInt(4000)));
            rows.add(eval("ADV-" + seq, "ADV_KNOWN_SHARED_DEVICE_RING", "KNOWN_TEMPLATE_RANDOM", "CUSTOMER", true, o, u3));
            flushPeriodically(seq);
        }

        // --- GROUP D: LEGITIMATE BEHAVIOUR (6 * 52 = 312 negative) ---
        // 15. ADV_LEGIT_FAMILY_SHARED_DEVICE
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv15_" + i, cat);
            String os = "AdvFamOS-" + i;
            User u1 = createUserWithAge("adv15_1_" + i + "@gmail.com", User.Role.CUSTOMER, 100, ChronoUnit.DAYS);
            User u2 = createUserWithAge("adv15_2_" + i + "@gmail.com", User.Role.CUSTOMER, 100, ChronoUnit.DAYS);
            addLoginEvent(u1.getEmail(), "SUCCESS", "192.0.2." + (1 + i % 200), "India", "TABLET", os, "Safari", 40);
            addLoginEvent(u2.getEmail(), "SUCCESS", "192.0.2." + (1 + i % 200), "India", "TABLET", os, "Safari", 15);
            createPriorOrders(u2, p, 3, new BigDecimal("1800.00"), 5);
            Order o = createOrder(u2, p, new BigDecimal("1900.00"));
            rows.add(eval("ADV-" + seq, "ADV_LEGIT_FAMILY_SHARED_DEVICE", "LEGITIMATE_CONTROL", "CUSTOMER", false, o, u2));
            flushPeriodically(seq);
        }

        // 16. ADV_LEGIT_HOSTEL_SHARED_IP
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv16_" + i, cat);
            String ip = "198.51.200." + (1 + i % 200);
            User target = null;
            for (int m = 0; m < 4; m++) {
                User r = createUserWithAge("adv16_" + i + "_" + m + "@gmail.com", User.Role.CUSTOMER, 80, ChronoUnit.DAYS);
                addLoginEvent(r.getEmail(), "SUCCESS", ip, "India", "MOBILE", "HosOS-" + m, "Chrome", 15 + m);
                target = r;
            }
            createPriorOrders(target, p, 3, new BigDecimal("1500.00"), 5);
            Order o = createOrder(target, p, new BigDecimal("1400.00"));
            rows.add(eval("ADV-" + seq, "ADV_LEGIT_HOSTEL_SHARED_IP", "LEGITIMATE_CONTROL", "CUSTOMER", false, o, target));
            flushPeriodically(seq);
        }

        // 17. ADV_LEGIT_COLLEGE_WIFI
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv17_" + i, cat);
            String ip = "198.51.210." + (1 + i % 200);
            User target = null;
            for (int m = 0; m < 5; m++) {
                User r = createUserWithAge("adv17_" + i + "_" + m + "@gmail.com", User.Role.CUSTOMER, 120, ChronoUnit.DAYS);
                addLoginEvent(r.getEmail(), "SUCCESS", ip, "India", "DESKTOP", "ColOS-" + m, "Edge", 12 + m);
                target = r;
            }
            createPriorOrders(target, p, 3, new BigDecimal("1200.00"), 5);
            Order o = createOrder(target, p, new BigDecimal("1100.00"));
            rows.add(eval("ADV-" + seq, "ADV_LEGIT_COLLEGE_WIFI", "LEGITIMATE_CONTROL", "CUSTOMER", false, o, target));
            flushPeriodically(seq);
        }

        // 18. ADV_LEGIT_POPULAR_SELLER_NEW_BUYERS
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            User seller = createUserWithAge("adv18_s_" + i + "@shopivo.test", User.Role.SELLER, 180, ChronoUnit.DAYS);
            Product p = createProduct(seller, cat, "Adv18Prod " + i, new BigDecimal("2000.00"));
            User b1 = createUserWithAge("adv18_b1_" + i + "@gmail.com", User.Role.CUSTOMER, 8, ChronoUnit.HOURS);
            User b2 = createUserWithAge("adv18_b2_" + i + "@gmail.com", User.Role.CUSTOMER, 6, ChronoUnit.HOURS);
            User b3 = createUserWithAge("adv18_b3_" + i + "@gmail.com", User.Role.CUSTOMER, 4, ChronoUnit.HOURS);
            createOrder(b1, p, new BigDecimal("2000.00"));
            createOrder(b2, p, new BigDecimal("2000.00"));
            Order o3 = createOrder(b3, p, new BigDecimal("2000.00"));
            rows.add(eval("ADV-" + seq, "ADV_LEGIT_POPULAR_SELLER_NEW_BUYERS", "LEGITIMATE_CONTROL", "SELLER", false, o3, b3));
            flushPeriodically(seq);
        }

        // 19. ADV_LEGIT_EXPENSIVE_ESTABLISHED
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv19_" + i, cat);
            User u = createUserWithAge("adv19_u_" + i + "@gmail.com", User.Role.CUSTOMER, 150, ChronoUnit.DAYS);
            createPriorOrders(u, p, 4, new BigDecimal("22000.00"), 5);
            addLoginEvent(u.getEmail(), "SUCCESS", "203.0.150." + (1 + i % 200), "India", "DESKTOP", "Windows", "Chrome", 20);
            Order o = createOrder(u, p, BigDecimal.valueOf(55000 + rng.nextInt(40000)));
            rows.add(eval("ADV-" + seq, "ADV_LEGIT_EXPENSIVE_ESTABLISHED", "LEGITIMATE_CONTROL", "CUSTOMER", false, o, u));
            flushPeriodically(seq);
        }

        // 20. ADV_LEGIT_TRAVEL_DEVICE_OUTAGE (legit >120m travel + device change + 1 outage payment fail)
        for (int i = 0; i < PER_CAT; i++) {
            seq++;
            Product p = createCleanProduct("adv20_" + i, cat);
            User u = createUserWithAge("adv20_u_" + i + "@gmail.com", User.Role.CUSTOMER, 120, ChronoUnit.DAYS);
            createPriorOrders(u, p, 4, new BigDecimal("3000.00"), 5);
            addLoginEvent(u.getEmail(), "SUCCESS", "203.0.160." + (1 + i % 200), "India", "DESKTOP", "Windows", "Chrome", 600);
            addLoginEvent(u.getEmail(), "SUCCESS", "203.0.161." + (1 + i % 200), "Singapore", "MOBILE", "iOS", "Safari", 20);
            Order o = createOrder(u, p, new BigDecimal("3200.00"));
            addFailedPayments(u, o, 1, 5);
            rows.add(eval("ADV-" + seq, "ADV_LEGIT_TRAVEL_DEVICE_OUTAGE", "LEGITIMATE_CONTROL", "CUSTOMER", false, o, u));
            flushPeriodically(seq);
        }

        assertThat(rows).hasSize(1040);
        assertThat(rows.stream().noneMatch(r -> "BLOCK".equalsIgnoreCase(r.decision()))).isTrue();

        // --- LIVE EVIDENCE PROJECTION + RBAC + ADMIN WORKFLOW ---
        RequestPostProcessor adminAuth = authentication(new UsernamePasswordAuthenticationToken(
                admin, null, List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));
        RequestPostProcessor custAuth = authentication(new UsernamePasswordAuthenticationToken(
                customerUser, null, List.of(new SimpleGrantedAuthority("ROLE_CUSTOMER"))));
        RequestPostProcessor sellAuth = authentication(new UsernamePasswordAuthenticationToken(
                sellerUser, null, List.of(new SimpleGrantedAuthority("ROLE_SELLER"))));

        // Unauthenticated, Customer, Seller denied
        mockMvc.perform(get("/admin/fraud-network/live-evidence")).andExpect(status().is4xxClientError());
        mockMvc.perform(get("/admin/fraud-network/live-evidence").with(custAuth)).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud-network/live-evidence").with(sellAuth)).andExpect(status().isForbidden());

        // Admin live evidence projection
        mockMvc.perform(get("/admin/fraud-network/live-evidence").param("limit", "10").with(adminAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataSource").value("LIVE_APPLICATION_EVIDENCE"))
                .andExpect(jsonPath("$.data.alertCount").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data.nodeCount").value(greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data.edgeCount").value(greaterThanOrEqualTo(1)));

        FraudAlert anyOpen = fraudAlertRepository.findAll().stream()
                .filter(a -> a.getStatus() == AlertStatus.OPEN).findFirst().orElseThrow();
        mockMvc.perform(get("/admin/fraud-network/live-evidence/alerts/{id}", anyOpen.getId()).with(adminAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataSource").value("LIVE_APPLICATION_EVIDENCE"))
                .andExpect(jsonPath("$.data.alerts[0].alertId").value(anyOpen.getId()));

        // Existing SYNTHETIC_DEMO graph remains separated
        mockMvc.perform(get("/admin/fraud-network/graph").with(adminAuth))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"));

        // Invalid investigation state rejected safely
        mockMvc.perform(post("/admin/fraud-network/investigations").with(adminAuth)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"title\":\"Bad\",\"description\":\"Bad\",\"primaryEntityId\":\"NON_EXISTENT_999\"}"))
                .andExpect(status().isNotFound());

        // Write CSV
        Path outDir = Path.of("..", "ml", "reports", "graph_experiments", "live_fraud_evidence_validation");
        Files.createDirectories(outDir);
        StringBuilder csv = new StringBuilder("id,category,generalization_type,actor_scope,actual_fraud,score,flagged,decision,extract_ms,eval_ms\n");
        for (AdvRow r : rows) {
            csv.append(String.join(",",
                    r.id(), r.category(), r.generalizationType(), r.actorScope(),
                    String.valueOf(r.actualFraud()), String.valueOf(r.score()),
                    String.valueOf(r.flagged()), r.decision(),
                    String.valueOf(round4(r.extractMs())), String.valueOf(round4(r.evalMs()))
            )).append("\n");
        }
        Files.writeString(outDir.resolve("scenario_results.csv"), csv.toString(), StandardCharsets.UTF_8);

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("total_scenarios", rows.size());
        summary.put("seed", ADV_SEED);
        summary.put("overall", computeMetrics(rows));
        summary.put("customer", computeMetrics(rows.stream().filter(r -> "CUSTOMER".equals(r.actorScope())).toList()));
        summary.put("seller", computeMetrics(rows.stream().filter(r -> "SELLER".equals(r.actorScope())).toList()));
        summary.put("by_generalization_type", computeGroupRates(rows, true));
        summary.put("by_category", computeGroupRates(rows, false));
        summary.put("avg_extract_ms", round4(rows.stream().mapToDouble(AdvRow::extractMs).average().orElse(0.0)));
        summary.put("avg_eval_ms", round4(rows.stream().mapToDouble(AdvRow::evalMs).average().orElse(0.0)));
        summary.put("live_evidence_api_verified", true);
        summary.put("rbac_verified", true);
        summary.put("zero_auto_blocks", true);

        System.out.println("LIVE_ADV_AUDIT_JSON=" + objectMapper.writeValueAsString(summary));
    }

    private AdvRow eval(String id, String cat, String genType, String scope, boolean actualFraud, Order o, User u) {
        long t0 = System.nanoTime();
        featureExtractor.extractFeatures(o, u);
        long t1 = System.nanoTime();
        FraudEvaluationResult res = fraudDetectionService.evaluateOrder(o, u);
        long t2 = System.nanoTime();
        return new AdvRow(id, cat, genType, scope, actualFraud, res.riskScore(), res.riskScore() >= ALERT_THRESHOLD,
                res.decision().name(), (t1 - t0) / 1_000_000.0, (t2 - t1) / 1_000_000.0);
    }

    private Map<String, Object> computeMetrics(List<AdvRow> rows) {
        int tp = 0, fp = 0, tn = 0, fn = 0;
        for (AdvRow r : rows) {
            if (r.actualFraud() && r.flagged()) tp++;
            else if (!r.actualFraud() && r.flagged()) fp++;
            else if (!r.actualFraud() && !r.flagged()) tn++;
            else fn++;
        }
        double acc = (double) (tp + tn) / rows.size();
        double prec = (tp + fp) > 0 ? (double) tp / (tp + fp) : 0.0;
        double rec = (tp + fn) > 0 ? (double) tp / (tp + fn) : 0.0;
        double f1 = (prec + rec) > 0 ? 2 * prec * rec / (prec + rec) : 0.0;
        double fpr = (fp + tn) > 0 ? (double) fp / (fp + tn) : 0.0;
        double fnr = (fn + tp) > 0 ? (double) fn / (fn + tp) : 0.0;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("total", rows.size());
        m.put("TP", tp); m.put("FP", fp); m.put("TN", tn); m.put("FN", fn);
        m.put("accuracy", round4(acc)); m.put("precision", round4(prec));
        m.put("recall", round4(rec)); m.put("f1_score", round4(f1));
        m.put("roc_auc", round4(computeRocAuc(rows))); m.put("pr_auc", round4(computePrAuc(rows)));
        m.put("false_positive_rate", round4(fpr)); m.put("false_negative_rate", round4(fnr));
        return m;
    }

    private Map<String, Map<String, Object>> computeGroupRates(List<AdvRow> rows, boolean byGenType) {
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        rows.stream().map(r -> byGenType ? r.generalizationType() : r.category()).distinct().forEach(key -> {
            List<AdvRow> sub = rows.stream().filter(r -> key.equals(byGenType ? r.generalizationType() : r.category())).toList();
            long flagged = sub.stream().filter(AdvRow::flagged).count();
            Map<String, Object> e = new LinkedHashMap<>();
            e.put("count", sub.size());
            e.put("flagged", flagged);
            e.put("flag_rate", round4((double) flagged / sub.size()));
            if (!byGenType) e.put("actual_fraud", sub.get(0).actualFraud());
            out.put(key, e);
        });
        return out;
    }

    private double computeRocAuc(List<AdvRow> rows) {
        List<AdvRow> sorted = rows.stream().sorted(Comparator.comparingInt(AdvRow::score).reversed()).toList();
        long pos = rows.stream().filter(AdvRow::actualFraud).count();
        long neg = rows.size() - pos;
        if (pos == 0 || neg == 0) return 0.0;
        double tp = 0, fp = 0, prevTp = 0, prevFp = 0, auc = 0;
        int prevScore = Integer.MIN_VALUE;
        for (AdvRow r : sorted) {
            if (r.score() != prevScore && prevScore != Integer.MIN_VALUE) {
                auc += (fp - prevFp) * (tp + prevTp) / 2.0;
                prevTp = tp; prevFp = fp;
            }
            if (r.actualFraud()) tp++; else fp++;
            prevScore = r.score();
        }
        auc += (fp - prevFp) * (tp + prevTp) / 2.0;
        return auc / (pos * neg);
    }

    private double computePrAuc(List<AdvRow> rows) {
        List<AdvRow> sorted = rows.stream().sorted(Comparator.comparingInt(AdvRow::score).reversed()).toList();
        long totalPos = rows.stream().filter(AdvRow::actualFraud).count();
        if (totalPos == 0) return 0.0;
        double tp = 0, fp = 0, prevRecall = 0, auc = 0;
        for (AdvRow r : sorted) {
            if (r.actualFraud()) tp++; else fp++;
            double recall = tp / totalPos;
            double precision = tp / (tp + fp);
            auc += (recall - prevRecall) * precision;
            prevRecall = recall;
        }
        return auc;
    }

    private double round4(double v) { return Math.round(v * 10000.0) / 10000.0; }

    private void flushPeriodically(int seq) {
        if (seq % 20 == 0) {
            entityManager.flush();
            entityManager.clear();
        }
    }

    private User createUserWithAge(String email, User.Role role, long ageAmount, ChronoUnit unit) {
        User u = userRepository.saveAndFlush(User.builder()
                .email(email).passwordHash(passwordEncoder.encode("AdvPass123!"))
                .firstName("Adv").lastName(role.name()).role(role).enabled(true).build());
        jdbcTemplate.update("UPDATE users SET created_at = ? WHERE id = ?",
                Timestamp.from(Instant.now().minus(ageAmount, unit)), u.getId());
        entityManager.detach(u);
        return userRepository.findById(u.getId()).orElseThrow();
    }

    private Product createCleanProduct(String sellerPrefix, Category cat) {
        User s = createUserWithAge(sellerPrefix + "@shopivo.test", User.Role.SELLER, 180, ChronoUnit.DAYS);
        return createProduct(s, cat, "AdvProd " + sellerPrefix, new BigDecimal("2500.00"));
    }

    private Product createProduct(User seller, Category cat, String name, BigDecimal price) {
        return productRepository.saveAndFlush(Product.builder()
                .seller(seller).category(cat).name(name)
                .slug(name.toLowerCase().replaceAll("[^a-z0-9]+", "-") + "-" + UUID.randomUUID().toString().substring(0, 6))
                .description("Synthetic adv product").price(price).stockQuantity(500).status(Product.Status.APPROVED).build());
    }

    private Order createOrder(User customer, Product product, BigDecimal total) {
        Order order = Order.builder()
                .orderReference("ADV-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase())
                .customer(customer).subtotalAmount(total).totalAmount(total).status(OrderStatus.CONFIRMED)
                .shippingFullName("Adv User").shippingPhone("9999999999").shippingLine1("100 Adv St")
                .shippingCity("Bengaluru").shippingState("KA").shippingPostalCode("560001").shippingCountry("India").build();
        order.getItems().add(OrderItem.builder()
                .order(order).product(product).seller(product.getSeller())
                .priceSnapshot(total).productNameSnapshot(product.getName()).quantity(1).lineTotal(total).build());
        return orderRepository.saveAndFlush(order);
    }

    private void createPriorOrders(User customer, Product product, int count, BigDecimal amount, int daysAgoStart) {
        for (int i = 0; i < count; i++) {
            Order o = createOrder(customer, product, amount);
            o.setStatus(OrderStatus.DELIVERED);
            orderRepository.saveAndFlush(o);
            jdbcTemplate.update("UPDATE orders SET created_at = ? WHERE id = ?",
                    Timestamp.from(Instant.now().minus(daysAgoStart + i * 2L, ChronoUnit.DAYS)), o.getId());
        }
    }

    private void addFailedPayments(User customer, Order order, int count, int minsAgo) {
        for (int i = 0; i < count; i++) {
            Payment p = paymentRepository.saveAndFlush(Payment.builder()
                    .order(order).customer(customer).paymentMethod(PaymentMethod.CARD)
                    .paymentStatus(PaymentStatus.FAILED).transactionId("adv_fail_" + UUID.randomUUID())
                    .amount(order.getTotalAmount()).build());
            if (minsAgo > 15) {
                jdbcTemplate.update("UPDATE payments SET created_at = ? WHERE id = ?",
                        Timestamp.from(Instant.now().minus((long) minsAgo * (i + 1), ChronoUnit.MINUTES)), p.getId());
            }
        }
    }

    private void addLoginEvent(String email, String result, String ip, String country, String dev, String os, String browser, int minsAgo) {
        userLoginEventRepository.saveAndFlush(UserLoginEvent.builder()
                .userEmail(email).authMethod("LOCAL").loginResult(result).ipAddress(ip).ipVersion("IPv4")
                .country(country).deviceType(dev).operatingSystem(os).browser(browser)
                .loginTimestamp(Instant.now().minus(minsAgo, ChronoUnit.MINUTES)).build());
    }

    private void addFailedLogins(String email, int count, String ip) {
        for (int i = 0; i < count; i++) {
            addLoginEvent(email, "FAILED", ip, "India", "DESKTOP", "Win", "Chrome", 20 - i);
        }
    }
}
