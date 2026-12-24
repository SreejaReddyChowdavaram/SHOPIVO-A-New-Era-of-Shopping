package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudModelEvaluation;
import com.securecommerce.platform.fraud.entity.FraudModelMetadata;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.fraud.service.CanaryAndHybridService;
import com.securecommerce.platform.fraud.service.DisabledFraudModelScoringService;
import com.securecommerce.platform.fraud.service.ModelGovernanceService;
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
import org.springframework.data.domain.PageRequest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint4GovernanceAndCanaryIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ModelGovernanceService governanceService;
    @Autowired private CanaryAndHybridService canaryAndHybridService;
    @Autowired private FraudModelMetadataRepository modelRepository;
    @Autowired private FraudModelEvaluationRepository evaluationRepository;
    @Autowired private FraudModelPromotionRequestRepository promoRepository;
    @Autowired private FraudCanaryConfigurationRepository canaryConfigRepository;
    @Autowired private FraudCanaryAssignmentRepository canaryAssignmentRepository;
    @Autowired private FraudHybridScoreExperimentRepository hybridRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private DisabledFraudModelScoringService disabledScoringService;

    private String modelId;
    private String evalId;
    private Order order;

    @BeforeEach
    void setUp() {
        hybridRepository.deleteAll();
        canaryAssignmentRepository.deleteAll();
        canaryConfigRepository.deleteAll();
        promoRepository.deleteAll();
        evaluationRepository.deleteAll();

        String uniq = UUID.randomUUID().toString().substring(0, 8);
        modelId = "ml-lr-" + uniq;
        evalId = "eval-" + uniq;

        modelRepository.save(FraudModelMetadata.builder()
                .modelId(modelId)
                .modelName("Logistic Regression")
                .modelVersion("1.0.0")
                .modelType("ML_CANDIDATE")
                .featureSchemaVersion("1.0.0")
                .status("SHADOW")
                .build());

        evaluationRepository.save(FraudModelEvaluation.builder()
                .evaluationId(evalId)
                .modelId(modelId)
                .modelName("Logistic Regression")
                .modelVersion("1.0.0")
                .modelChecksum("sha256-valid")
                .featureSchemaVersion("1.0.0")
                .datasetVersion("shadow-v1")
                .sampleSize(50)
                .fraudCount(12)
                .legitimateCount(38)
                .labelCoveragePct(85.0)
                .sufficientSample(true)
                .datasetQualityJson("{\"eligible_records\":50}")
                .comparisonJson("{\"ml_metrics\":{\"precision\":0.85,\"recall\":0.80,\"f1\":0.82,\"roc_auc\":0.91,\"pr_auc\":0.88,\"brier_score\":0.11}}")
                .thresholdsJson("{\"registered_threshold\":0.5}")
                .calibrationJson("{\"brier_score\":0.11}")
                .limitationsJson("[]")
                .evaluatedAt(Instant.now())
                .build());

        User cust = userRepository.save(User.builder()
                .email("c_" + uniq + "@shopivo.test")
                .passwordHash("hash")
                .firstName("Canary")
                .lastName("Tester")
                .role(User.Role.CUSTOMER)
                .build());

        order = orderRepository.save(Order.builder()
                .orderReference("SHV-CNY-" + uniq)
                .customer(cust)
                .subtotalAmount(new BigDecimal("1200.00"))
                .totalAmount(new BigDecimal("1200.00"))
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Canary Tester")
                .shippingPhone("9999999999")
                .shippingLine1("123 Main")
                .shippingCity("Bengaluru")
                .shippingState("KA")
                .shippingPostalCode("560001")
                .shippingCountry("IN")
                .build());
    }

    @Test
    void dualApprovalPreventsSelfApprovalAndDuplicateApprovalAndActivatesCanarySafely() {
        Map<String, Object> created = governanceService.createPromotionRequest(Map.of(
                "modelId", modelId,
                "targetStatus", "CANARY",
                "canaryPercentage", 5,
                "ruleWeight", 0.8,
                "mlWeight", 0.2,
                "evaluationId", evalId,
                "reason", "Shadow metrics meet thresholds"
        ), "admin1@shopivo.test", "127.0.0.1");

        String reqId = (String) created.get("requestId");
        assertThat(created.get("requestStatus")).isEqualTo("PENDING");

        // Self-approval MUST fail with 403
        assertThatThrownBy(() -> governanceService.approvePromotionRequest(reqId, "admin1@shopivo.test", "self", "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Self-approval is prohibited");

        // Second admin approval succeeds
        Map<String, Object> approved = governanceService.approvePromotionRequest(reqId, "admin2@shopivo.test", "verified", "127.0.0.1");
        assertThat(approved.get("requestStatus")).isEqualTo("APPROVED");
        assertThat(modelRepository.findByModelId(modelId).orElseThrow().getStatus()).isEqualTo("CANARY");

        // Duplicate approval rejected
        assertThatThrownBy(() -> governanceService.approvePromotionRequest(reqId, "admin3@shopivo.test", "dup", "127.0.0.1"))
                .isInstanceOf(ResponseStatusException.class);

        // Canary activation & deterministic assignment
        Map<String, Object> activeCfg = canaryAndHybridService.activateCanary(reqId, "admin2@shopivo.test", "127.0.0.1");
        assertThat(activeCfg.get("canaryEnabled")).isEqualTo(true);
        assertThat(activeCfg.get("canaryPercentage")).isEqualTo(5);

        var a1 = canaryAndHybridService.assignCanaryDeterministic(order, "usr_hash_1");
        var a2 = canaryAndHybridService.assignCanaryDeterministic(order, "usr_hash_1");
        assertThat(a1.getCustomerBucket()).isEqualTo(a2.getCustomerBucket());
        assertThat(a1.isAssignedToCanary()).isEqualTo(a2.isAssignedToCanary());

        // Hybrid score bounded and handles null ML gracefully
        var exp = canaryAndHybridService.computeIsolatedHybridScore(order, 70, 0.5, modelId, "1.0.0", "1.0.0");
        assertThat(exp.getHybridScore()).isEqualTo(66); // 0.8*70 + 0.2*50 = 66
        var missingExp = canaryAndHybridService.computeIsolatedHybridScore(order, 70, null, modelId, "1.0.0", "1.0.0");
        assertThat(missingExp.getHybridScore()).isNull();
        assertThat(missingExp.getStatus()).isEqualTo("ML_UNAVAILABLE");

        // Manual rollback deactivates canary
        Map<String, Object> rolledBack = canaryAndHybridService.deactivateCanary("Test rollback", "admin2@shopivo.test", "127.0.0.1");
        assertThat(rolledBack.get("canaryEnabled")).isEqualTo(false);
        assertThat(rolledBack.get("canaryPercentage")).isEqualTo(0);
    }

    @Test
    void ineligibleModelAndInvalidWeightsRejectedAndDisabledRemainsDefault() {
        assertThat(disabledScoringService.isEnabled()).isFalse();
        assertThat(canaryAndHybridService.getCanaryConfiguration().get("canaryEnabled")).isEqualTo(false);
        assertThat(canaryAndHybridService.getCanaryConfiguration().get("canaryPercentage")).isEqualTo(0);

        // Missing evaluation
        Map<String, Object> elig = governanceService.evaluatePromotionEligibility(modelId, "missing-eval");
        assertThat(elig.get("eligible")).isEqualTo(false);

        // Invalid weights (don't sum to 1.0)
        assertThatThrownBy(() -> governanceService.createPromotionRequest(Map.of(
                "modelId", modelId,
                "targetStatus", "CANARY",
                "canaryPercentage", 5,
                "ruleWeight", 0.9,
                "mlWeight", 0.5,
                "evaluationId", evalId,
                "reason", "bad weights"
        ), "admin1@shopivo.test", "127.0.0.1")).isInstanceOf(ResponseStatusException.class);
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessGovernanceOrCanaryEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/governance/promotion-requests")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/canary/status")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/canary/monitoring/overview")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanQueryCanaryAndMonitoringEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/canary/status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canaryEnabled").value(false))
                .andExpect(jsonPath("$.data.canaryPercentage").value(0));

        mockMvc.perform(get("/admin/fraud/canary/rollback-recommendations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.passiveOnly").value(true))
                .andExpect(jsonPath("$.data.autoRollbackExecuted").value(false));

        assertThat(governanceService.getGovernanceHistory(PageRequest.of(0, 10))).isNotNull();
    }
}
