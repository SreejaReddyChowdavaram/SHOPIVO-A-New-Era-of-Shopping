package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ExperimentOrchestrationServiceImpl implements ExperimentOrchestrationService {

    private static final int MAX_BATCH_SIZE = 10;
    private static final int MAX_CONCURRENCY = 2;
    private static final int MAX_RETRIES = 3;
    private static final int MAX_ACTIVE_RUNS = 6;
    private static final Pattern SAFE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");

    private static final Set<String> ALLOWED_ALGORITHMS = Set.of(
            "logistic_regression", "decision_tree", "random_forest", "extra_trees",
            "gradient_boosting", "hist_gradient_boosting", "lightgbm", "isolation_forest"
    );

    private static final Set<String> ALLOWED_EVAL_STRATEGIES = Set.of(
            "STRATIFIED", "CHRONOLOGICAL", "GROUP", "GROUP_CHRONOLOGICAL"
    );

    private static final Set<String> NON_RETRYABLE_CATEGORIES = Set.of(
            "VALIDATION_FAILED", "UNSUPPORTED_ALGORITHM", "PERMANENT_DATASET_FAILURE"
    );

    private final FraudExperimentConfigRepository configRepository;
    private final FraudExperimentBatchRepository batchRepository;
    private final FraudExperimentRunRepository runRepository;
    private final FraudResearchArtifactRepository artifactRepository;
    private final FraudResearchEvidenceBundleRepository bundleRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> validateConfig(Map<String, Object> payload) {
        String name = optStr(payload.get("experimentName"), 120);
        String datasetVersion = optStr(payload.get("datasetVersion"), 64);
        String algo = optStr(payload.get("algorithm"), 50);
        String evalStrategy = payload.get("evaluationStrategy") != null
                ? String.valueOf(payload.get("evaluationStrategy")).trim().toUpperCase(Locale.ROOT)
                : "GROUP_CHRONOLOGICAL";

        List<String> errors = new ArrayList<>();
        if (name == null || name.isBlank()) errors.add("experimentName is required (1-120 chars).");
        if (datasetVersion == null || !SAFE_ID_PATTERN.matcher(datasetVersion).matches()) {
            errors.add("datasetVersion must match ^[A-Za-z0-9._-]{3,64}$.");
        }
        if (algo == null || !ALLOWED_ALGORITHMS.contains(algo.toLowerCase(Locale.ROOT))) {
            errors.add("Unsupported algorithm: " + algo);
        }
        if (!ALLOWED_EVAL_STRATEGIES.contains(evalStrategy)) {
            errors.add("Unsupported evaluationStrategy: " + evalStrategy);
        }

        FraudDatasetVersion ds = datasetVersion != null
                ? datasetVersionRepository.findByDatasetVersion(datasetVersion).orElse(null)
                : null;
        if (ds == null) {
            errors.add("Dataset version not found: " + datasetVersion);
        } else {
            if (!"PASSED".equalsIgnoreCase(ds.getLeakageStatus())) {
                errors.add("Dataset failed leakage validation.");
            }
            if (!"READY".equalsIgnoreCase(ds.getReadinessStatus())) {
                errors.add("Dataset readiness status is " + ds.getReadinessStatus() + " (must be READY).");
            }
        }

        String checksum = sha256Hex(toJson(payload));
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("valid", errors.isEmpty());
        res.put("errors", errors);
        res.put("configChecksum", checksum);
        return res;
    }

    @Override
    @Transactional
    public Map<String, Object> createConfig(Map<String, Object> payload, String adminEmail, String ipAddress) {
        Map<String, Object> val = validateConfig(payload);
        if (!Boolean.TRUE.equals(val.get("valid"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid experiment config: " + val.get("errors"));
        }

        String configId = "CFG-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        String actor = sha256Short(adminEmail);
        String algo = String.valueOf(payload.get("algorithm")).trim().toLowerCase(Locale.ROOT);
        String evalStrategy = payload.get("evaluationStrategy") != null
                ? String.valueOf(payload.get("evaluationStrategy")).trim().toUpperCase(Locale.ROOT)
                : "GROUP_CHRONOLOGICAL";
        int seed = payload.get("randomSeed") instanceof Number n ? n.intValue() : 42;

        FraudExperimentConfig entity = FraudExperimentConfig.builder()
                .configId(configId)
                .configVersion("1.0.0")
                .experimentName(String.valueOf(payload.get("experimentName")).trim())
                .researchObjective(optStr(payload.get("researchObjective"), 255) != null
                        ? optStr(payload.get("researchObjective"), 255)
                        : "Offline fraud detection research")
                .description(optStr(payload.get("description"), 2000))
                .datasetVersion(String.valueOf(payload.get("datasetVersion")).trim())
                .featureGroupsJson(toJson(payload.getOrDefault("featureGroups", List.of("core_transaction"))))
                .algorithm(algo)
                .hyperparametersJson(toJson(payload.getOrDefault("hyperparameters", Map.of())))
                .evaluationStrategy(evalStrategy)
                .randomSeed(seed)
                .configJson(toJson(payload))
                .configChecksum(String.valueOf(val.get("configChecksum")))
                .validationStatus("VALIDATED")
                .createdBy(actor)
                .build();

        FraudExperimentConfig saved = configRepository.save(entity);
        recordAudit("ORCH_CONFIG_CREATED", "Created config " + configId, adminEmail, ipAddress);
        return toConfigDto(saved);
    }

    @Override
    public Page<Map<String, Object>> getConfigs(Pageable pageable) {
        return configRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toConfigDto);
    }

    @Override
    @Transactional
    public Map<String, Object> createBatch(Map<String, Object> payload, String adminEmail, String ipAddress) {
        String idemKey = optStr(payload.get("idempotencyKey"), 128);
        if (idemKey != null) {
            Optional<FraudExperimentBatch> existing = batchRepository.findByIdempotencyKey(idemKey);
            if (existing.isPresent()) {
                return toBatchDto(existing.get());
            }
        }

        Object rawIds = payload.get("configIds");
        if (!(rawIds instanceof List<?> idList) || idList.isEmpty() || idList.size() > MAX_BATCH_SIZE) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "configIds must contain between 1 and " + MAX_BATCH_SIZE + " configurations.");
        }

        int maxConc = payload.get("maxConcurrency") instanceof Number n ? n.intValue() : 2;
        int maxRetries = payload.get("maxRetries") instanceof Number n ? n.intValue() : 2;
        if (maxConc < 1 || maxConc > MAX_CONCURRENCY) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "maxConcurrency must be in [1, " + MAX_CONCURRENCY + "]");
        }
        if (maxRetries < 0 || maxRetries > MAX_RETRIES) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "maxRetries must be in [0, " + MAX_RETRIES + "]");
        }

        long activeRuns = runRepository.countByStatusIn(List.of("QUEUED", "RUNNING"));
        if (activeRuns + idList.size() > MAX_ACTIVE_RUNS) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Active run capacity exceeded (" + activeRuns + " active, limit " + MAX_ACTIVE_RUNS + ").");
        }

        String batchId = "BATCH-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        String batchName = optStr(payload.get("batchName"), 120);
        if (batchName == null) batchName = "Offline Research Batch " + batchId;

        FraudExperimentBatch batch = batchRepository.save(FraudExperimentBatch.builder()
                .batchId(batchId)
                .batchName(batchName)
                .status("QUEUED")
                .maxConcurrency(maxConc)
                .maxRetries(maxRetries)
                .totalRuns(idList.size())
                .completedRuns(0)
                .failedRuns(0)
                .cancelledRuns(0)
                .idempotencyKey(idemKey)
                .createdBy(sha256Short(adminEmail))
                .build());

        for (Object rawCid : idList) {
            String cid = String.valueOf(rawCid).trim();
            FraudExperimentConfig cfg = configRepository.findByConfigId(cid)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Config not found: " + cid));
            FraudDatasetVersion ds = datasetVersionRepository.findByDatasetVersion(cfg.getDatasetVersion()).orElse(null);

            String runId = "RUN-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
            FraudExperimentRun run = runRepository.save(FraudExperimentRun.builder()
                    .runId(runId)
                    .batchId(batchId)
                    .configId(cfg.getConfigId())
                    .configChecksum(cfg.getConfigChecksum())
                    .datasetVersion(cfg.getDatasetVersion())
                    .datasetChecksum(ds != null ? ds.getExportChecksum() : null)
                    .algorithm(cfg.getAlgorithm())
                    .randomSeed(cfg.getRandomSeed())
                    .status("QUEUED")
                    .reproducibilityStatus("CONFIGURATION_REPRODUCIBLE")
                    .reproducibilityJson(toJson(Map.of(
                            "configChecksum", cfg.getConfigChecksum(),
                            "datasetChecksum", ds != null ? ds.getExportChecksum() : "UNKNOWN",
                            "randomSeed", cfg.getRandomSeed(),
                            "splitMethodology", cfg.getEvaluationStrategy()
                    )))
                    .retryEligible(true)
                    .executionLog("Run queued in batch " + batchId + " at " + Instant.now())
                    .createdBy(sha256Short(adminEmail))
                    .build());

            String artJson = cfg.getConfigJson();
            artifactRepository.save(FraudResearchArtifact.builder()
                    .artifactId("ART-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT))
                    .runId(run.getRunId())
                    .artifactType("CONFIGURATION_SNAPSHOT")
                    .artifactPath("artifacts/" + run.getRunId() + "/config_snapshot.json")
                    .sha256Checksum(sha256Hex(artJson))
                    .sizeBytes(artJson.getBytes(StandardCharsets.UTF_8).length)
                    .integrityStatus("VERIFIED")
                    .createdBy(sha256Short(adminEmail))
                    .build());
        }

        recordAudit("ORCH_BATCH_CREATED", "Created batch " + batchId + " with " + idList.size() + " runs", adminEmail, ipAddress);
        return toBatchDto(batch);
    }

    @Override
    public Page<Map<String, Object>> getBatches(Pageable pageable) {
        return batchRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toBatchDto);
    }

    @Override
    public Map<String, Object> getBatchDetail(String batchId) {
        FraudExperimentBatch b = batchRepository.findByBatchId(batchId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Batch not found: " + batchId));
        Map<String, Object> dto = toBatchDto(b);
        dto.put("runs", runRepository.findByBatchIdOrderByCreatedAtAsc(batchId).stream().map(this::toRunDto).toList());
        return dto;
    }

    @Override
    public Page<Map<String, Object>> getRuns(Pageable pageable) {
        return runRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toRunDto);
    }

    @Override
    public Map<String, Object> getRunDetail(String runId) {
        FraudExperimentRun r = findRunOrThrow(runId);
        Map<String, Object> dto = toRunDto(r);
        dto.put("artifacts", artifactRepository.findByRunIdOrderByCreatedAtDesc(runId).stream().map(this::toArtifactDto).toList());
        return dto;
    }

    @Override
    @Transactional
    public Map<String, Object> cancelRun(String runId, String adminEmail, String ipAddress) {
        FraudExperimentRun r = findRunOrThrow(runId);
        if (List.of("COMPLETED", "CANCELLED", "VALIDATION_FAILED").contains(r.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Cannot cancel run in status " + r.getStatus());
        }
        r.setStatus("CANCELLED");
        r.setRetryEligible(false);
        r.setCompletedAt(Instant.now());
        r.setExecutionLog(r.getExecutionLog() + "\nCancelled by admin at " + Instant.now());
        FraudExperimentRun saved = runRepository.save(r);
        recordAudit("ORCH_RUN_CANCELLED", "Cancelled run " + runId, adminEmail, ipAddress);
        return toRunDto(saved);
    }

    @Override
    @Transactional
    public Map<String, Object> retryRun(String runId, String adminEmail, String ipAddress) {
        FraudExperimentRun prev = findRunOrThrow(runId);
        if (!"FAILED".equals(prev.getStatus()) && !"RETRY_PENDING".equals(prev.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Only FAILED or RETRY_PENDING runs can be retried.");
        }
        if (!prev.isRetryEligible() || (prev.getFailureCategory() != null && NON_RETRYABLE_CATEGORIES.contains(prev.getFailureCategory()))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Run is not eligible for retry: " + prev.getFailureCategory());
        }
        if (prev.getRetryCount() >= MAX_RETRIES) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Maximum retry limit (" + MAX_RETRIES + ") reached.");
        }

        String newRunId = "RUN-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        FraudExperimentRun retry = runRepository.save(FraudExperimentRun.builder()
                .runId(newRunId)
                .batchId(prev.getBatchId())
                .configId(prev.getConfigId())
                .configChecksum(prev.getConfigChecksum())
                .datasetVersion(prev.getDatasetVersion())
                .datasetChecksum(prev.getDatasetChecksum())
                .algorithm(prev.getAlgorithm())
                .randomSeed(prev.getRandomSeed())
                .status("QUEUED")
                .reproducibilityStatus(prev.getReproducibilityStatus())
                .reproducibilityJson(prev.getReproducibilityJson())
                .retryEligible(true)
                .retryCount(prev.getRetryCount() + 1)
                .previousRunId(prev.getRunId())
                .executionLog("Retry #" + (prev.getRetryCount() + 1) + " from " + prev.getRunId() + " at " + Instant.now())
                .createdBy(sha256Short(adminEmail))
                .build());

        recordAudit("ORCH_RUN_RETRIED", "Retried run " + runId + " -> " + newRunId, adminEmail, ipAddress);
        return toRunDto(retry);
    }

    @Override
    public Page<Map<String, Object>> getArtifacts(Pageable pageable) {
        return artifactRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toArtifactDto);
    }

    @Override
    @Transactional
    public Map<String, Object> verifyArtifact(String artifactId, String adminEmail, String ipAddress) {
        FraudResearchArtifact art = artifactRepository.findByArtifactId(artifactId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Artifact not found: " + artifactId));
        boolean hasSha = art.getSha256Checksum() != null && art.getSha256Checksum().length() == 64;
        art.setIntegrityStatus(hasSha ? "VERIFIED" : "INVALID_CHECKSUM");
        artifactRepository.save(art);
        recordAudit("ORCH_ARTIFACT_VERIFIED", "Verified artifact " + artifactId + " -> " + art.getIntegrityStatus(), adminEmail, ipAddress);
        return toArtifactDto(art);
    }

    @Override
    public Map<String, Object> compareRuns(List<String> runIds) {
        if (runIds == null || runIds.isEmpty()) {
            return Map.of("status", "NO_RUNS", "comparisons", List.of(), "limitations", List.of("No run IDs provided."));
        }
        List<FraudExperimentRun> runs = runIds.stream()
                .map(this::findRunOrThrow)
                .toList();
        Set<String> datasets = new LinkedHashSet<>();
        runs.forEach(r -> datasets.add(r.getDatasetVersion()));
        boolean comparable = datasets.size() == 1;

        List<Map<String, Object>> rows = runs.stream().map(this::toRunDto).toList();
        return Map.of(
                "status", "COMPARED",
                "datasetComparable", comparable,
                "rankingMethodology", "Multi-metric comparison (PR-AUC, F1, calibration, FP burden); no single-metric absolute ranking.",
                "comparisons", rows,
                "limitations", comparable ? List.of() : List.of("Runs span multiple datasets " + datasets + "; direct comparison is limited.")
        );
    }

    @Override
    @Transactional
    public Map<String, Object> createEvidenceBundle(Map<String, Object> payload, String adminEmail, String ipAddress) {
        String datasetVersion = optStr(payload.get("datasetVersion"), 64);
        if (datasetVersion == null || !SAFE_ID_PATTERN.matcher(datasetVersion).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid datasetVersion is required.");
        }
        FraudDatasetVersion ds = datasetVersionRepository.findByDatasetVersion(datasetVersion)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion));

        List<String> missing = new ArrayList<>();
        if (ds.getEligibleCount() == 0) missing.add("eligible_labeled_rows");
        List<FraudExperimentRun> runs = runRepository.findAll().stream()
                .filter(r -> datasetVersion.equals(r.getDatasetVersion()) && "COMPLETED".equals(r.getStatus()))
                .toList();
        if (runs.isEmpty()) missing.add("completed_experiment_runs");

        String bundleId = "BND-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        Map<String, Object> bundleContent = new LinkedHashMap<>();
        bundleContent.put("bundleId", bundleId);
        bundleContent.put("datasetVersion", datasetVersion);
        bundleContent.put("datasetChecksum", ds.getExportChecksum());
        bundleContent.put("readinessStatus", ds.getReadinessStatus());
        bundleContent.put("leakageStatus", ds.getLeakageStatus());
        bundleContent.put("completedRuns", runs.stream().map(this::toRunDto).toList());
        bundleContent.put("piiExcluded", true);
        bundleContent.put("createdAt", Instant.now().toString());

        String bundleJson = toJson(bundleContent);
        String checksum = sha256Hex(bundleJson);

        FraudResearchEvidenceBundle saved = bundleRepository.save(FraudResearchEvidenceBundle.builder()
                .bundleId(bundleId)
                .datasetVersion(datasetVersion)
                .bundleChecksum(checksum)
                .completenessStatus(missing.isEmpty() ? "COMPLETE" : "INCOMPLETE_EVIDENCE")
                .bundleJson(bundleJson)
                .missingEvidenceJson(toJson(missing))
                .createdBy(sha256Short(adminEmail))
                .build());

        recordAudit("ORCH_BUNDLE_CREATED", "Created research evidence bundle " + bundleId, adminEmail, ipAddress);
        return toBundleDto(saved);
    }

    @Override
    public Page<Map<String, Object>> getEvidenceBundles(Pageable pageable) {
        return bundleRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toBundleDto);
    }

    @Override
    public Map<String, Object> getEvidenceBundleDetail(String bundleId) {
        FraudResearchEvidenceBundle b = findBundleOrThrow(bundleId);
        Map<String, Object> dto = toBundleDto(b);
        dto.put("bundle", fromJson(b.getBundleJson()));
        return dto;
    }

    @Override
    @Transactional
    public byte[] exportEvidenceBundleZip(String bundleId, String adminEmail, String ipAddress) {
        if (!SAFE_ID_PATTERN.matcher(bundleId).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid bundleId");
        }
        FraudResearchEvidenceBundle b = findBundleOrThrow(bundleId);
        try (ByteArrayOutputStream baos = new ByteArrayOutputStream();
             ZipOutputStream zos = new ZipOutputStream(baos, StandardCharsets.UTF_8)) {
            zos.putNextEntry(new ZipEntry("evidence_bundle.json"));
            zos.write(b.getBundleJson().getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();

            zos.putNextEntry(new ZipEntry("checksum.txt"));
            zos.write((b.getBundleChecksum() + "  evidence_bundle.json\n").getBytes(StandardCharsets.UTF_8));
            zos.closeEntry();
            zos.finish();

            recordAudit("ORCH_BUNDLE_EXPORTED", "Exported PII-safe ZIP bundle " + bundleId, adminEmail, ipAddress);
            return baos.toByteArray();
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.INTERNAL_SERVER_ERROR, "Failed to generate evidence ZIP");
        }
    }

    private FraudExperimentRun findRunOrThrow(String runId) {
        return runRepository.findByRunId(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Run not found: " + runId));
    }

    private FraudResearchEvidenceBundle findBundleOrThrow(String bundleId) {
        return bundleRepository.findByBundleId(bundleId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Bundle not found: " + bundleId));
    }

    private Map<String, Object> toConfigDto(FraudExperimentConfig c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("configId", c.getConfigId());
        m.put("configVersion", c.getConfigVersion());
        m.put("experimentName", c.getExperimentName());
        m.put("researchObjective", c.getResearchObjective());
        m.put("datasetVersion", c.getDatasetVersion());
        m.put("algorithm", c.getAlgorithm());
        m.put("evaluationStrategy", c.getEvaluationStrategy());
        m.put("randomSeed", c.getRandomSeed());
        m.put("configChecksum", c.getConfigChecksum());
        m.put("validationStatus", c.getValidationStatus());
        m.put("createdAt", c.getCreatedAt());
        return m;
    }

    private Map<String, Object> toBatchDto(FraudExperimentBatch b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("batchId", b.getBatchId());
        m.put("batchName", b.getBatchName());
        m.put("status", b.getStatus());
        m.put("maxConcurrency", b.getMaxConcurrency());
        m.put("maxRetries", b.getMaxRetries());
        m.put("totalRuns", b.getTotalRuns());
        m.put("completedRuns", b.getCompletedRuns());
        m.put("failedRuns", b.getFailedRuns());
        m.put("cancelledRuns", b.getCancelledRuns());
        m.put("idempotencyKey", b.getIdempotencyKey());
        m.put("createdAt", b.getCreatedAt());
        return m;
    }

    private Map<String, Object> toRunDto(FraudExperimentRun r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runId", r.getRunId());
        m.put("batchId", r.getBatchId());
        m.put("configId", r.getConfigId());
        m.put("configChecksum", r.getConfigChecksum());
        m.put("datasetVersion", r.getDatasetVersion());
        m.put("algorithm", r.getAlgorithm());
        m.put("randomSeed", r.getRandomSeed());
        m.put("status", r.getStatus());
        m.put("reproducibilityStatus", r.getReproducibilityStatus());
        m.put("retryEligible", r.isRetryEligible());
        m.put("retryCount", r.getRetryCount());
        m.put("previousRunId", r.getPreviousRunId());
        m.put("failureCategory", r.getFailureCategory());
        m.put("failureReason", r.getFailureReason());
        m.put("durationMs", r.getDurationMs());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    private Map<String, Object> toArtifactDto(FraudResearchArtifact a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("artifactId", a.getArtifactId());
        m.put("runId", a.getRunId());
        m.put("artifactType", a.getArtifactType());
        m.put("artifactPath", a.getArtifactPath());
        m.put("sha256Checksum", a.getSha256Checksum());
        m.put("sizeBytes", a.getSizeBytes());
        m.put("integrityStatus", a.getIntegrityStatus());
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    private Map<String, Object> toBundleDto(FraudResearchEvidenceBundle b) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("bundleId", b.getBundleId());
        m.put("datasetVersion", b.getDatasetVersion());
        m.put("bundleChecksum", b.getBundleChecksum());
        m.put("completenessStatus", b.getCompletenessStatus());
        m.put("missingEvidence", fromJsonList(b.getMissingEvidenceJson()));
        m.put("createdAt", b.getCreatedAt());
        return m;
    }

    private void recordAudit(String action, String details, String adminEmail, String ipAddress) {
        auditLogRepository.save(FraudAuditLog.builder()
                .action(action)
                .details(details)
                .performedBy(adminEmail != null ? adminEmail : "system")
                .ipAddress(ipAddress)
                .build());
    }

    private String optStr(Object obj, int maxLen) {
        if (obj == null) return null;
        String s = String.valueOf(obj).trim();
        if (s.isEmpty()) return null;
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private List<String> fromJsonList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static String sha256Short(String input) {
        return sha256Hex(input == null ? "system" : input).substring(0, 16);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception ex) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
