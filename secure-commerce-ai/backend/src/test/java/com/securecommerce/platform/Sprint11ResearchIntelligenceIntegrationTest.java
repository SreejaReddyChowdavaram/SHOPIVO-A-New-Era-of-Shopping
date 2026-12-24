package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint11ResearchIntelligenceIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint11ResearchEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/research/feature-groups")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research/model-comparison")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research/explainability")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/research/ablation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-1\",\"algorithm\":\"random_forest\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s11_admin@shopivo.test", roles = "ADMIN")
    void featureGroupsHonestEmptyStatesAndReadinessEnforcedAblationWork() throws Exception {
        // 1. Feature groups
        mockMvc.perform(get("/admin/fraud/research/feature-groups"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.frameworkVersion").value("2.0.0"))
                .andExpect(jsonPath("$.data.groupCount").value(5))
                .andExpect(jsonPath("$.data.piiExcluded").value(true));

        // 2. Honest empty states when no completed experiments exist
        mockMvc.perform(get("/admin/fraud/research/model-comparison"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_EXPERIMENTS"))
                .andExpect(jsonPath("$.data.advisoryOnly").value(true));

        mockMvc.perform(get("/admin/fraud/research/explainability"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_ARTIFACTS"));

        // 3. Not-ready dataset blocks ablation (409 Conflict)
        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-s11-notready")
                .exportChecksum("chk-notready")
                .methodology("test")
                .createdBy("admin")
                .classDistributionJson("{}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .leakageStatus("PASSED")
                .readinessStatus("NOT_READY")
                .build());

        mockMvc.perform(post("/admin/fraud/research/ablation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-s11-notready\",\"algorithm\":\"random_forest\",\"featureGroups\":[\"core_transaction\"]}"))
                .andExpect(status().isConflict());

        // 4. Ready + leakage-passed dataset allows queuing offline ablation
        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-s11-ready")
                .exportChecksum("chk-ready")
                .methodology("test")
                .createdBy("admin")
                .classDistributionJson("{}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .leakageStatus("PASSED")
                .readinessStatus("READY")
                .build());

        mockMvc.perform(post("/admin/fraud/research/ablation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-s11-ready\",\"algorithm\":\"isolation_forest\",\"featureGroups\":[\"core_transaction\",\"velocity\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion").value("ds-s11-ready"))
                .andExpect(jsonPath("$.data.algorithm").value("isolation_forest"))
                .andExpect(jsonPath("$.data.status").value("QUEUED"));
    }
}
