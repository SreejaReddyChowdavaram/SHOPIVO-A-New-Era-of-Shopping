package com.securecommerce.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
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
class Sprint16ResearchInsightsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private FraudAuditLogRepository auditLogRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint16InsightEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/research-insights")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-insights/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-insights/rules")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/research-insights/generate")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s16_admin@shopivo.test", roles = "ADMIN")
    void insightGenerationDeduplicationLifecycleAndAuditWork() throws Exception {
        long beforeAudit = auditLogRepository.count();

        // 1. Rules catalog
        mockMvc.perform(get("/admin/fraud/research-insights/rules"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(8));

        // 2. Generate insights (empty trusted labels -> INS-R03 detected)
        mockMvc.perform(post("/admin/fraud/research-insights/generate"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.liveMlActive").value(false));

        MvcResult list1 = mockMvc.perform(get("/admin/fraud/research-insights"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1))
                .andReturn();
        String insightId = objectMapper.readTree(list1.getResponse().getContentAsString())
                .path("data").path("content").get(0).path("insightId").asText();

        // 3. Re-generate -> duplicate prevented, occurrenceCount incremented to 2
        mockMvc.perform(post("/admin/fraud/research-insights/generate"))
                .andExpect(status().isOk());

        mockMvc.perform(get("/admin/fraud/research-insights/" + insightId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.occurrenceCount").value(2));

        // 4. Acknowledge -> Dismiss requires mandatory reason -> Resolve
        mockMvc.perform(post("/admin/fraud/research-insights/" + insightId + "/acknowledge")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Investigating label pipeline\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("ACKNOWLEDGED"));

        mockMvc.perform(post("/admin/fraud/research-insights/" + insightId + "/dismiss")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/admin/fraud/research-insights/" + insightId + "/resolve")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reason\":\"Verified workflow\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("RESOLVED"));

        mockMvc.perform(get("/admin/fraud/research-insights/history").param("insightId", insightId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(3));

        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(beforeAudit + 3);
    }
}
