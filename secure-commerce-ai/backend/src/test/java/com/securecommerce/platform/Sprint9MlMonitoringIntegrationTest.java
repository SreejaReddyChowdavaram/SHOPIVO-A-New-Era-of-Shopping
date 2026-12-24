package com.securecommerce.platform;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = "spring.datasource.url=jdbc:h2:mem:s9_monitoring_isolated;DB_CLOSE_DELAY=-1;MODE=PostgreSQL")
@Transactional
class Sprint9MlMonitoringIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromMonitoringEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/ml-monitoring/summary")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/ml-monitoring/runs/trigger")).andExpect(status().isForbidden());
        mockMvc.perform(put("/admin/fraud/ml-monitoring/config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"psiWarningThreshold\":0.15}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "mon_admin@shopivo.test", roles = "ADMIN")
    void monitoringRunAlertDeduplicationLifecycleAndConfigWork() throws Exception {
        // 1. Trigger manual advisory monitoring run (empty DB -> NO_DATA alert created)
        MvcResult run1 = mockMvc.perform(post("/admin/fraud/ml-monitoring/runs/trigger")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-mon-1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.overallStatus").value("COMPLETED"))
                .andReturn();

        JsonNode runNode = objectMapper.readTree(run1.getResponse().getContentAsString()).path("data");
        String runId = runNode.path("runId").asText();
        assertThat(runId).startsWith("mon_");

        // 2. Trigger second run immediately -> cooldown deduplicates alert
        mockMvc.perform(post("/admin/fraud/ml-monitoring/runs/trigger"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.alertSummary.alertsCreated").value(0));

        // 3. Summary & Runs list
        mockMvc.perform(get("/admin/fraud/ml-monitoring/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.liveInferenceDisabled").value(true))
                .andExpect(jsonPath("$.data.ruleEngineAuthoritative").value(true))
                .andExpect(jsonPath("$.data.totalRuns").value(2));

        mockMvc.perform(get("/admin/fraud/ml-monitoring/runs/" + runId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.runId").value(runId));

        // 4. Alert lifecycle: acknowledge -> resolve -> duplicate acknowledge rejected (409)
        MvcResult alertsRes = mockMvc.perform(get("/admin/fraud/ml-monitoring/alerts"))
                .andExpect(status().isOk())
                .andReturn();
        String alertId = objectMapper.readTree(alertsRes.getResponse().getContentAsString())
                .path("data").path("content").get(0).path("alertId").asText();

        mockMvc.perform(post("/admin/fraud/ml-monitoring/alerts/" + alertId + "/acknowledge"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));

        mockMvc.perform(post("/admin/fraud/ml-monitoring/alerts/" + alertId + "/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"notes\":\"Verified empty dev snapshot\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"));

        mockMvc.perform(post("/admin/fraud/ml-monitoring/alerts/" + alertId + "/acknowledge"))
                .andExpect(status().isConflict());

        // 5. Config update validation
        mockMvc.perform(put("/admin/fraud/ml-monitoring/config")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"psiWarningThreshold\":0.15,\"psiCriticalThreshold\":0.30,\"minSampleSize\":40}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.psiWarningThreshold").value(0.15))
                .andExpect(jsonPath("$.data.minSampleSize").value(40));
    }
}
