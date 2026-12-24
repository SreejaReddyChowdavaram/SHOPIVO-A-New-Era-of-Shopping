package com.securecommerce.platform;

import com.securecommerce.platform.fraud.config.FraudMlInferenceProperties;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.MlInferenceResponse;
import com.securecommerce.platform.fraud.dto.ShadowComparisonDto;
import com.securecommerce.platform.fraud.dto.ShadowMetricsResponse;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.event.FraudRuleEvaluatedEvent;
import com.securecommerce.platform.fraud.listener.ShadowEvaluationListener;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import com.securecommerce.platform.fraud.repository.FraudShadowEvaluationRepository;
import com.securecommerce.platform.fraud.service.FraudMlInferenceClient;
import com.securecommerce.platform.fraud.service.ShadowEvaluationService;
import com.securecommerce.platform.fraud.service.ShadowEvaluationServiceImpl;
import com.securecommerce.platform.fraud.service.ShadowMlMetricsTracker;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;
import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ShadowModeIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ShadowEvaluationService shadowEvaluationService;

    @Autowired
    private FraudShadowEvaluationRepository shadowRepository;

    @Autowired
    private FraudRiskScoreRepository riskScoreRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private FraudMlInferenceProperties inferenceProperties;

    @Autowired
    private ShadowMlMetricsTracker metricsTracker;

    @MockitoBean
    private FraudMlInferenceClient mockMlClient;

    private User customer;
    private Order order;

    @BeforeEach
    void setUp() {
        shadowRepository.deleteAll();
        inferenceProperties.setEnabled(true);
        inferenceProperties.setShadowEnabled(true);

        String uniq = UUID.randomUUID().toString().substring(0, 8);
        customer = userRepository.save(User.builder()
                .email("shadow_" + uniq + "@shopivo.test")
                .passwordHash("hash123")
                .firstName("Shadow")
                .lastName("User")
                .role(User.Role.CUSTOMER)
                .build());

        order = orderRepository.save(Order.builder()
                .orderReference("SHV-SHW-" + uniq)
                .customer(customer)
                .subtotalAmount(new BigDecimal("4500.00"))
                .totalAmount(new BigDecimal("4500.00"))
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Shadow Test User")
                .shippingPhone("9999999999")
                .shippingLine1("101 Test St")
                .shippingCity("Bengaluru")
                .shippingState("KA")
                .shippingPostalCode("560001")
                .shippingCountry("IN")
                .build());

        riskScoreRepository.save(FraudRiskScore.builder()
                .order(order)
                .user(customer)
                .riskScore(65)
                .riskLevel(RiskLevel.HIGH)
                .decision(FraudDecision.REVIEW)
                .riskFactors("[]")
                .engineVersion("2.0")
                .build());
    }

    private FraudFeatures sampleFeatures() {
        return new FraudFeatures(
                customer.getId(), customer.getEmail(), 10L, 1L,
                new BigDecimal("4500.00"), new BigDecimal("4500.00"), 1, 0.0,
                1L, 0L, 1L, 2L, 1L,
                order.getId(), new BigDecimal("4500.00"), 2, 1,
                1.0, 0.0, false,
                2L, 1L, 0L, false, "IN", "IN", 0L, true,
                0L, 0L, 1L, 0L, 0.0
        );
    }

    @Test
    void disabledShadowIntegrationDoesNotCallMlOrCreateRecords() {
        inferenceProperties.setShadowEnabled(false);
        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());
        verifyNoInteractions(mockMlClient);
        assertThat(shadowRepository.count()).isZero();
    }

    @Test
    void successfulPredictionRecordsComparisonAndIsIdempotent() {
        when(mockMlClient.predict(any(), anyString())).thenReturn(new MlInferenceResponse(
                "SUCCESS", "logistic_regression", "1.0.0", "1.0.0",
                0.82, 0.55, "HIGHER_RISK", 12.0, "2026-11-25T11:00:00Z"
        ));

        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());
        // Second call for same order must be skipped by idempotency guard
        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());

        verify(mockMlClient, times(1)).predict(any(), anyString());
        assertThat(shadowRepository.count()).isEqualTo(1);

        FraudShadowEvaluation saved = shadowRepository.findAll().get(0);
        assertThat(saved.getEvaluationStatus()).isEqualTo(ShadowEvaluationStatus.COMPLETED);
        assertThat(saved.getAgreement()).isTrue();
        assertThat(saved.getDisagreementType()).isEqualTo("AGREE_HIGH");
        assertThat(saved.getMlProbability()).isEqualTo(0.82);
        assertThat(saved.getMlPrediction()).isEqualTo("HIGHER_RISK");
    }

    @Test
    void handlesInvalidProbabilitySchemaMismatchAndUnavailableWithoutAffectingCommerce() {
        // 1. Invalid probability (> 1.0)
        when(mockMlClient.predict(any(), anyString())).thenReturn(new MlInferenceResponse(
                "SUCCESS", "logistic_regression", "1.0.0", "1.0.0",
                1.5, 0.55, "HIGHER_RISK", 5.0, "2026-11-25T11:00:00Z"
        ));
        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());
        FraudShadowEvaluation invalidRec = shadowRepository.findAll().get(0);
        assertThat(invalidRec.getEvaluationStatus()).isEqualTo(ShadowEvaluationStatus.FAILED);
        assertThat(invalidRec.getMlProbability()).isNull();

        shadowRepository.deleteAll();

        // 2. Schema mismatch
        when(mockMlClient.predict(any(), anyString())).thenReturn(
                MlInferenceResponse.unavailable("SCHEMA_MISMATCH", "1.0.0")
        );
        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());
        assertThat(shadowRepository.findAll().get(0).getEvaluationStatus())
                .isEqualTo(ShadowEvaluationStatus.FAILED_SCHEMA_MISMATCH);

        shadowRepository.deleteAll();

        // 3. Service unavailable / timeout / 5xx
        when(mockMlClient.predict(any(), anyString())).thenReturn(
                MlInferenceResponse.unavailable("UNAVAILABLE", "1.0.0")
        );
        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());
        assertThat(shadowRepository.findAll().get(0).getEvaluationStatus())
                .isEqualTo(ShadowEvaluationStatus.SKIPPED_MODEL_UNAVAILABLE);
    }

    @Test
    void executorSaturationIsIsolatedAndTracked() {
        Executor saturatedExecutor = cmd -> {
            throw new RejectedExecutionException("saturated");
        };
        ShadowMlMetricsTracker tracker = new ShadowMlMetricsTracker();
        ShadowEvaluationListener listener = new ShadowEvaluationListener(
                inferenceProperties, shadowEvaluationService, tracker, saturatedExecutor
        );

        listener.onRuleEvaluated(new FraudRuleEvaluatedEvent(order.getId(), 65, RiskLevel.HIGH, sampleFeatures()));
        assertThat(tracker.snapshot().get("executorSaturatedCount")).isEqualTo(1L);
    }

    @Test
    void shadowRecordFailureDoesNotPropagate() {
        FraudShadowEvaluationRepository failingRepo = mock(FraudShadowEvaluationRepository.class);
        when(failingRepo.save(any())).thenThrow(new RuntimeException("DB write error"));
        ShadowMlMetricsTracker tracker = new ShadowMlMetricsTracker();
        ShadowEvaluationServiceImpl isolatedService = new ShadowEvaluationServiceImpl(
                new com.securecommerce.platform.fraud.service.DisabledFraudModelScoringService(),
                failingRepo, mockMlClient, inferenceProperties, orderRepository, riskScoreRepository, tracker
        );

        isolatedService.recordShadowPrediction(order, 65, RiskLevel.HIGH, new MlInferenceResponse(
                "SUCCESS", "logistic_regression", "1.0.0", "1.0.0",
                0.80, 0.55, "HIGHER_RISK", 5.0, "2026-11-25T11:00:00Z"
        ));
        assertThat(tracker.snapshot().get("shadowRecordFailures")).isEqualTo(1L);
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessShadowAnalyticsEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/shadow-mode/metrics"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/shadow-mode/evaluations"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanQueryShadowMetricsAndPaginatedFilteredEvaluations() throws Exception {
        // Record a disagreement (Rule HIGH 65, ML LOWER_RISK 0.25)
        when(mockMlClient.predict(any(), anyString())).thenReturn(new MlInferenceResponse(
                "SUCCESS", "logistic_regression", "1.0.0", "1.0.0",
                0.25, 0.55, "LOWER_RISK", 10.0, "2026-11-25T11:00:00Z"
        ));
        shadowEvaluationService.executeAsyncShadowEvaluation(order.getId(), 65, RiskLevel.HIGH, sampleFeatures());

        ShadowMetricsResponse metrics = shadowEvaluationService.getShadowMetrics();
        assertThat(metrics.completedEvaluations()).isEqualTo(1);
        assertThat(metrics.disagreementRate()).isEqualTo(100.0);
        assertThat(metrics.ruleHighMlLowCount()).isEqualTo(1);

        Page<ShadowComparisonDto> filtered = shadowEvaluationService.getShadowEvaluations(
                null, null, "1.0.0", false, "LOWER_RISK", RiskLevel.HIGH, PageRequest.of(0, 10)
        );
        assertThat(filtered.getTotalElements()).isEqualTo(1);

        mockMvc.perform(get("/admin/fraud/shadow-mode/metrics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completedEvaluations").value(1))
                .andExpect(jsonPath("$.data.ruleHighMlLowCount").value(1));

        mockMvc.perform(get("/admin/fraud/shadow-mode/evaluations")
                        .param("agreement", "false")
                        .param("mlPrediction", "LOWER_RISK")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].disagreementType").value("RULE_HIGH_ML_LOW"));
    }
}
