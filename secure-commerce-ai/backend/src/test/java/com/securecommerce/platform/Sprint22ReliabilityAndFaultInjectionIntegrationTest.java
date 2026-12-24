package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.fraud.service.*;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.transaction.support.TransactionTemplate;

import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Sprint 22 — Advanced System Reliability, Fault Injection, Negative Testing & Failure Recovery Validation.
 *
 * Isolated test suite: never modifies production data, never activates ML, never touches commerce paths.
 */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint22ReliabilityAndFaultInjectionIntegrationTest {

    private static final String SHA_A = "a".repeat(64);
    private static final String SHA_B = "b".repeat(64);

    @Autowired private MockMvc mockMvc;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;
    @Autowired private FraudExperimentRunRepository runRepository;
    @Autowired private FraudExperimentRecoveryRecordRepository recoveryRepository;
    @Autowired private FraudResearchArtifactRepository artifactRepository;
    @Autowired private FraudModelMetadataRepository modelRepository;
    @Autowired private ExperimentOrchestrationService orchestrationService;
    @Autowired private OperationalResilienceService operationalResilienceService;
    @Autowired private ResearchGovernanceService researchGovernanceService;
    @Autowired private ResearchPlatformHealthService platformHealthService;
    @Autowired private PlatformTransactionManager transactionManager;

    // ── 1. API Fault Injection & Negative Payload Testing ───────────────────

    @Test
    @WithMockUser(username = "s22_admin@shopivo.test", roles = "ADMIN")
    void apiRejectsMalformedJsonInvalidIdsAndMissingFieldsSafely() throws Exception {
        // Malformed JSON -> 400 Bad Request via hardened GlobalExceptionHandler (never 500, no stacktrace)
        mockMvc.perform(post("/admin/fraud/orchestration/configs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{bad-json"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value("Malformed or unreadable request payload."));

        // Missing required fields / unsafe datasetVersion -> 400 Bad Request
        mockMvc.perform(post("/admin/fraud/orchestration/configs")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"experimentName\":\"\",\"datasetVersion\":\"../etc/passwd\",\"algorithm\":\"invalid_algo\"}"))
                .andExpect(status().isBadRequest());

        // Non-existent resource IDs -> 404 / 400 safely
        mockMvc.perform(get("/admin/fraud/orchestration/runs/RUN-DOES-NOT-EXIST"))
                .andExpect(status().isNotFound());

        mockMvc.perform(get("/admin/fraud/deployment-readiness/evidence/DEP-NONEXISTENT/export"))
                .andExpect(status().isBadRequest());
    }

    // ── 2. Authorization Negative Testing (CUSTOMER / SELLER / UNAUTH) ──────

    @Test
    void unauthenticatedRejectedFromAllResearchSubsystems() throws Exception {
        mockMvc.perform(get("/admin/fraud/orchestration/runs")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud/operations/overview")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud/deployment-readiness/overview")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "s22_seller@shopivo.test", roles = "SELLER")
    void sellerRoleForbiddenFromAdminResearchEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/overview")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/operations/detect-stale-experiments")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/deployment-readiness/assess")).andExpect(status().isForbidden());
    }

    // ── 3. Optimistic Locking (@Version) & Concurrency Fault Testing ────────

    @Test
    void optimisticLockingDetectsStaleEntityConcurrentUpdate() {
        String runId = "RUN-OL-" + UUID.randomUUID().toString().substring(0, 8);
        FraudExperimentRun initial = runRepository.saveAndFlush(FraudExperimentRun.builder()
                .runId(runId)
                .configId("CFG-OL")
                .configChecksum(SHA_A)
                .datasetVersion("ds-ol")
                .algorithm("random_forest")
                .status("QUEUED")
                .createdBy("s22_test")
                .build());

        // Simulate stale copy holding version 0 while DB moves to version 1
        FraudExperimentRun staleCopy = FraudExperimentRun.builder()
                .id(initial.getId())
                .runId(initial.getRunId())
                .configId(initial.getConfigId())
                .configChecksum(initial.getConfigChecksum())
                .datasetVersion(initial.getDatasetVersion())
                .algorithm(initial.getAlgorithm())
                .status("RUNNING")
                .createdBy(initial.getCreatedBy())
                .version(0L)
                .build();

        initial.setStatus("CANCELLED");
        runRepository.saveAndFlush(initial); // advances version to 1

        assertThatThrownBy(() -> runRepository.saveAndFlush(staleCopy))
                .isInstanceOf(OptimisticLockingFailureException.class);
    }

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void concurrentIdempotentBatchCreationWithBarrierProducesSingleBatch() throws Exception {
        String dsVer = "ds-s22-conc-" + UUID.randomUUID().toString().substring(0, 6);
        // Commit isolated setup in separate transaction so worker threads can read it, then clean up
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        String configId = tx.execute(status -> {
            datasetVersionRepository.save(FraudDatasetVersion.builder()
                    .datasetVersion(dsVer)
                    .exportChecksum(SHA_A)
                    .featureManifestChecksum(SHA_B)
                    .methodology("GROUP_CHRONOLOGICAL")
                    .createdBy("s22_admin")
                    .classDistributionJson("{\"fraud\":10,\"legitimate\":40}")
                    .exclusionSummaryJson("{}")
                    .dataQualityJson("{}")
                    .leakageStatus("PASSED")
                    .readinessStatus("READY")
                    .eligibleCount(50)
                    .build());
            Map<String, Object> cfg = orchestrationService.createConfig(Map.of(
                    "experimentName", "Concurrency Barrier Test",
                    "datasetVersion", dsVer,
                    "algorithm", "random_forest",
                    "evaluationStrategy", "GROUP_CHRONOLOGICAL",
                    "randomSeed", 42
            ), "s22_admin@shopivo.test", "127.0.0.1");
            return String.valueOf(cfg.get("configId"));
        });

        String idemKey = "idem-s22-" + UUID.randomUUID().toString().substring(0, 6);
        int threads = 3;
        CyclicBarrier barrier = new CyclicBarrier(threads);
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        List<Future<String>> futures = new ArrayList<>();
        AtomicInteger failures = new AtomicInteger(0);

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                barrier.await(5, TimeUnit.SECONDS);
                try {
                    Map<String, Object> b = orchestrationService.createBatch(
                            Map.of("configIds", List.of(configId), "idempotencyKey", idemKey),
                            "s22_admin@shopivo.test", "127.0.0.1");
                    return String.valueOf(b.get("batchId"));
                } catch (Exception e) {
                    failures.incrementAndGet();
                    return "CONFLICT";
                }
            }));
        }

        Set<String> batchIds = new HashSet<>();
        for (Future<String> f : futures) {
            String res = f.get(10, TimeUnit.SECONDS);
            if (!"CONFLICT".equals(res)) batchIds.add(res);
        }
        pool.shutdownNow();

        // Either all threads returned the same idempotent batchId or concurrent unique-key insert conflicted safely:
        // at most 1 distinct batchId was ever created.
        assertThat(batchIds).hasSize(1);
    }

    // ── 4. Transaction Rollback Fault Injection ─────────────────────────────

    @Test
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    void transactionRollbackLeavesZeroPartialWritesOnForcedFailure() {
        String dsVer = "ds-s22-tx-" + UUID.randomUUID().toString().substring(0, 6);
        TransactionTemplate tx = new TransactionTemplate(transactionManager);
        tx.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> tx.execute(status -> {
            datasetVersionRepository.save(FraudDatasetVersion.builder()
                    .datasetVersion(dsVer)
                    .exportChecksum(SHA_A)
                    .methodology("test")
                    .createdBy("s22_test")
                    .classDistributionJson("{}")
                    .exclusionSummaryJson("{}")
                    .dataQualityJson("{}")
                    .leakageStatus("PASSED")
                    .readinessStatus("READY")
                    .eligibleCount(10)
                    .build());
            throw new IllegalStateException("Injected mid-transaction fault");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(datasetVersionRepository.findByDatasetVersion(dsVer)).isEmpty();
    }

    // ── 5. Orchestration Interruption, Retry Limit & Recovery Validation ────

    @Test
    void orchestrationRetryLimitsAndNonRetryableCategoriesEnforced() {
        String nonRetryRunId = "RUN-NR-" + UUID.randomUUID().toString().substring(0, 6);
        runRepository.save(FraudExperimentRun.builder()
                .runId(nonRetryRunId)
                .configId("CFG-NR")
                .configChecksum(SHA_A)
                .datasetVersion("ds-nr")
                .algorithm("random_forest")
                .status("FAILED")
                .failureCategory("VALIDATION_FAILED")
                .retryEligible(false)
                .retryCount(0)
                .createdBy("s22_admin")
                .build());

        assertThatThrownBy(() -> orchestrationService.retryRun(nonRetryRunId, "s22_admin@shopivo.test", "127.0.0.1"))
                .hasMessageContaining("not eligible for retry");

        String exhaustedRunId = "RUN-EX-" + UUID.randomUUID().toString().substring(0, 6);
        runRepository.save(FraudExperimentRun.builder()
                .runId(exhaustedRunId)
                .configId("CFG-EX")
                .configChecksum(SHA_A)
                .datasetVersion("ds-ex")
                .algorithm("random_forest")
                .status("FAILED")
                .retryEligible(true)
                .retryCount(3)
                .createdBy("s22_admin")
                .build());

        assertThatThrownBy(() -> orchestrationService.retryRun(exhaustedRunId, "s22_admin@shopivo.test", "127.0.0.1"))
                .hasMessageContaining("Maximum retry limit");
    }

    @Test
    void staleExperimentRecoveryMarksInterruptedWithoutAutoRerunAndRespectsLimit() {
        String staleRunId = "RUN-S22-STALE-" + UUID.randomUUID().toString().substring(0, 6);
        runRepository.save(FraudExperimentRun.builder()
                .runId(staleRunId)
                .configId("CFG-STALE")
                .configChecksum(SHA_A)
                .datasetVersion("ds-stale")
                .algorithm("random_forest")
                .status("RUNNING")
                .startedAt(Instant.now().minus(120, ChronoUnit.MINUTES))
                .createdBy("s22_admin")
                .build());

        Map<String, Object> first = operationalResilienceService.detectAndMarkStaleExperiments("s22_admin@shopivo.test", "127.0.0.1");
        assertThat((int) first.get("markedInterrupted")).isGreaterThanOrEqualTo(1);
        assertThat(runRepository.findByRunId(staleRunId).orElseThrow().getStatus()).isEqualTo("INTERRUPTED");

        // Second run must NOT duplicate recovery records or rerun the experiment
        int beforeCount = recoveryRepository.findByRunIdOrderByCreatedAtDesc(staleRunId).size();
        operationalResilienceService.detectAndMarkStaleExperiments("s22_admin@shopivo.test", "127.0.0.1");
        int afterCount = recoveryRepository.findByRunIdOrderByCreatedAtDesc(staleRunId).size();
        assertThat(afterCount).isEqualTo(beforeCount);
    }

    // ── 6. Synthetic Artifact Fault Injection (Missing & Checksum Mismatch) ─

    @Test
    void syntheticArtifactMissingAndChecksumMismatchDetectedReadOnly() throws Exception {
        Path tempFile = Files.createTempFile("shopivo-s22-art-", ".json");
        try {
            Files.writeString(tempFile, "{\"synthetic\":true}");

            String missingArtId = "ART-MISS-" + UUID.randomUUID().toString().substring(0, 6);
            String mismatchArtId = "ART-MISM-" + UUID.randomUUID().toString().substring(0, 6);

            artifactRepository.save(FraudResearchArtifact.builder()
                    .artifactId(missingArtId)
                    .runId("RUN-SYNTH")
                    .artifactType("MODEL_CARD")
                    .artifactPath("nonexistent/path/" + missingArtId + ".json")
                    .sha256Checksum(SHA_A)
                    .sizeBytes(10)
                    .createdBy("s22_admin")
                    .build());

            artifactRepository.save(FraudResearchArtifact.builder()
                    .artifactId(mismatchArtId)
                    .runId("RUN-SYNTH")
                    .artifactType("MODEL_CARD")
                    .artifactPath(tempFile.toAbsolutePath().toString())
                    .sha256Checksum(SHA_B) // deliberate mismatch
                    .sizeBytes(Files.size(tempFile))
                    .createdBy("s22_admin")
                    .build());

            Map<String, Object> res = operationalResilienceService.validateArtifactIntegrity("s22_admin@shopivo.test", "127.0.0.1");
            assertThat((int) res.get("missing")).isGreaterThanOrEqualTo(1);
            assertThat((int) res.get("checksumMismatch")).isGreaterThanOrEqualTo(1);
            assertThat(Files.exists(tempFile)).isTrue(); // read-only: temp file untouched
        } finally {
            Files.deleteIfExists(tempFile);
        }
    }

    // ── 7. Research Governance Negative & ML Safety Invariant Check ─────────

    @Test
    void researchGovernanceRejectsInvalidPolicyAndDetectsMlSafetyViolation() {
        Map<String, Object> invalidPolicy = researchGovernanceService.validatePolicy(Map.of(
                "policyName", "",
                "policyVersion", "",
                "minSamples", 0,
                "minLabelCoveragePct", 150.0
        ));
        assertThat(invalidPolicy.get("valid")).isEqualTo(false);

        // Verify cross-module integrity detects an unsafe non-INACTIVE model if ever present
        String badModelId = "mdl-unsafe-" + UUID.randomUUID().toString().substring(0, 6);
        modelRepository.save(FraudModelMetadata.builder()
                .modelId(badModelId)
                .modelName("Unsafe Test Model")
                .modelVersion("1.0.0")
                .modelType("random_forest")
                .featureSchemaVersion("1.0.0")
                .trainingDatasetVersion("ds-s22")
                .evaluationMetrics("{}")
                .status("ACTIVE") // simulated invariant violation in isolated @Transactional test
                .governanceStatus("REGISTERED")
                .build());

        Map<String, Object> integrity = platformHealthService.runReadOnlyIntegrityValidation("s22_admin@shopivo.test", "127.0.0.1");
        assertThat(integrity.get("overallStatus")).isEqualTo("INTEGRITY_ISSUES");
        assertThat((int) integrity.get("criticalCount")).isGreaterThanOrEqualTo(1);
    }
}
