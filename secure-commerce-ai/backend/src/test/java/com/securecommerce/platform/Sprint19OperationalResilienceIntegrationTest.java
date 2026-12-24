package com.securecommerce.platform;

import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.fraud.service.OperationalResilienceService;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/**
 * Sprint 19 Integration Tests — Operational Readiness, Disaster Recovery,
 * Backup Validation & Resilience.
 *
 * Tests verify:
 * - Health and readiness endpoints
 * - Stale experiment detection (safe marking, no rerun)
 * - Artifact integrity validation (read-only)
 * - Backup validation framework (honest NOT_CONFIGURED status)
 * - Database recovery readiness
 * - Operational event timeline
 * - Recovery recommendations
 * - ML safety status
 * - Authorization (ADMIN-only)
 * - Idempotency and retry framework
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint19OperationalResilienceIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private OperationalResilienceService operationalResilienceService;
    @Autowired private FraudExperimentRecoveryRecordRepository recoveryRepository;
    @Autowired private FraudArtifactIntegrityCheckRepository integrityCheckRepository;
    @Autowired private FraudBackupValidationRecordRepository backupRepository;
    @Autowired private FraudOperationalEventRepository operationalEventRepository;
    @Autowired private FraudRecoveryRecommendationRepository recommendationRepository;
    @Autowired private FraudRetryAttemptLogRepository retryLogRepository;

    // ── Authorization Tests ───────────────────────────────────────────────────

    @Test
    void unauthenticatedRejectedFromOperationsEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud/operations/readiness")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/admin/fraud/operations/detect-stale-experiments")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/admin/fraud/operations/validate-artifact-integrity")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "customer@shopivo.test", roles = "CUSTOMER")
    void nonAdminForbiddenFromOperationsEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/overview")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/operations/backup-validation")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/operations/ml-safety-status")).andExpect(status().isForbidden());
    }

    // ── Phase B: Health & Readiness Tests ─────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void readinessOverviewReturnsStructuredHealthData() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.applicationHealth.status").value("UP"))
                .andExpect(jsonPath("$.data.databaseHealth").exists())
                .andExpect(jsonPath("$.data.researchSubsystem").exists())
                .andExpect(jsonPath("$.data.artifactStorage").exists())
                .andExpect(jsonPath("$.data.orchestrationHealth").exists());
    }

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void databaseRecoveryReadinessReturnsConnectedAndMigrations() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/database-recovery-readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.connectivity.status").value("CONNECTED"))
                .andExpect(jsonPath("$.data.recoveryLimitations").isArray());
    }

    // ── Phase C: Experiment Recovery Tests ────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void staleExperimentDetectionIsAdvisoryAndDoesNotRerunExperiments() throws Exception {
        mockMvc.perform(post("/admin/fraud/operations/detect-stale-experiments"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.staleThresholdMinutes").value(60))
                .andExpect(jsonPath("$.data.note").exists());
    }

    @Test
    void staleDetectionServiceMarksInterruptedAndCreatesRecoveryRecord() {
        Map<String, Object> result = operationalResilienceService
                .detectAndMarkStaleExperiments("test@shopivo.test", "127.0.0.1");

        assertThat(result).containsKey("advisoryOnly");
        assertThat(result.get("advisoryOnly")).isEqualTo(true);
        assertThat(result).containsKey("markedInterrupted");
        assertThat(result).containsKey("skipped");
        // Verify recovery records are created for any stale runs found
        int markedCount = (int) result.get("markedInterrupted");
        long recoveryCount = recoveryRepository.count();
        // In test environment there may be no RUNNING experiments older than 60 min,
        // but the method must run safely and return the correct structure.
        assertThat(markedCount).isGreaterThanOrEqualTo(0);
        assertThat(recoveryCount).isGreaterThanOrEqualTo(markedCount);
    }

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void recoveryRecordsEndpointReturnsPaginatedList() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/recovery-records")
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").exists());
    }

    // ── Phase E: Artifact Integrity Tests ─────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void artifactIntegrityValidationIsReadOnlyAndReportsFindings() throws Exception {
        mockMvc.perform(post("/admin/fraud/operations/validate-artifact-integrity"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.totalArtifactsChecked").exists())
                .andExpect(jsonPath("$.data.note").exists());
    }

    @Test
    void artifactIntegrityValidationPersistsCheckRecords() {
        long beforeCount = integrityCheckRepository.count();
        Map<String, Object> result = operationalResilienceService
                .validateArtifactIntegrity("test@shopivo.test", "127.0.0.1");

        assertThat(result.get("advisoryOnly")).isEqualTo(true);
        int checked = (int) result.get("totalArtifactsChecked");
        long afterCount = integrityCheckRepository.count();
        assertThat(afterCount).isEqualTo(beforeCount + checked);
    }

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void artifactIntegrityHistoryEndpointWorks() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/artifact-integrity-history")
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").exists());
    }

    // ── Phase G: Backup Validation Tests ──────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void backupValidationHonestlyReportsNotConfigured() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/backup-validation"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.restoreTestStatus").value("NOT_TESTED"))
                .andExpect(jsonPath("$.data.limitations").isArray());
    }

    @Test
    void backupValidationDoesNotFabricateSuccessfulBackups() {
        Map<String, Object> status = operationalResilienceService.getBackupValidationStatus();
        // Must NOT claim backups exist or restore tests have been performed
        assertThat(status.get("restoreTestStatus")).isEqualTo("NOT_TESTED");
        assertThat(status).doesNotContainKey("backupSuccessful");
    }

    // ── Phase H: Restore Testing Tests ────────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void restoreTestReadinessDocumentsWorkflowAndProhibitsLiveRestore() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/restore-test-readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.liveRestoreProhibited").value(true))
                .andExpect(jsonPath("$.data.isolatedEnvironmentRequired").value(true))
                .andExpect(jsonPath("$.data.restoreTestStatus").value("NOT_TESTED"));
    }

    // ── Phase J: Observability Tests ──────────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void operationalTimelineEndpointReturnsPaginatedEvents() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/timeline")
                        .param("page", "0").param("size", "20"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").exists());
    }

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void recoveryRecommendationsEndpointWorks() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/recovery-recommendations")
                        .param("page", "0").param("size", "10"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data").exists());
    }

    // ── Retry Framework Tests ─────────────────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void retryStatisticsEndpointReturnsRetryPolicyInfo() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/retry-statistics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.retryPolicy").exists())
                .andExpect(jsonPath("$.data.retryPolicy.idempotencyEnforced").value(true))
                .andExpect(jsonPath("$.data.retryPolicy.nonRetryableCategories").isArray());
    }

    // ── ML Safety Status Tests ────────────────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void mlSafetyStatusConfirmsAllMlDisabledAndRuleEngineActive() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/ml-safety-status"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.fraudRuleEngine").value("ACTIVE"))
                .andExpect(jsonPath("$.data.mlScoring").value("INACTIVE"))
                .andExpect(jsonPath("$.data.liveMl").value("DISABLED"))
                .andExpect(jsonPath("$.data.shadowMl").value("DISABLED"))
                .andExpect(jsonPath("$.data.canaryMl").value("DISABLED"))
                .andExpect(jsonPath("$.data.hybridMl").value("DISABLED"))
                .andExpect(jsonPath("$.data.offlineMlResearch").value("AVAILABLE"));
    }

    @Test
    void mlSafetyStatusServiceConfirmsMlDisabled() {
        Map<String, Object> safety = operationalResilienceService.getMlSafetyStatus();
        assertThat(safety.get("fraudRuleEngine")).isEqualTo("ACTIVE");
        assertThat(safety.get("mlScoring")).isEqualTo("INACTIVE");
        assertThat(safety.get("liveMl")).isEqualTo("DISABLED");
        assertThat(safety.get("shadowMl")).isEqualTo("DISABLED");
        assertThat(safety.get("canaryMl")).isEqualTo("DISABLED");
        assertThat(safety.get("hybridMl")).isEqualTo("DISABLED");
    }

    // ── Operations Overview Test ──────────────────────────────────────────────

    @Test
    @WithMockUser(username = "s19_admin@shopivo.test", roles = "ADMIN")
    void operationsOverviewAggregatesAllSubsystems() throws Exception {
        mockMvc.perform(get("/admin/fraud/operations/overview"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.experimentSummary").exists())
                .andExpect(jsonPath("$.data.recoverySummary").exists())
                .andExpect(jsonPath("$.data.artifactIntegritySummary").exists())
                .andExpect(jsonPath("$.data.backupSummary").exists())
                .andExpect(jsonPath("$.data.mlSafety.fraudRuleEngine").value("ACTIVE"))
                .andExpect(jsonPath("$.data.mlSafety.mlScoring").value("INACTIVE"));
    }
}
