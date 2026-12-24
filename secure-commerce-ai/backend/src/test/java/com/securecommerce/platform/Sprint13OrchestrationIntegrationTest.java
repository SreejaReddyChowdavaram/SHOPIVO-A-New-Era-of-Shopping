package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint13OrchestrationIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;
    @Autowired private FraudAuditLogRepository auditLogRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint13OrchestrationEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/orchestration/configs")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/orchestration/batches")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/orchestration/runs")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/orchestration/artifacts")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/orchestration/bundles")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s13_admin@shopivo.test", roles = "ADMIN")
    void configBatchIdempotencyCancelArtifactVerifyBundleAndZipExportWork() throws Exception {
        long beforeAudit = auditLogRepository.count();

        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-s13-ready")
                .exportChecksum("chk-s13")
                .methodology("test")
                .createdBy("admin")
                .classDistributionJson("{}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .leakageStatus("PASSED")
                .readinessStatus("READY")
                .eligibleCount(40)
                .build());

        // 1. Validate & save config
        MvcResult cfgRes = mockMvc.perform(post("/admin/fraud/orchestration/configs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"S13 RF\",\"datasetVersion\":\"ds-s13-ready\",\"algorithm\":\"random_forest\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.validationStatus").value("VALIDATED"))
                .andReturn();
        String configId = objectMapper.readTree(cfgRes.getResponse().getContentAsString()).path("data").path("configId").asText();

        // 2. Idempotent batch creation
        MvcResult b1 = mockMvc.perform(post("/admin/fraud/orchestration/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchName\":\"B1\",\"configIds\":[\"" + configId + "\"],\"idempotencyKey\":\"s13-idem-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalRuns").value(1))
                .andReturn();
        String batchId = objectMapper.readTree(b1.getResponse().getContentAsString()).path("data").path("batchId").asText();

        mockMvc.perform(post("/admin/fraud/orchestration/batches")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"batchName\":\"B1\",\"configIds\":[\"" + configId + "\"],\"idempotencyKey\":\"s13-idem-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.batchId").value(batchId));

        // 3. Get batch runs, verify artifact, cancel run
        MvcResult batchDetail = mockMvc.perform(get("/admin/fraud/orchestration/batches/" + batchId))
                .andExpect(status().isOk())
                .andReturn();
        String runId = objectMapper.readTree(batchDetail.getResponse().getContentAsString())
                .path("data").path("runs").get(0).path("runId").asText();

        MvcResult artList = mockMvc.perform(get("/admin/fraud/orchestration/artifacts"))
                .andExpect(status().isOk())
                .andReturn();
        String artifactId = objectMapper.readTree(artList.getResponse().getContentAsString())
                .path("data").path("content").get(0).path("artifactId").asText();

        mockMvc.perform(post("/admin/fraud/orchestration/artifacts/" + artifactId + "/verify"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.integrityStatus").value("VERIFIED"));

        mockMvc.perform(post("/admin/fraud/orchestration/runs/" + runId + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        // 4. Create evidence bundle & export ZIP
        MvcResult bndRes = mockMvc.perform(post("/admin/fraud/orchestration/bundles")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-s13-ready\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.completenessStatus").value("INCOMPLETE_EVIDENCE"))
                .andReturn();
        String bundleId = objectMapper.readTree(bndRes.getResponse().getContentAsString()).path("data").path("bundleId").asText();

        MvcResult zipRes = mockMvc.perform(get("/admin/fraud/orchestration/bundles/" + bundleId + "/export"))
                .andExpect(status().isOk())
                .andReturn();
        assertThat(zipRes.getResponse().getContentAsByteArray().length).isGreaterThan(20);
        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(beforeAudit + 5);
    }
}
