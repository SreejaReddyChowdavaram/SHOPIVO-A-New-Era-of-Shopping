package com.securecommerce.platform;

import com.securecommerce.platform.fraud.dto.FalsePositiveAnalysisResponse;
import com.securecommerce.platform.fraud.dto.FraudTrendItemResponse;
import com.securecommerce.platform.fraud.dto.RulePerformanceResponse;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.repository.FraudHybridScoreExperimentRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import com.securecommerce.platform.fraud.service.CanaryAndHybridService;
import com.securecommerce.platform.fraud.service.FraudIntelligenceService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import com.securecommerce.platform.config.E2eDatabaseIsolationGuard;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles({"e2e", "postgres-e2e-test"})
@Tag("postgres")
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class Sprint12AnalyticsOptimizationPostgresTest {

    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private E2eDatabaseIsolationGuard e2eDatabaseIsolationGuard;

    @Autowired private FraudIntelligenceService fraudIntelligenceService;
    @Autowired private CanaryAndHybridService canaryAndHybridService;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private FraudRiskScoreRepository riskScoreRepository;
    @Autowired private FraudAlertRepository alertRepository;
    @Autowired private FraudHybridScoreExperimentRepository hybridRepo;
    @Autowired private JdbcTemplate jdbcTemplate;

    @BeforeAll
    void seedAnalyticsSample() {
        PostgresTestIsolationSupport.assertExactE2eTestDatabase(dataSource, environment, e2eDatabaseIsolationGuard);
        String uniq = UUID.randomUUID().toString().substring(0, 8);
        User cust = userRepository.save(User.builder()
                .email("s12_cust_" + uniq + "@shopivo.test")
                .passwordHash("hash")
                .firstName("Sprint12")
                .lastName("Tester")
                .role(User.Role.CUSTOMER)
                .build());

        FraudAdjudicationOutcome[] outcomes = {
                FraudAdjudicationOutcome.CONFIRMED_FRAUD,
                FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT,
                FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION,
                FraudAdjudicationOutcome.UNVERIFIED,
                FraudAdjudicationOutcome.INSUFFICIENT_EVIDENCE
        };

        for (int i = 0; i < outcomes.length; i++) {
            Order o = orderRepository.save(Order.builder()
                    .orderReference("SHV-S12-" + uniq + "-" + i)
                    .customer(cust)
                    .subtotalAmount(new BigDecimal("1500.00"))
                    .totalAmount(new BigDecimal("1500.00"))
                    .status(OrderStatus.CONFIRMED)
                    .shippingFullName("Sprint12 Tester")
                    .shippingPhone("9876543210")
                    .shippingLine1("10 Analytics Way")
                    .shippingCity("Mumbai")
                    .shippingState("MH")
                    .shippingPostalCode("400001")
                    .shippingCountry("IN")
                    .build());

            riskScoreRepository.save(FraudRiskScore.builder()
                    .order(o)
                    .user(cust)
                    .riskScore(60 + i)
                    .riskLevel(RiskLevel.HIGH)
                    .decision(FraudDecision.REVIEW)
                    .riskFactors("[{\"code\":\"HIGH_AMOUNT\",\"title\":\"High Order Amount\",\"points\":30,\"weight\":1.0,\"detail\":\"Test\"}]")
                    .engineVersion("2.0")
                    .build());

            alertRepository.save(FraudAlert.builder()
                    .user(cust)
                    .order(o)
                    .alertType("HIGH_AMOUNT")
                    .severity(AlertSeverity.HIGH)
                    .description("Sprint 12 alert " + i)
                    .status(AlertStatus.OPEN)
                    .adjudicationOutcome(outcomes[i])
                    .build());

            hybridRepo.save(FraudHybridScoreExperiment.builder()
                    .order(o)
                    .modelId("test-model")
                    .modelVersion("1.0.0")
                    .ruleScore(60 + i)
                    .ruleWeight(0.7)
                    .mlWeight(0.3)
                    .hybridScore(i % 2 == 0 ? 55 : null)
                    .status(i % 2 == 0 ? "COMPLETED" : "ML_UNAVAILABLE")
                    .build());
        }
    }

    @Test
    void optimizedAnalyticsPreserveExactDefinitionsAndPostgresExplainWorks() {
        List<FraudTrendItemResponse> trends = fraudIntelligenceService.getTrends(7);
        assertThat(trends).hasSize(7);
        long totalEvalsInTrends = trends.stream().mapToLong(FraudTrendItemResponse::evaluationsCount).sum();
        assertThat(totalEvalsInTrends).isGreaterThanOrEqualTo(5);

        List<RulePerformanceResponse> rules = fraudIntelligenceService.getRulePerformance();
        assertThat(rules).isNotEmpty();
        assertThat(rules.get(0).ruleCode()).isEqualTo("HIGH_AMOUNT");
        assertThat(rules.get(0).timesTriggered()).isGreaterThanOrEqualTo(5);

        FalsePositiveAnalysisResponse fp = fraudIntelligenceService.getFalsePositiveAnalysis();
        assertThat(fp.totalAlerts()).isGreaterThanOrEqualTo(5);
        // UNVERIFIED and INSUFFICIENT_EVIDENCE are excluded from adjudicated denominator
        assertThat(fp.adjudicatedAlerts()).isEqualTo(fp.confirmedFraud() + fp.legitimateTransactions() + fp.falsePositiveAlerts());

        Map<String, Object> hybrid = canaryAndHybridService.getHybridScoreAnalysis();
        assertThat(hybrid.get("available")).isEqualTo(true);

        Map<String, Object> canary = canaryAndHybridService.getCanaryMonitoringOverview();
        assertThat(canary.get("canaryEnabled")).isEqualTo(false);
        assertThat(canary.get("canaryPercentage")).isEqualTo(0);

        List<String> plan1 = jdbcTemplate.queryForList(
                "EXPLAIN SELECT severity, adjudication_outcome, COUNT(*) FROM fraud_alerts GROUP BY severity, adjudication_outcome",
                String.class
        );
        List<String> plan2 = jdbcTemplate.queryForList(
                "EXPLAIN SELECT COUNT(*) FROM fraud_risk_scores WHERE evaluated_at >= NOW() - INTERVAL '7 days'",
                String.class
        );
        assertThat(plan1).isNotEmpty();
        assertThat(plan2).isNotEmpty();
    }
}
