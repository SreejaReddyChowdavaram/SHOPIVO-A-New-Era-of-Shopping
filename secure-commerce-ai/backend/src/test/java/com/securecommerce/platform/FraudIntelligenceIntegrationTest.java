package com.securecommerce.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.dto.*;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.fraud.service.FraudDetectionService;
import com.securecommerce.platform.fraud.service.FraudIntelligenceService;
import com.securecommerce.platform.fraud.service.ShadowEvaluationService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class FraudIntelligenceIntegrationTest {

    @Autowired
    private FraudDetectionService fraudDetectionService;

    @Autowired
    private FraudIntelligenceService fraudIntelligenceService;

    @Autowired
    private ShadowEvaluationService shadowEvaluationService;

    @Autowired
    private FraudRiskExplanationRepository explanationRepository;

    @Autowired
    private FraudRiskScoreRepository riskScoreRepository;

    @Autowired
    private FraudAlertRepository alertRepository;

    @Autowired
    private FraudModelMetadataRepository modelMetadataRepository;

    @Autowired
    private FraudShadowEvaluationRepository shadowEvaluationRepository;

    @Autowired
    private FraudAuditLogRepository auditLogRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ObjectMapper objectMapper;

    private User testCustomer;
    private User testAdmin;

    @BeforeEach
    void setUp() {
        String unique = UUID.randomUUID().toString().substring(0, 8);
        testCustomer = userRepository.save(User.builder()
                .email("cust_" + unique + "@shopivo.test")
                .passwordHash("hash123")
                .firstName("Test")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .build());

        testAdmin = userRepository.save(User.builder()
                .email("admin_" + unique + "@shopivo.test")
                .passwordHash("hash123")
                .firstName("Admin")
                .lastName("Operator")
                .role(User.Role.ADMIN)
                .build());
    }

    private Order createTestOrder(BigDecimal amount) {
        return orderRepository.save(Order.builder()
                .customer(testCustomer)
                .subtotalAmount(amount)
                .totalAmount(amount)
                .status(OrderStatus.CONFIRMED)
                .orderReference("SHV-INTEL-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase())
                .shippingFullName("Test Customer")
                .shippingPhone("9876543210")
                .shippingLine1("123 Test St")
                .shippingCity("Bengaluru")
                .shippingState("Karnataka")
                .shippingPostalCode("560001")
                .shippingCountry("India")
                .build());
    }

    @Test
    @DisplayName("Module 1: Explainability snapshot generated and retrieved with top drivers")
    void testRiskExplainabilitySnapshot() {
        Order order = createTestOrder(new BigDecimal("75000.00"));
        FraudEvaluationResult result = fraudDetectionService.evaluateOrder(order, testCustomer);

        assertThat(result).isNotNull();

        FraudRiskExplanationResponse explanation = fraudDetectionService.getExplanationForOrder(order.getId());
        assertThat(explanation).isNotNull();
        assertThat(explanation.orderId()).isEqualTo(order.getId());
        assertThat(explanation.riskScore()).isEqualTo(result.riskScore());
        assertThat(explanation.riskLevel()).isEqualTo(result.riskLevel());
        assertThat(explanation.explanationSummary()).isNotBlank();
        assertThat(explanation.featureSnapshot()).isNotEmpty();
        assertThat(explanation.featureSnapshot()).containsKey("currentOrderAmount");
    }

    @Test
    @DisplayName("Module 2: Fraud Intelligence Overview computes real metrics and distributions")
    void testFraudIntelligenceOverview() {
        Order order = createTestOrder(new BigDecimal("5000.00"));
        fraudDetectionService.evaluateOrder(order, testCustomer);

        FraudIntelligenceOverviewResponse overview = fraudIntelligenceService.getOverview();
        assertThat(overview).isNotNull();
        assertThat(overview.totalEvaluations()).isGreaterThan(0);
        assertThat(overview.riskLevelDistribution()).isNotEmpty();
        assertThat(overview.outcomeDistribution()).isNotEmpty();
    }

    @Test
    @DisplayName("Module 2: Daily trends return windowed time-series without error")
    void testFraudIntelligenceTrends() {
        Order order = createTestOrder(new BigDecimal("12000.00"));
        fraudDetectionService.evaluateOrder(order, testCustomer);

        List<FraudTrendItemResponse> trends = fraudIntelligenceService.getTrends(7);
        assertThat(trends).isNotNull();
        assertThat(trends.size()).isEqualTo(7);
    }

    @Test
    @DisplayName("Module 3: False positive analysis strictly adheres to documented formula")
    void testFalsePositiveAnalysis() {
        Order order1 = createTestOrder(new BigDecimal("99000.00"));
        fraudDetectionService.evaluateOrder(order1, testCustomer);

        // Retrieve created alert
        List<FraudAlert> alerts = alertRepository.findAll();
        assertThat(alerts).isNotEmpty();

        FraudAlert alert = alerts.get(0);
        alert.setAdjudicationOutcome(FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT);
        alert.setAdjudicatedAt(Instant.now());
        alert.setAdjudicatedBy(testAdmin);
        alertRepository.save(alert);

        FalsePositiveAnalysisResponse analysis = fraudIntelligenceService.getFalsePositiveAnalysis();
        assertThat(analysis).isNotNull();
        assertThat(analysis.falsePositiveAlerts()).isGreaterThan(0);
        assertThat(analysis.falsePositiveRate()).isGreaterThan(0.0);
        assertThat(analysis.formulaDocumentation()).contains("FALSE_POSITIVE_ALERT");
        assertThat(analysis.riskLevelOutcomes()).isNotEmpty();
    }

    @Test
    @DisplayName("Module 4: Historical dataset export adheres to schema 1.0.0 and audit logs action")
    void testHistoricalDatasetExport() {
        Order order = createTestOrder(new BigDecimal("80000.00"));
        fraudDetectionService.evaluateOrder(order, testCustomer);

        // Mark an alert as confirmed fraud
        List<FraudAlert> alerts = alertRepository.findAll();
        if (!alerts.isEmpty()) {
            FraudAlert a = alerts.get(0);
            a.setAdjudicationOutcome(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
            alertRepository.save(a);
        }

        long auditCountBefore = auditLogRepository.count();
        String csv = fraudIntelligenceService.exportHistoricalDatasetCsv(true, testAdmin.getEmail(), "192.168.1.1");

        assertThat(csv).isNotBlank();
        assertThat(csv).contains("# schema_version=1.0.0");
        assertThat(csv).contains("order_id,customer_hash,order_amount");
        assertThat(auditLogRepository.count()).isGreaterThan(auditCountBefore);
    }

    @Test
    @DisplayName("Module 5: Feature quality report catalogs feature definitions and statistics")
    void testFeatureQualityReport() {
        Order order = createTestOrder(new BigDecimal("2500.00"));
        fraudDetectionService.evaluateOrder(order, testCustomer);

        FeatureQualityReportResponse report = fraudIntelligenceService.getFeatureQualityReport();
        assertThat(report).isNotNull();
        assertThat(report.features()).isNotEmpty();
        assertThat(report.qualityMetrics()).isNotEmpty();
        assertThat(report.telemetryHealth()).isEqualTo("HEALTHY");
    }

    @Test
    @DisplayName("Module 6: ML model registry supports registration and status updates")
    void testModelRegistryLifecycle() {
        FraudModelMetadataDto dto = new FraudModelMetadataDto(
                null,
                "test-xgb-v1",
                "Extreme Gradient Boosting Classifier",
                "1.0.0",
                "XGBOOST",
                "1.0.0",
                "dataset-v1",
                Map.of("auc_roc", 0.95, "f1", 0.91),
                "INACTIVE",
                "Test ML Model",
                null,
                null
        );

        FraudModelMetadataDto registered = fraudIntelligenceService.registerOrUpdateModel(dto, testAdmin.getEmail());
        assertThat(registered.modelId()).isEqualTo("test-xgb-v1");
        assertThat(registered.status()).isEqualTo("INACTIVE");

        FraudModelMetadataDto updated = fraudIntelligenceService.setModelStatus("test-xgb-v1", "SHADOW", testAdmin.getEmail());
        assertThat(updated.status()).isEqualTo("SHADOW");
    }

    @Test
    @DisplayName("Module 7: Shadow mode metrics report passive execution without altering order")
    void testShadowModeMetrics() {
        Order order = createTestOrder(new BigDecimal("4500.00"));
        OrderStatus statusBefore = order.getStatus();

        fraudDetectionService.evaluateOrder(order, testCustomer);

        // Verification: order status remains unaltered
        Order fresh = orderRepository.findById(order.getId()).orElseThrow();
        assertThat(fresh.getStatus()).isEqualTo(statusBefore);

        ShadowMetricsResponse metrics = shadowEvaluationService.getShadowMetrics();
        assertThat(metrics).isNotNull();
    }
}
