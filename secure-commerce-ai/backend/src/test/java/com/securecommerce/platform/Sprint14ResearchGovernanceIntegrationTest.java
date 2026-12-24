package com.securecommerce.platform;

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
class Sprint14ResearchGovernanceIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;
    @Autowired private FraudAuditLogRepository auditLogRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint14GovernanceEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/research-governance/policies")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-governance/assessments")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research-governance/lineage")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/research-governance/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-1\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s14_admin@shopivo.test", roles = "ADMIN")
    void policyQualityGateAssessmentLineageReproducibilityAndRemediationWork() throws Exception {
        long beforeAudit = auditLogRepository.count();

        // 1. Validate invalid policy -> valid=false; save valid policy
        mockMvc.perform(post("/admin/fraud/research-governance/policies/validate")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyName\":\"\",\"policyVersion\":\"1.0.0\",\"minSamples\":0}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(false));

        mockMvc.perform(post("/admin/fraud/research-governance/policies")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"policyName\":\"Standard Policy\",\"policyVersion\":\"1.0.0\",\"minSamples\":50,\"minPositiveSamples\":10,\"minNegativeSamples\":20}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.policyVersion").value("1.0.0"));

        // 2. Assess empty dataset -> INCOMPLETE, never authorizes live ML
        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-s14-empty")
                .exportChecksum("chk-s14")
                .methodology("test")
                .createdBy("admin")
                .classDistributionJson("{}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .leakageStatus("PASSED")
                .readinessStatus("NOT_READY")
                .eligibleCount(0)
                .build());

        mockMvc.perform(post("/admin/fraud/research-governance/assess")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-s14-empty\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.decisionStatus").value("INCOMPLETE"))
                .andExpect(jsonPath("$.data.authorizesDeployment").value(false))
                .andExpect(jsonPath("$.data.authorizesLiveMl").value(false));

        mockMvc.perform(get("/admin/fraud/research-governance/lineage").param("datasetVersion", "ds-s14-empty"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.complete").value(false))
                .andExpect(jsonPath("$.data.piiExcluded").value(true));

        mockMvc.perform(get("/admin/fraud/research-governance/reproducibility").param("datasetVersion", "ds-s14-empty"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.verificationStatus").value("INCOMPLETE_REPRODUCIBILITY_EVIDENCE"));

        mockMvc.perform(get("/admin/fraud/research-governance/remediation").param("datasetVersion", "ds-s14-empty"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true));

        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(beforeAudit + 2);
    }
}
