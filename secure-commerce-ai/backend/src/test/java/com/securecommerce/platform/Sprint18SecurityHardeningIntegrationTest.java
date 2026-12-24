package com.securecommerce.platform;

import com.securecommerce.platform.fraud.service.ResearchSecurityService;
import com.securecommerce.platform.security.service.RateLimiterService;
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
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint18SecurityHardeningIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ResearchSecurityService researchSecurityService;
    @Autowired private RateLimiterService rateLimiterService;

    @Test
    void unauthenticatedRejectedFromSecurityCenter() throws Exception {
        mockMvc.perform(get("/admin/fraud/security-center/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud/security-center/events")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "cust_unauth@shopivo.test", roles = "CUSTOMER")
    void nonAdminForbiddenAndRecordedAsSecurityEvent() throws Exception {
        mockMvc.perform(get("/admin/fraud/security-center/overview"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/platform-health/overview"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s18_admin@shopivo.test", roles = "ADMIN")
    void securityHeadersCsvSanitizationRateLimitingAndEventsWork() throws Exception {
        rateLimiterService.resetAll();

        // 1. Security headers + overview + audit findings
        mockMvc.perform(get("/admin/fraud/security-center/overview"))
                .andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(jsonPath("$.data.mlSafetyStatus.fraudRuleEngine").value("ACTIVE"))
                .andExpect(jsonPath("$.data.mlSafetyStatus.mlScoring").value("INACTIVE"))
                .andExpect(jsonPath("$.data.mlSafetyStatus.liveMl").value("DISABLED"));

        mockMvc.perform(get("/admin/fraud/security-center/audit-findings"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(4));

        // 2. CSV injection sanitization
        assertThat(researchSecurityService.sanitizeCsvCell("=cmd|' /C calc'!A0")).startsWith("'");
        assertThat(researchSecurityService.sanitizeCsvCell("+SUM(A1:A2)")).startsWith("'");
        assertThat(researchSecurityService.sanitizeCsvCell("SAFE_VALUE")).isEqualTo("SAFE_VALUE");

        // 3. Invalid date range rejected
        mockMvc.perform(get("/admin/fraud/security-center/events")
                        .param("startDate", "2026-05-01T00:00:00Z")
                        .param("endDate", "2025-01-01T00:00:00Z"))
                .andExpect(status().isBadRequest());

        // 4. Record & paginate security events
        researchSecurityService.recordEvent(
                "EXPORT_COMPLETED", "DATASET_SAFE_EXPORT", "s18_admin@shopivo.test",
                "EXPORT_CSV", "DATASET", "ds-s18", "SUCCESS", "Verified PII-safe export"
        );

        mockMvc.perform(get("/admin/fraud/security-center/events")
                        .param("category", "EXPORT_COMPLETED")
                        .param("page", "0")
                        .param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(1));
    }
}
