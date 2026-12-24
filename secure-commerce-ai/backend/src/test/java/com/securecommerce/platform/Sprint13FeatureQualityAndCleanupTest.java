package com.securecommerce.platform;

import com.securecommerce.platform.fraud.dto.FeatureMetricDto;
import com.securecommerce.platform.fraud.dto.FeatureQualityReportResponse;
import com.securecommerce.platform.fraud.entity.FraudRiskExplanation;
import com.securecommerce.platform.fraud.entity.RiskLevel;
import com.securecommerce.platform.fraud.repository.FraudRiskExplanationRepository;
import com.securecommerce.platform.fraud.service.FraudIntelligenceService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
class Sprint13FeatureQualityAndCleanupTest {

    @Autowired private FraudIntelligenceService fraudIntelligenceService;
    @Autowired private FraudRiskExplanationRepository explanationRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;

    private User user;
    private Order order;

    @BeforeEach
    void setUp() {
        explanationRepository.deleteAll();
        String uniq = UUID.randomUUID().toString().substring(0, 8);
        user = userRepository.save(User.builder()
                .email("s13_fq_" + uniq + "@shopivo.test")
                .passwordHash("hash")
                .firstName("Sprint13")
                .lastName("Tester")
                .role(User.Role.CUSTOMER)
                .build());
        order = orderRepository.save(Order.builder()
                .orderReference("SHV-S13-" + uniq)
                .customer(user)
                .subtotalAmount(new BigDecimal("2500.00"))
                .totalAmount(new BigDecimal("2500.00"))
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Sprint13 Tester")
                .shippingPhone("9991112223")
                .shippingLine1("100 Audit Lane")
                .shippingCity("Delhi")
                .shippingState("DL")
                .shippingPostalCode("110001")
                .shippingCountry("IN")
                .build());
    }

    @Test
    void emptySnapshotsReturnNoDataStatus() {
        FeatureQualityReportResponse empty = fraudIntelligenceService.getFeatureQualityReport();
        assertThat(empty.totalEvaluationsAnalyzed()).isZero();
        assertThat(empty.telemetryHealth()).isEqualTo("NO_DATA");
        assertThat(empty.extractionFailures()).isZero();
    }

    @Test
    void missingFeaturesAndMalformedSnapshotsAreAccuratelyReported() {
        // Snapshot 1: malformed JSON
        explanationRepository.save(FraudRiskExplanation.builder()
                .order(order)
                .score(50)
                .riskLevel(RiskLevel.HIGH)
                .ruleContributions("[]")
                .featureSnapshot("{not-valid-json")
                .explanationSummary("Malformed test")
                .build());

        // Snapshot 2: valid JSON with only currentOrderAmount present (other features missing)
        explanationRepository.save(FraudRiskExplanation.builder()
                .order(order)
                .score(60)
                .riskLevel(RiskLevel.HIGH)
                .ruleContributions("[]")
                .featureSnapshot("{\"currentOrderAmount\": 2500.0}")
                .explanationSummary("Partial snapshot test")
                .build());

        FeatureQualityReportResponse report = fraudIntelligenceService.getFeatureQualityReport();
        assertThat(report.totalEvaluationsAnalyzed()).isEqualTo(2);
        assertThat(report.extractionFailures()).isEqualTo(1);
        assertThat(report.telemetryHealth()).isEqualTo("WARNING");

        FeatureMetricDto orderAmountMetric = report.qualityMetrics().stream()
                .filter(m -> "currentOrderAmount".equals(m.featureName()))
                .findFirst()
                .orElseThrow();
        assertThat(orderAmountMetric.nonNullCount()).isEqualTo(1);
        assertThat(orderAmountMetric.missingCount()).isEqualTo(1);
        assertThat(orderAmountMetric.min()).isEqualTo(2500.0);

        FeatureMetricDto completelyMissingMetric = report.qualityMetrics().stream()
                .filter(m -> "totalItemCount".equals(m.featureName()))
                .findFirst()
                .orElseThrow();
        // Sprint 13 fix: 0 non-null must report missingCount=2, NOT 0!
        assertThat(completelyMissingMetric.nonNullCount()).isZero();
        assertThat(completelyMissingMetric.missingCount()).isEqualTo(2);
        assertThat(completelyMissingMetric.missingPercentage()).isEqualTo(100.0);
    }
}
