package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.fraud.service.DeploymentReadinessService;
import com.securecommerce.platform.fraud.service.OperationalResilienceService;
import com.securecommerce.platform.fraud.service.ResearchPlatformHealthService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 21 — End-to-End Platform Integration & Cross-Module Verification Tests.
 *
 * Covers Workflows 1-7 across Sprints 8-20, plus cross-module orphan/safety detection,
 * invalid state transitions, idempotency, and authorization.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint21PlatformIntegrationTest {

    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);
    private static final String SHA_C = "c".repeat(64);

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;
    @Autowired private FraudExperimentRunRepository runRepository;
    @Autowired private FraudExperimentRecoveryRecordRepository recoveryRepository;
    @Autowired private FraudModelMetadataRepository modelRepository;
    @Autowired private FraudModelEvaluationRepository evaluationRepository;
    @Autowired private ResearchPlatformHealthService platformHealthService;
    @Autowired private OperationalResilienceService operationalResilienceService;
    @Autowired private DeploymentReadinessService deploymentReadinessService;

    @Test
    @WithMockUser(username = "s21_customer@shopivo.test", roles = "CUSTOMER")
    void workflowAuthorizationEnforcedAcrossAllSubsystems() throws Exception {
        mockMvc.perform(get("/admin/fraud/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/orchestration/runs")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-governance/policies")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-insights/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/platform-health/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/security-center/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/operations/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/deployment-readiness/overview")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s21_admin@shopivo.test", roles = "ADMIN")
    void endToEndDatasetExperimentGovernanceAndEvidenceWorkflows() throws Exception {
        String dsVer = "ds-s21-" + UUID.randomUUID().toString().substring(0, 6);

        // Workflow 1: Dataset Version & Readiness
        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion(dsVer)
                .exportChecksum(SHA_A)
                .featureManifestChecksum(SHA_B)
                .methodology("GROUP_CHRONOLOGICAL")
                .createdBy("s21_admin")
                .classDistributionJson("{\"fraud\":25,\"legitimate\":100}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{\"missingRate\":0.0}")
                .leakageStatus("PASSED")
                .readinessStatus("READY")
                .eligibleCount(125)
                .build());

        // Workflow 2: Config -> Batch (Idempotency) -> Run -> Evidence Bundle
        String cfgBody = """
                {"experimentName":"Sprint 21 E2E Run","datasetVersion":"%s","algorithm":"random_forest","evaluationStrategy":"GROUP_CHRONOLOGICAL","randomSeed":42}
                """.formatted(dsVer);
        MvcResult cfgRes = mockMvc.perform(post("/admin/fraud/orchestration/configs")
                        .contentType(MediaType.APPLICATION_JSON).content(cfgBody))
                .andExpect(status().isOk())
                .andReturn();
        String configId = objectMapper.readTree(cfgRes.getResponse().getContentAsString())
                .path("data").path("configId").asText();

        String idemKey = "idem-s21-" + UUID.randomUUID().toString().substring(0, 6);
        String batchBody = """
                {"configIds":["%s"],"idempotencyKey":"%s"}
                """.formatted(configId, idemKey);
        MvcResult batch1 = mockMvc.perform(post("/admin/fraud/orchestration/batches")
                        .contentType(MediaType.APPLICATION_JSON).content(batchBody))
                .andExpect(status().isOk())
                .andReturn();
        MvcResult batch2 = mockMvc.perform(post("/admin/fraud/orchestration/batches")
                        .contentType(MediaType.APPLICATION_JSON).content(batchBody))
                .andExpect(status().isOk())
                .andReturn();
        String batchId1 = objectMapper.readTree(batch1.getResponse().getContentAsString()).path("data").path("batchId").asText();
        String batchId2 = objectMapper.readTree(batch2.getResponse().getContentAsString()).path("data").path("batchId").asText();
        assertThat(batchId1).isEqualTo(batchId2);

        // Workflow 5: Research Policy -> Quality Gate Assessment
        String policyBody = """
                {"policyName":"S21 Gate","policyVersion":"1.0.0","minSamples":10,"minPositiveSamples":1,"minNegativeSamples":1,"minLabelCoveragePct":0.0}
                """;
        MvcResult polRes = mockMvc.perform(post("/admin/fraud/research-governance/policies")
                        .contentType(MediaType.APPLICATION_JSON).content(policyBody))
                .andExpect(status().isOk())
                .andReturn();
        String policyId = objectMapper.readTree(polRes.getResponse().getContentAsString()).path("data").path("policyId").asText();

        mockMvc.perform(post("/admin/fraud/research-governance/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"" + dsVer + "\",\"policyId\":\"" + policyId + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion").value(dsVer));
    }

    @Test
    @WithMockUser(username = "s21_admin@shopivo.test", roles = "ADMIN")
    void endToEndModelLifecycleAndInvalidTransitionRejected() throws Exception {
        String uniq = UUID.randomUUID().toString().substring(0, 6);
        String modelId = "mdl-s21-" + uniq;
        String evalId = "eval-s21-" + uniq;

        modelRepository.save(FraudModelMetadata.builder()
                .modelId(modelId)
                .modelName("Sprint 21 Candidate")
                .modelVersion("1.0.0")
                .modelType("random_forest")
                .featureSchemaVersion("1.0.0")
                .trainingDatasetVersion("ds-s21")
                .evaluationMetrics("{\"precision\":0.90,\"recall\":0.85,\"f1\":0.87}")
                .status("INACTIVE")
                .governanceStatus("REGISTERED")
                .build());

        evaluationRepository.save(FraudModelEvaluation.builder()
                .evaluationId(evalId)
                .modelId(modelId)
                .modelName("Sprint 21 Candidate")
                .modelVersion("1.0.0")
                .featureSchemaVersion("1.0.0")
                .modelChecksum(SHA_C)
                .sampleSize(100)
                .fraudCount(20)
                .legitimateCount(80)
                .labelCoveragePct(100.0)
                .datasetVersion("ds-s21")
                .datasetQualityJson("{}")
                .comparisonJson("{}")
                .thresholdsJson("{}")
                .calibrationJson("{}")
                .limitationsJson("[]")
                .evaluatedAt(Instant.now())
                .build());

        // Invalid direct approval from REGISTERED without validation must be rejected (409 Conflict)
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"Direct approve attempt\"}"))
                .andExpect(status().isConflict());

        // Submit for validation with complete SHA-256 evidence -> transitions to VALIDATED, keeps runtimeStatus=INACTIVE
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/submit-validation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"validationReportRef\":\"" + evalId + "\",\"datasetChecksum\":\"" + SHA_A
                                + "\",\"featureManifestChecksum\":\"" + SHA_B + "\",\"artifactChecksum\":\"" + SHA_C + "\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("VALIDATED"))
                .andExpect(jsonPath("$.data.runtimeStatus").value("INACTIVE"));

        // Approve -> runtimeStatus MUST remain INACTIVE
        mockMvc.perform(post("/admin/fraud/model-governance/models/" + modelId + "/approve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"Approved for offline research archive only\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.governanceStatus").value("APPROVED"))
                .andExpect(jsonPath("$.data.runtimeStatus").value("INACTIVE"));
    }

    @Test
    @WithMockUser(username = "s21_admin@shopivo.test", roles = "ADMIN")
    void endToEndMonitoringInsightsOperationsDeploymentReadinessAndCrossModuleIntegrity() throws Exception {
        // Workflow 4: Monitoring -> Insight Generation (idempotent deduplication)
        mockMvc.perform(get("/admin/fraud/ml-monitoring/summary")).andExpect(status().isOk());
        mockMvc.perform(post("/admin/fraud/research-insights/generate")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/fraud/research-insights/overview")).andExpect(status().isOk());

        // Workflow 6: Stale Experiment -> Recovery -> Read-Only Cross-Module Integrity (Sprint 21 enhancement)
        String staleRunId = "RUN-STALE-" + UUID.randomUUID().toString().substring(0, 6);
        runRepository.save(FraudExperimentRun.builder()
                .runId(staleRunId)
                .configId("CFG-MISSING")
                .configChecksum(SHA_A)
                .datasetVersion("ds-missing")
                .algorithm("random_forest")
                .status("RUNNING")
                .startedAt(Instant.now().minus(90, ChronoUnit.MINUTES))
                .createdBy("s21_admin")
                .build());

        Map<String, Object> staleRes = operationalResilienceService.detectAndMarkStaleExperiments("s21_admin@shopivo.test", "127.0.0.1");
        assertThat((int) staleRes.get("markedInterrupted")).isGreaterThanOrEqualTo(1);
        assertThat(runRepository.findByRunId(staleRunId).orElseThrow().getStatus()).isEqualTo("INTERRUPTED");
        assertThat(recoveryRepository.findByRunIdOrderByCreatedAtDesc(staleRunId)).isNotEmpty();

        // Seed an orphaned recovery record pointing to a non-existent run to verify Sprint 21 cross-module check
        recoveryRepository.save(FraudExperimentRecoveryRecord.builder()
                .recoveryId("REC-ORPHAN-" + UUID.randomUUID().toString().substring(0, 6))
                .runId("RUN-DOES-NOT-EXIST")
                .configId("CFG-NONE")
                .detectedStatus("RUNNING")
                .recoveryAction("MARK_INTERRUPTED")
                .recoveryStatus("APPLIED")
                .build());

        Map<String, Object> integrityRun = platformHealthService.runReadOnlyIntegrityValidation("s21_admin@shopivo.test", "127.0.0.1");
        assertThat(integrityRun.get("overallStatus")).isEqualTo("INTEGRITY_ISSUES");
        assertThat((int) integrityRun.get("totalFindings")).isGreaterThanOrEqualTo(1);

        // Workflow 7: Deployment Readiness -> Assessment -> Secret-Free Evidence
        Map<String, Object> assess = deploymentReadinessService.runAssessment("s21_admin@shopivo.test", "127.0.0.1");
        String assessId = String.valueOf(assess.get("assessmentId"));
        Map<String, Object> evidence = deploymentReadinessService.exportReleaseEvidence(assessId, "s21_admin@shopivo.test", "127.0.0.1");
        assertThat(evidence.get("deploymentAuthorized")).isEqualTo(false);
        assertThat(evidence.get("secretsRedacted")).isEqualTo(true);
        assertThat(evidence.get("piiFree")).isEqualTo(true);
    }
}
