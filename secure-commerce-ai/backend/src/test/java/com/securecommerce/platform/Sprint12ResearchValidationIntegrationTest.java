package com.securecommerce.platform;

import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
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
class Sprint12ResearchValidationIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudAuditLogRepository auditLogRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint12ValidationEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/research-validation/dataset-sufficiency")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-validation/confidence")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-validation/robustness")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-validation/decision-report")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/research-validation/workload-estimate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flaggedRate\":0.05,\"precision\":0.5}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s12_admin@shopivo.test", roles = "ADMIN")
    void validationApisReportHonestEmptyStatesValidateBoundsAndAuditDecisions() throws Exception {
        long beforeAudit = auditLogRepository.count();

        mockMvc.perform(get("/admin/fraud/research-validation/dataset-sufficiency"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_DATA"))
                .andExpect(jsonPath("$.data.advisoryOnly").value(true));

        mockMvc.perform(get("/admin/fraud/research-validation/confidence"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INSUFFICIENT_DATA"));

        mockMvc.perform(get("/admin/fraud/research-validation/robustness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("INSUFFICIENT_RUNS"))
                .andExpect(jsonPath("$.data.stabilityScore").doesNotExist());

        mockMvc.perform(get("/admin/fraud/research-validation/operating-points"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("NO_EXPERIMENTS"))
                .andExpect(jsonPath("$.data.optimizationPartition").value("VALIDATION_ONLY"));

        mockMvc.perform(get("/admin/fraud/research-validation/rule-vs-ml"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("REFUSED_INSUFFICIENT_GROUND_TRUTH"));

        // Invalid workload bounds -> 400
        mockMvc.perform(post("/admin/fraud/research-validation/workload-estimate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flaggedRate\":1.5,\"precision\":0.5}"))
                .andExpect(status().isBadRequest());

        // Valid workload estimate -> HYPOTHETICAL_RESEARCH_ESTIMATES + audited
        mockMvc.perform(post("/admin/fraud/research-validation/workload-estimate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"flaggedRate\":0.05,\"precision\":0.6,\"dailyTxVolume\":10000,\"avgReviewMinutes\":8,\"workHoursPerDay\":7.5,\"reviewersAvailable\":5}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.label").value("HYPOTHETICAL_RESEARCH_ESTIMATES"))
                .andExpect(jsonPath("$.data.isHypothetical").value(true))
                .andExpect(jsonPath("$.data.projectedDailyAlerts").value(500.0));

        // Decision report -> INSUFFICIENT_DATA, never authorizes shadow mode
        mockMvc.perform(get("/admin/fraud/research-validation/decision-report"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overallResearchStatus").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.authorizesShadowMode").value(false))
                .andExpect(jsonPath("$.data.liveMlActive").value(false));

        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(beforeAudit + 2);
    }
}
