package com.securecommerce.platform;

import com.securecommerce.platform.fraud.repository.FraudDeploymentReadinessAssessmentRepository;
import com.securecommerce.platform.fraud.repository.FraudReleaseRiskFindingRepository;
import com.securecommerce.platform.fraud.service.DeploymentReadinessService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint20DeploymentReadinessIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private DeploymentReadinessService deploymentReadinessService;
    @Autowired private FraudDeploymentReadinessAssessmentRepository assessmentRepository;
    @Autowired private FraudReleaseRiskFindingRepository riskFindingRepository;

    @Test
    void unauthenticatedAndNonAdminRejected() throws Exception {
        mockMvc.perform(get("/admin/fraud/deployment-readiness/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/admin/fraud/deployment-readiness/assess")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "cust@shopivo.test", roles = "CUSTOMER")
    void customerRoleForbiddenFromDeploymentReadiness() throws Exception {
        mockMvc.perform(get("/admin/fraud/deployment-readiness/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/deployment-readiness/config-inventory")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/deployment-readiness/assess")).andExpect(status().isForbidden());
    }

    @Test
    void configurationValidatorDetectsMissingPlaceholderAndUnsafeSettings() {
        Map<String, Object> bad = deploymentReadinessService.validateConfigurationValues(Map.of(
                "spring.profiles.active", "prod",
                "spring.datasource.url", "",
                "app.jwt.secret", "ThisIsAPlaceholderSecretThatMustBeReplacedInProductionWithA256BitKey",
                "spring.jpa.hibernate.ddl-auto", "update",
                "fraud.ml.inference.enabled", "true"
        ));
        assertThat(bad.get("valid")).isEqualTo(false);
        @SuppressWarnings("unchecked")
        Map<String, Integer> counts = (Map<String, Integer>) bad.get("counts");
        assertThat(counts.get("FAIL")).isEqualTo(4);

        Map<String, Object> good = deploymentReadinessService.validateConfigurationValues(Map.of(
                "spring.profiles.active", "prod",
                "spring.datasource.url", "jdbc:postgresql://db.internal:5432/securecommerce",
                "app.jwt.secret", "A_Strong_Externalized_256Bit_Random_Signing_Secret_Value_123456",
                "spring.jpa.hibernate.ddl-auto", "validate",
                "fraud.ml.inference.enabled", "false"
        ));
        assertThat(good.get("valid")).isEqualTo(true);
    }

    @Test
    @WithMockUser(username = "s20_admin@shopivo.test", roles = "ADMIN")
    void allDeploymentReadinessEndpointsAndEvidenceExportWorkSafely() throws Exception {
        // Overview & Sub-panels
        mockMvc.perform(get("/admin/fraud/deployment-readiness/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.deploymentAuthorized").value(false))
                .andExpect(jsonPath("$.data.mlSafety.fraudRuleEngine").value("ACTIVE"))
                .andExpect(jsonPath("$.data.mlSafety.mlScoring").value("INACTIVE"));

        mockMvc.perform(get("/admin/fraud/deployment-readiness/config-inventory"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.secretsRedacted").value(true))
                .andExpect(jsonPath("$.data.items").isArray());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/config-drift"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.secretsExposed").value(false))
                .andExpect(jsonPath("$.data.drifts").isArray());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/security-readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checks").isArray());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/dependencies"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.java.springBootVersion").exists());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/migrations"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalSqlScriptsFound").isNumber());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/api-compatibility"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.checks").isArray());

        // Run & persist assessment
        Map<String, Object> assessment = deploymentReadinessService.runAssessment("s20_admin@shopivo.test", "127.0.0.1");
        String assessmentId = String.valueOf(assessment.get("assessmentId"));
        assertThat(assessmentRepository.findByAssessmentId(assessmentId)).isPresent();
        assertThat(riskFindingRepository.findByAssessmentIdOrderByCreatedAtAsc(assessmentId)).isNotEmpty();

        mockMvc.perform(get("/admin/fraud/deployment-readiness/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].assessmentId").value(assessmentId));

        mockMvc.perform(get("/admin/fraud/deployment-readiness/risk-findings").param("assessmentId", assessmentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content").isArray());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/evidence/" + assessmentId + "/export"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reportType").value("SHOPIVO_SPRINT20_RELEASE_READINESS_EVIDENCE"))
                .andExpect(jsonPath("$.data.deploymentAuthorized").value(false))
                .andExpect(jsonPath("$.data.secretsRedacted").value(true))
                .andExpect(jsonPath("$.data.piiFree").value(true))
                .andExpect(jsonPath("$.data.evidenceChecksum").exists());
    }
}
