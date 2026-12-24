package com.securecommerce.platform;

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
class Sprint11InfrastructureIntegrityIntegrationTest {

    @Autowired private MockMvc mockMvc;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerDeniedFromInfrastructureIntegrityEndpoint() throws Exception {
        mockMvc.perform(get("/admin/fraud/infrastructure-integrity")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin_s11@shopivo.test", roles = "ADMIN")
    void infrastructureIntegrityAndPaginationGuardrailsWork() throws Exception {
        mockMvc.perform(get("/admin/fraud/infrastructure-integrity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.mlInferenceStatus").value("DISABLED"))
                .andExpect(jsonPath("$.data.mlScoringServiceStatus").value("DISABLED"))
                .andExpect(jsonPath("$.data.shadowModeEnabled").value(false))
                .andExpect(jsonPath("$.data.ruleEngineAuthoritative").value(true))
                .andExpect(jsonPath("$.data.featureManifestStatus").value("VERIFIED"));

        // Invalid sortBy rejected safely with 400 Bad Request
        mockMvc.perform(get("/admin/fraud/adjudication/queue").param("sortBy", "invalid_sql_col"))
                .andExpect(status().isBadRequest());

        // Oversized page clamped safely to 100
        mockMvc.perform(get("/admin/fraud/adjudication/queue").param("size", "500"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.page.size").value(100));
    }
}
