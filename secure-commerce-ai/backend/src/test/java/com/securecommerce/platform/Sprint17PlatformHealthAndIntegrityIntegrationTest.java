package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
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
class Sprint17PlatformHealthAndIntegrityIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;
    @Autowired private FraudAuditLogRepository auditLogRepository;

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint17PlatformHealthEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/platform-health/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/platform-health/integrity/runs")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/platform-health/integrity/findings")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/platform-health/integrity/run")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s17_admin@shopivo.test", roles = "ADMIN")
    void readOnlyIntegrityValidationSqlGroupByAnalyticsAndHealthStatusWork() throws Exception {
        long beforeAudit = auditLogRepository.count();

        // 1. Seed a dataset missing featureManifestChecksum to verify read-only integrity detection
        datasetVersionRepository.save(FraudDatasetVersion.builder()
                .datasetVersion("ds-s17-int")
                .exportChecksum("chk-s17")
                .methodology("test")
                .createdBy("admin")
                .classDistributionJson("{}")
                .exclusionSummaryJson("{}")
                .dataQualityJson("{}")
                .leakageStatus("PASSED")
                .readinessStatus("NOT_READY")
                .eligibleCount(5)
                .build());

        // 2. Verify SQL GROUP BY mode on Sprint 15 dataset analytics
        mockMvc.perform(get("/admin/fraud/research-analytics/datasets"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.aggregationMode").value("SQL_GROUP_BY"))
                .andExpect(jsonPath("$.data.totalDatasetVersions").value(1));

        // 3. Run read-only integrity validation -> detects LINEAGE_GAP without modifying dataset
        mockMvc.perform(post("/admin/fraud/platform-health/integrity/run"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.overallStatus").value("WARNINGS"))
                .andExpect(jsonPath("$.data.mediumCount").value(1));

        mockMvc.perform(get("/admin/fraud/platform-health/integrity/findings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1));

        // 4. Platform health overview confirms ML remains inactive & rule engine active
        mockMvc.perform(get("/admin/fraud/platform-health/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.platformStatus.fraudRuleEngine").value("ACTIVE"))
                .andExpect(jsonPath("$.data.platformStatus.mlScoring").value("INACTIVE"))
                .andExpect(jsonPath("$.data.platformStatus.liveMl").value("DISABLED"))
                .andExpect(jsonPath("$.data.platformStatus.shadowMl").value("DISABLED"));

        assertThat(auditLogRepository.count()).isGreaterThanOrEqualTo(beforeAudit + 1);
    }
}
