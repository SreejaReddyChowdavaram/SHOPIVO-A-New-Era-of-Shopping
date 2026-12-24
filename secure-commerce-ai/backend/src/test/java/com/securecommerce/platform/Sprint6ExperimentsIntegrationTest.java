package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import com.securecommerce.platform.fraud.repository.FraudMlExperimentRepository;
import org.junit.jupiter.api.BeforeEach;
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

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint6ExperimentsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudMlExperimentRepository experimentRepository;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;

    @BeforeEach
    void setUp() {
        experimentRepository.deleteAll();
        datasetVersionRepository.deleteAll();

        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-exp-v1")
                .schemaVersion("1.0.0")
                .featureManifestVersion("1.0.0")
                .eligibleCount(60)
                .excludedCount(5)
                .fraudCount(15)
                .legitimateCount(45)
                .labelCoveragePct(92.3)
                .classDistributionJson("{\"fraud\":15,\"legitimate\":45}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .exportChecksum("sha256-ds-exp-v1")
                .methodology("Verified adjudicated records")
                .createdBy("admin@shopivo.test")
                .build());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessExperimentEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/experiments/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/experiments")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/experiments")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void validatesConfigEnforcesConcurrencyLimitsAndPreservesImmutability() throws Exception {
        // 1. Invalid algorithm rejected
        mockMvc.perform(post("/admin/fraud/experiments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"bad\",\"algorithm\":\"rm -rf\",\"datasetVersion\":\"ds-exp-v1\"}"))
                .andExpect(status().isBadRequest());

        // 2. Missing dataset version rejected
        mockMvc.perform(post("/admin/fraud/experiments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"bad-ds\",\"algorithm\":\"logistic_regression\",\"datasetVersion\":\"missing-ds\"}"))
                .andExpect(status().isBadRequest());

        // 3. Exceeding maxCombinations (>12) rejected
        mockMvc.perform(post("/admin/fraud/experiments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"too-many\",\"algorithm\":\"logistic_regression\",\"datasetVersion\":\"ds-exp-v1\",\"maxCombinations\":50}"))
                .andExpect(status().isBadRequest());

        // 4. Queue 2 valid experiments (max concurrent = 2)
        MvcResult r1 = mockMvc.perform(post("/admin/fraud/experiments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"exp-lr\",\"algorithm\":\"logistic_regression\",\"datasetVersion\":\"ds-exp-v1\",\"splitStrategy\":\"group\",\"imbalanceStrategy\":\"smote\",\"maxCombinations\":4}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("QUEUED"))
                .andReturn();

        String exp1Id = com.jayway.jsonpath.JsonPath.read(r1.getResponse().getContentAsString(), "$.data.experimentId");

        MvcResult r2 = mockMvc.perform(post("/admin/fraud/experiments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"exp-rf\",\"algorithm\":\"random_forest\",\"datasetVersion\":\"ds-exp-v1\"}"))
                .andExpect(status().isOk())
                .andReturn();
        String exp2Id = com.jayway.jsonpath.JsonPath.read(r2.getResponse().getContentAsString(), "$.data.experimentId");

        // 3rd concurrent experiment rejected with 429
        mockMvc.perform(post("/admin/fraud/experiments")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"exp-3\",\"algorithm\":\"decision_tree\",\"datasetVersion\":\"ds-exp-v1\"}"))
                .andExpect(status().isTooManyRequests());

        // 5. Complete exp1 and verify immutability (409 on re-complete)
        mockMvc.perform(post("/admin/fraud/experiments/" + exp1Id + "/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\",\"artifact_checksum\":\"sha256-art-1\",\"test_metrics\":{\"f1\":0.84,\"precision\":0.85,\"recall\":0.83}}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("COMPLETED"));

        mockMvc.perform(post("/admin/fraud/experiments/" + exp1Id + "/complete")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"status\":\"COMPLETED\"}"))
                .andExpect(status().isConflict());

        // 6. Cancel exp2
        mockMvc.perform(post("/admin/fraud/experiments/" + exp2Id + "/cancel"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("CANCELLED"));

        // 7. Advisory recommendation & overview
        mockMvc.perform(get("/admin/fraud/experiments/recommendations").param("datasetVersion", "ds-exp-v1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.autoPromoted").value(false))
                .andExpect(jsonPath("$.data.recommendedExperimentId").value(exp1Id));
    }
}
