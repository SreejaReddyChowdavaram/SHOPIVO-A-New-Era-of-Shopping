package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import com.securecommerce.platform.fraud.entity.FraudMlExperiment;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import com.securecommerce.platform.fraud.repository.FraudMlExperimentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ExperimentServiceImpl implements ExperimentService {

    private static final Set<String> ALLOWED_ALGORITHMS = Set.of(
            "logistic_regression", "decision_tree", "random_forest", "gradient_boosting", "xgboost", "lightgbm"
    );
    private static final Set<String> ALLOWED_SPLITS = Set.of(
            "stratified", "chronological", "group", "group_chronological"
    );
    private static final Set<String> ALLOWED_IMBALANCE = Set.of(
            "class_weight", "smote", "random_undersample", "random_oversample", "none"
    );
    private static final int MAX_CONCURRENT_EXPERIMENTS = 2;
    private static final int MAX_COMBINATIONS = 12;

    private final FraudMlExperimentRepository experimentRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getExperimentOverview() {
        long total = experimentRepository.count();
        long completed = experimentRepository.countByStatus("COMPLETED");
        long failed = experimentRepository.countByStatus("FAILED");
        long active = experimentRepository.countByStatusIn(List.of("QUEUED", "RUNNING"));

        List<FraudMlExperiment> all = experimentRepository.findAllByOrderByCreatedAtDesc(
                org.springframework.data.domain.PageRequest.of(0, 200)).getContent();
        double avgDuration = all.stream()
                .filter(e -> e.getTrainingDurationMs() != null)
                .mapToDouble(FraudMlExperiment::getTrainingDurationMs)
                .average().orElse(0.0);
        Set<String> datasetsUsed = new LinkedHashSet<>();
        all.forEach(e -> datasetsUsed.add(e.getDatasetVersion()));

        Map<String, Object> latest = experimentRepository.findFirstByOrderByCreatedAtDesc()
                .map(this::toSummaryDto).orElse(null);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("totalExperiments", total);
        res.put("completedExperiments", completed);
        res.put("failedExperiments", failed);
        res.put("activeExperiments", active);
        res.put("avgTrainingDurationMs", Math.round(avgDuration * 100.0) / 100.0);
        res.put("datasetsUsed", datasetsUsed);
        res.put("latestExperiment", latest);
        return res;
    }

    @Override
    public Page<Map<String, Object>> getExperiments(Pageable pageable) {
        return experimentRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toSummaryDto);
    }

    @Override
    public Map<String, Object> getExperimentDetail(String experimentId) {
        FraudMlExperiment e = experimentRepository.findByExperimentId(experimentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Experiment not found: " + experimentId));
        return toFullDto(e);
    }

    @Override
    @Transactional
    public Map<String, Object> createExperiment(Map<String, Object> payload, String adminEmail, String ipAddress) {
        if (payload == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Experiment configuration is required.");
        }
        String name = str(payload.get("experimentName"));
        String algo = str(payload.get("algorithm")).toLowerCase(Locale.ROOT);
        String datasetVersion = str(payload.get("datasetVersion"));
        String splitStrategy = strOrDefault(payload.get("splitStrategy"), "stratified").toLowerCase(Locale.ROOT);
        String imbalance = strOrDefault(payload.get("imbalanceStrategy"), "class_weight").toLowerCase(Locale.ROOT);
        int seed = intVal(payload.get("randomSeed"), 42);
        int maxComb = intVal(payload.get("maxCombinations"), 1);

        if (name.isBlank() || name.length() > 120) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Valid experimentName (1-120 chars) is required.");
        }
        if (!ALLOWED_ALGORITHMS.contains(algo)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported algorithm: " + algo);
        }
        if (datasetVersion.isBlank() || !datasetVersionRepository.existsByDatasetVersion(datasetVersion)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Dataset version not found in immutable registry: " + datasetVersion);
        }
        if (!ALLOWED_SPLITS.contains(splitStrategy)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid splitStrategy: " + splitStrategy);
        }
        if (!ALLOWED_IMBALANCE.contains(imbalance)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid imbalanceStrategy: " + imbalance);
        }
        if (maxComb < 1 || maxComb > MAX_COMBINATIONS) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "maxCombinations must be between 1 and " + MAX_COMBINATIONS);
        }

        long activeCount = experimentRepository.countByStatusIn(List.of("QUEUED", "RUNNING"));
        if (activeCount >= MAX_CONCURRENT_EXPERIMENTS) {
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Maximum concurrent experiment limit (" + MAX_CONCURRENT_EXPERIMENTS + ") reached.");
        }

        String expId = "exp_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        FraudMlExperiment exp = FraudMlExperiment.builder()
                .experimentId(expId)
                .experimentName(name)
                .description(str(payload.get("description")))
                .algorithm(algo)
                .datasetVersion(datasetVersion)
                .featureSchemaVersion("1.0.0")
                .labelSchemaVersion("1.0.0")
                .splitStrategy(splitStrategy)
                .randomSeed(seed)
                .imbalanceStrategy(imbalance)
                .maxCombinations(maxComb)
                .hyperparametersJson(writeJson(payload.getOrDefault("hyperparameters", Map.of())))
                .trainingConfigJson(writeJson(Map.of("offlineOnly", true, "advisoryOnly", true)))
                .status("QUEUED")
                .createdBy(adminEmail != null ? adminEmail : "ADMIN")
                .build();

        experimentRepository.save(exp);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("ML_EXPERIMENT_CREATED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details(String.format("Queued offline experiment %s (%s on %s, split=%s)",
                        expId, algo, datasetVersion, splitStrategy))
                .build());

        return toFullDto(exp);
    }

    @Override
    @Transactional
    public Map<String, Object> completeExperiment(String experimentId, Map<String, Object> resultPayload, String adminEmail) {
        FraudMlExperiment exp = experimentRepository.findByExperimentId(experimentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Experiment not found: " + experimentId));

        if ("COMPLETED".equalsIgnoreCase(exp.getStatus()) || "CANCELLED".equalsIgnoreCase(exp.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Experiment is immutable in status: " + exp.getStatus());
        }

        String nextStatus = strOrDefault(resultPayload.get("status"), "COMPLETED").toUpperCase(Locale.ROOT);
        if (!Set.of("COMPLETED", "FAILED").contains(nextStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Completion status must be COMPLETED or FAILED.");
        }

        exp.setStatus(nextStatus);
        exp.setFailureReason(str(resultPayload.get("failure_reason")));
        exp.setDatasetChecksum(str(resultPayload.get("dataset_checksum")));
        exp.setManifestChecksum(str(resultPayload.get("manifest_checksum")));
        exp.setArtifactChecksum(str(resultPayload.get("artifact_checksum")));
        exp.setMetricsJson(writeJson(resultPayload.getOrDefault("test_metrics", Map.of())));
        exp.setCalibrationJson(writeJson(resultPayload.getOrDefault("calibration", Map.of())));
        exp.setExplainabilityJson(writeJson(resultPayload.getOrDefault("explainability", Map.of())));
        if (resultPayload.get("validation_status") != null) {
            exp.setValidationStatus(str(resultPayload.get("validation_status")));
        }
        if (resultPayload.get("readiness") != null) {
            exp.setReadinessJson(writeJson(resultPayload.get("readiness")));
        }
        if (resultPayload.get("validation_report") != null) {
            exp.setValidationReportJson(writeJson(resultPayload.get("validation_report")));
        }
        if (resultPayload.get("benchmark") != null) {
            exp.setBenchmarkJson(writeJson(resultPayload.get("benchmark")));
        }
        exp.setTrainingDurationMs(doubleValOrNull(resultPayload.get("training_duration_ms")));
        exp.setInferenceLatencyMs(doubleValOrNull(resultPayload.get("avg_inference_latency_ms")));
        exp.setP95LatencyMs(doubleValOrNull(resultPayload.get("p95_inference_latency_ms")));
        exp.setArtifactSizeBytes(longValOrNull(resultPayload.get("artifact_size_bytes")));
        exp.setCompletedAt(Instant.now());

        experimentRepository.save(exp);
        return toFullDto(exp);
    }

    @Override
    @Transactional
    public Map<String, Object> cancelExperiment(String experimentId, String adminEmail, String ipAddress) {
        FraudMlExperiment exp = experimentRepository.findByExperimentId(experimentId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Experiment not found: " + experimentId));

        if (!Set.of("QUEUED", "RUNNING").contains(exp.getStatus().toUpperCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Only QUEUED or RUNNING experiments can be cancelled (current: " + exp.getStatus() + ").");
        }

        exp.setStatus("CANCELLED");
        exp.setCompletedAt(Instant.now());
        experimentRepository.save(exp);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("ML_EXPERIMENT_CANCELLED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details("Cancelled experiment " + experimentId)
                .build());

        return toSummaryDto(exp);
    }

    @Override
    public Map<String, Object> compareExperiments(List<String> experimentIds) {
        if (experimentIds == null || experimentIds.isEmpty()) {
            return Map.of("equivalentMethodology", false, "rows", List.of());
        }
        List<FraudMlExperiment> list = experimentIds.stream()
                .map(experimentRepository::findByExperimentId)
                .filter(Optional::isPresent)
                .map(Optional::get)
                .toList();

        Set<String> dsVersions = new HashSet<>();
        Set<String> schemas = new HashSet<>();
        list.forEach(e -> {
            dsVersions.add(e.getDatasetVersion());
            schemas.add(e.getFeatureSchemaVersion());
        });

        return Map.of(
                "equivalentMethodology", dsVersions.size() <= 1 && schemas.size() <= 1,
                "rows", list.stream().map(this::toFullDto).toList()
        );
    }

    @Override
    public Map<String, Object> getAdvisoryRecommendations(String datasetVersion) {
        List<FraudMlExperiment> completed = datasetVersion != null && !datasetVersion.isBlank()
                ? experimentRepository.findByDatasetVersionAndStatusOrderByCreatedAtDesc(datasetVersion, "COMPLETED")
                : experimentRepository.findAllByOrderByCreatedAtDesc(
                        org.springframework.data.domain.PageRequest.of(0, 200))
                        .getContent().stream().filter(e -> "COMPLETED".equals(e.getStatus())).toList();

        if (completed.isEmpty()) {
            return Map.of("available", false, "advisoryOnly", true, "message", "No completed experiments available.");
        }

        FraudMlExperiment best = completed.stream()
                .max(Comparator.comparingDouble(e -> {
                    Map<String, Object> m = readJson(e.getMetricsJson());
                    Object f1 = m.get("f1");
                    return f1 instanceof Number n ? n.doubleValue() : 0.0;
                }))
                .orElse(completed.get(0));

        return Map.of(
                "available", true,
                "advisoryOnly", true,
                "autoPromoted", false,
                "recommendedExperimentId", best.getExperimentId(),
                "algorithm", best.getAlgorithm(),
                "datasetVersion", best.getDatasetVersion(),
                "criteria", "Highest test F1 score among completed experiments (advisory only)"
        );
    }

    private Map<String, Object> toSummaryDto(FraudMlExperiment e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("experimentId", e.getExperimentId());
        m.put("experimentName", e.getExperimentName());
        m.put("algorithm", e.getAlgorithm());
        m.put("datasetVersion", e.getDatasetVersion());
        m.put("featureSchemaVersion", e.getFeatureSchemaVersion());
        m.put("splitStrategy", e.getSplitStrategy());
        m.put("imbalanceStrategy", e.getImbalanceStrategy());
        m.put("randomSeed", e.getRandomSeed());
        m.put("status", e.getStatus());
        m.put("trainingDurationMs", e.getTrainingDurationMs());
        m.put("inferenceLatencyMs", e.getInferenceLatencyMs());
        m.put("metrics", readJson(e.getMetricsJson()));
        m.put("createdBy", e.getCreatedBy());
        m.put("createdAt", e.getCreatedAt());
        m.put("completedAt", e.getCompletedAt());
        return m;
    }

    private Map<String, Object> toFullDto(FraudMlExperiment e) {
        Map<String, Object> m = toSummaryDto(e);
        m.put("description", e.getDescription());
        m.put("hyperparameters", readJson(e.getHyperparametersJson()));
        m.put("datasetChecksum", e.getDatasetChecksum());
        m.put("manifestChecksum", e.getManifestChecksum());
        m.put("artifactChecksum", e.getArtifactChecksum());
        m.put("calibration", readJson(e.getCalibrationJson()));
        m.put("explainability", readJson(e.getExplainabilityJson()));
        m.put("validationStatus", e.getValidationStatus());
        m.put("readiness", readJson(e.getReadinessJson()));
        m.put("validationReport", readJson(e.getValidationReportJson()));
        m.put("benchmark", readJson(e.getBenchmarkJson()));
        m.put("failureReason", e.getFailureReason());
        m.put("p95LatencyMs", e.getP95LatencyMs());
        m.put("artifactSizeBytes", e.getArtifactSizeBytes());
        return m;
    }

    private String writeJson(Object obj) {
        try { return objectMapper.writeValueAsString(obj); } catch (Exception e) { return "{}"; }
    }

    private Map<String, Object> readJson(String raw) {
        try { return objectMapper.readValue(raw, new TypeReference<>() {}); } catch (Exception e) { return Map.of(); }
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }
    private static String strOrDefault(Object o, String d) { String s = str(o); return s.isBlank() ? d : s; }
    private static int intVal(Object o, int d) { return o instanceof Number n ? n.intValue() : d; }
    private static Double doubleValOrNull(Object o) { return o instanceof Number n ? n.doubleValue() : null; }
    private static Long longValOrNull(Object o) { return o instanceof Number n ? n.longValue() : null; }
}
