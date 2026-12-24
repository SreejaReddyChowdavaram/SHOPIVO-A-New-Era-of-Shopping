package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint15ResearchAnalyticsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint15AnalyticsEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/research-analytics/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-analytics/datasets")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-analytics/experiments")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-analytics/activity")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-analytics/trends")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s15_admin@shopivo.test", roles = "ADMIN")
    void analyticsAggregationEmptyStateFilteringPaginationAndTrendsWork() throws Exception {
        // 1. Honest empty-state checks
        mockMvc.perform(get("/admin/fraud/research-analytics/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.liveMlActive").value(false))
                .andExpect(jsonPath("$.data.hasAnyResearchData").value(false));

        mockMvc.perform(get("/admin/fraud/research-analytics/experiments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_DATA"))
                .andExpect(jsonPath("$.data.completionRatePct").doesNotExist());

        // 2. Invalid date range (> 365 days) -> 400 Bad Request
        mockMvc.perform(get("/admin/fraud/research-analytics/trends")
                        .param("startDate", "2024-01-01T00:00:00Z")
                        .param("endDate", "2026-01-01T00:00:00Z"))
                .andExpect(status().isBadRequest());

        // 3. Seed one dataset version and verify aggregation + timeline + trends
        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-s15-agg")
                .exportChecksum("chk-s15")
                .methodology("test")
                .createdBy("admin")
                .classDistributionJson("{}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .leakageStatus("PASSED")
                .readinessStatus("NOT_READY")
                .eligibleCount(12)
                .build());

        mockMvc.perform(get("/admin/fraud/research-analytics/datasets").param("datasetVersion", "ds-s15-agg"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("AVAILABLE"))
                .andExpect(jsonPath("$.data.totalDatasetVersions").value(1))
                .andExpect(jsonPath("$.data.totalEligibleRows").value(12));

        mockMvc.perform(get("/admin/fraud/research-analytics/models")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/fraud/research-analytics/governance")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/fraud/research-analytics/reproducibility")).andExpect(status().isOk());
        mockMvc.perform(get("/admin/fraud/research-analytics/monitoring")).andExpect(status().isOk());

        mockMvc.perform(get("/admin/fraud/research-analytics/activity")
                        .param("category", "DATASET")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1));

        mockMvc.perform(get("/admin/fraud/research-analytics/trends"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataClassification").value("OBSERVED_HISTORICAL_DATA"));
    }
}
