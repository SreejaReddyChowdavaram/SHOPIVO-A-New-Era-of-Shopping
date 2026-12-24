package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudModelEvaluation;
import com.securecommerce.platform.fraud.entity.FraudModelMetadata;
import com.securecommerce.platform.fraud.repository.FraudModelEvaluationRepository;
import com.securecommerce.platform.fraud.repository.FraudModelGovernanceAuditRepository;
import com.securecommerce.platform.fraud.repository.FraudModelMetadataRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint8ModelLifecycleGovernanceIntegrationTest {

    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);
    private static final String SHA_C = "c".repeat(64);

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudModelMetadataRepository modelRepository;
    @Autowired private FraudModelEvaluationRepository evaluationRepository;
    @Autowired private FraudModelGovernanceAuditRepository auditRepository;

    private String modelId;
    private String evalId;

    @BeforeEach
    void setUp() {
        String uniq = UUID.randomUUID().toString().substring(0, 8);
        modelId = "mdl-gov-" + uniq;
        evalId = "eval-gov-" + uniq;

        modelRepository.save(FraudModelMetadata.builder()
                .modelId(modelId)
                .modelName("RandomForest Fraud Candidate")
                .modelVersion("1.0.0")
                .modelType("random_forest")
                .featureSchemaVersion("1.0.0")
                .trainingDatasetVersion("ds-v1")
                .evaluationMetrics("{\"precision\":0.91,\"recall\":0.88,\"f1\":0.89}")
                .status("INACTIVE")
                .governanceStatus("REGISTERED")
                .build());

        evaluationRepository.save(FraudModelEvaluation.builder()
                .evaluationId(evalId)
                .modelId(modelId)
                .modelName("RandomForest Fraud Candidate")
                .modelVersion("1.0.0")
                .featureSchemaVersion("1.0.0")
                .modelChecksum(SHA_C)
                .sampleSize(120)
                .fraudCount(24)
                .legitimateCount(96)
                .labelCoveragePct(100.0)
                .datasetVersion("ds-v1")
                .datasetQualityJson("{}")
                .comparisonJson("{}")
                .thresholdsJson("{}")
                .calibrationJson("{}")
                .limitationsJson("[]")
                .evaluatedAt(java.time.Instant.now())
                .build());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerDeniedFromGovernanceEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/model-governance/models")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/approve")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "gov_admin@shopivo.test", roles = "ADMIN")
    void validLifecycleAndValidationGateAndImmutableAudit() throws Exception {
        // 1. Cannot approve directly from REGISTERED (invalid transition)
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/approve"))
                .andExpect(status().isConflict());

        // 2. Submit with mismatched artifact checksum -> stays VALIDATION_PENDING
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/submit-validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "validationReportRef": "%s",
                                  "datasetChecksum": "%s",
                                  "featureManifestChecksum": "%s",
                                  "artifactChecksum": "%s"
                                }
                                """.formatted(evalId, SHA_A, SHA_B, "d".repeat(64))))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("VALIDATION_PENDING"));

        // 3. Reject without reason -> 400 Bad Request
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"\"}"))
                .andExpect(status().isBadRequest());

        // 4. Reject with reason -> REJECTED, then re-submit with matching checksum -> VALIDATED
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/reject")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Checksum mismatch on initial submission\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("REJECTED"));

        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/submit-validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "validationReportRef": "%s",
                                  "datasetChecksum": "%s",
                                  "featureManifestChecksum": "%s",
                                  "artifactChecksum": "%s"
                                }
                                """.formatted(evalId, SHA_A, SHA_B, SHA_C)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("VALIDATED"));

        // 5. Approve -> APPROVED, runtimeStatus remains INACTIVE
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\": \"Approved after full validation gate\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("APPROVED"))
                .andExpect(jsonPath("$.data.runtimeStatus").value("INACTIVE"))
                .andExpect(jsonPath("$.data.approvedBy").value("gov_admin@shopivo.test"));

        // 6. Duplicate approval -> 409 Conflict
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/approve"))
                .andExpect(status().isConflict());

        // 7. Archive -> ARCHIVED; further transitions rejected
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/archive")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\": \"Superseded\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("ARCHIVED"));

        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/submit-validation"))
                .andExpect(status().isConflict());

        // 8. Audit history & stats
        assertThat(auditRepository.findByModelIdOrderByCreatedAtDesc(modelId, org.springframework.data.domain.Pageable.unpaged()).getTotalElements())
                .isEqualTo(5);

        mockMvc.perform(get("/admin/fraud/model-governance/stats"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.approvedModelsRemainInactive").value(true))
                .andExpect(jsonPath("$.data.ruleEngineAuthoritative").value(true));
    }

    @Test
    @WithMockUser(username = "gov_admin@shopivo.test", roles = "ADMIN")
    void incompatibleSchemaBlockedByValidationGate() throws Exception {
        FraudModelMetadata m = modelRepository.findByModelId(modelId).orElseThrow();
        m.setFeatureSchemaVersion("2.0.0");
        modelRepository.save(m);

        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/submit-validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "validationReportRef": "%s",
                                  "datasetChecksum": "%s",
                                  "featureManifestChecksum": "%s",
                                  "artifactChecksum": "%s"
                                }
                                """.formatted(evalId, SHA_A, SHA_B, SHA_C)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("VALIDATION_PENDING"))
                .andExpect(jsonPath("$.data.validationGate.eligibleForApproval").value(false));
    }
}
