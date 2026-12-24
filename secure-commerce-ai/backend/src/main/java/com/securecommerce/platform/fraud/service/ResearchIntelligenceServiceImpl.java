package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.entity.FraudMlExperiment;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import com.securecommerce.platform.fraud.repository.FraudMlExperimentRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResearchIntelligenceServiceImpl implements ResearchIntelligenceService {

    private static final String FEATURE_FRAMEWORK_VERSION = "2.0.0";

    private static final Map<String, Map<String, Object>> FEATURE_GROUPS = new LinkedHashMap<>();
    static {
        FEATURE_GROUPS.put("core_transaction", Map.of(
                "name", "core_transaction",
                "description", "Point-in-time transaction amount, item count, and historical z-score.",
                "features", List.of("order_amount", "total_item_count", "amount_z_score_historical"),
                "availability", "PRE_EVALUATION"
        ));
        FEATURE_GROUPS.put("customer_behavioral", Map.of(
                "name", "customer_behavioral",
                "description", "Historical customer spend baseline, deviation ratio, inter-tx gap, and repeated amounts.",
                "features", List.of("customer_tx_count_historical", "customer_avg_amount_historical", "amount_deviation_from_baseline", "time_since_prev_tx_hours", "repeated_amount_pattern_count"),
                "availability", "PRE_EVALUATION"
        ));
        FEATURE_GROUPS.put("velocity", Map.of(
                "name", "velocity",
                "description", "Rolling pre-transaction velocity counts (10m, 1h, 24h) and acceleration ratio.",
                "features", List.of("tx_count_10m", "tx_count_1h", "tx_count_24h", "velocity_acceleration_ratio"),
                "availability", "PRE_EVALUATION"
        ));
        FEATURE_GROUPS.put("temporal", Map.of(
                "name", "temporal",
                "description", "Cyclical hour-of-day, day-of-week, and unusual-hour anomaly indicator.",
                "features", List.of("tx_hour_sin", "tx_hour_cos", "tx_day_of_week", "is_unusual_hour_for_customer"),
                "availability", "PRE_EVALUATION"
        ));
        FEATURE_GROUPS.put("merchant_aggregates", Map.of(
                "name", "merchant_aggregates",
                "description", "Merchant historical volume, average amount, and label-cutoff-safe fraud rate.",
                "features", List.of("merchant_tx_count_historical", "merchant_avg_amount_historical", "merchant_fraud_rate_historical"),
                "availability", "PRE_EVALUATION_WITH_LABEL_CUTOFF"
        ));
    }

    private static final Set<String> SUPERVISED_ALGOS = Set.of(
            "logistic_regression", "decision_tree", "random_forest", "extra_trees",
            "gradient_boosting", "hist_gradient_boosting", "lightgbm", "xgboost"
    );
    private static final Set<String> UNSUPERVISED_ALGOS = Set.of("isolation_forest");

    private final FraudMlExperimentRepository experimentRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getFeatureGroups() {
        List<String> allFeatures = FEATURE_GROUPS.values().stream()
                .flatMap(g -> ((List<String>) g.get("features")).stream())
                .toList();
        return Map.of(
                "frameworkVersion", FEATURE_FRAMEWORK_VERSION,
                "advisoryOnly", true,
                "piiExcluded", true,
                "demographicFeaturesExcluded", true,
                "pointInTimeEnforced", true,
                "groupCount", FEATURE_GROUPS.size(),
                "totalFeatureCount", allFeatures.size(),
                "groups", FEATURE_GROUPS.values(),
                "manifestChecksum", sha256Hex(String.join(",", allFeatures))
        );
    }

    @Override
    public Page<Map<String, Object>> getAblationExperiments(Pageable pageable) {
        return experimentRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(this::toResearchRowDto);
    }

    @Override
    @Transactional
    public Map<String, Object> requestAblationExperiment(Map<String, Object> payload, String adminEmail, String ipAddress) {
        String datasetVersion = str(payload.get("datasetVersion"), "datasetVersion");
        FraudDatasetVersion ds = datasetVersionRepository.findByDatasetVersion(datasetVersion)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion));

        if (!"PASSED".equalsIgnoreCase(ds.getLeakageStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ablation blocked: dataset " + datasetVersion + " failed leakage validation.");
        }
        if (!"READY".equalsIgnoreCase(ds.getReadinessStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Ablation blocked: dataset " + datasetVersion + " readiness status is " + ds.getReadinessStatus() + " (must be READY).");
        }

        String algorithm = str(payload.get("algorithm"), "algorithm").toLowerCase(Locale.ROOT);
        if (!SUPERVISED_ALGOS.contains(algorithm) && !UNSUPERVISED_ALGOS.contains(algorithm)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported research algorithm: " + algorithm);
        }

        List<String> groups = parseFeatureGroups(payload.get("featureGroups"));
        String paradigm = UNSUPERVISED_ALGOS.contains(algorithm) ? "UNSUPERVISED_ANOMALY" : "SUPERVISED";
        int seed = payload.get("seed") instanceof Number n ? n.intValue() : 42;
        String expId = "EXP-ABL-" + UUID.randomUUID().toString().substring(0, 8).toUpperCase(Locale.ROOT);

        Map<String, Object> hyperparams = Map.of(
                "featureGroups", groups,
                "paradigm", paradigm,
                "featureFrameworkVersion", FEATURE_FRAMEWORK_VERSION
        );

        FraudMlExperiment exp = FraudMlExperiment.builder()
                .experimentId(expId)
                .experimentName("Ablation: " + String.join("+", groups) + " (" + algorithm + ")")
                .datasetVersion(datasetVersion)
                .datasetChecksum(ds.getExportChecksum())
                .featureSchemaVersion(FEATURE_FRAMEWORK_VERSION)
                .algorithm(algorithm)
                .hyperparametersJson(toJson(hyperparams))
                .splitStrategy(ds.getSplitStrategy())
                .imbalanceStrategy("class_weight")
                .randomSeed(seed)
                .status("QUEUED")
                .createdBy(sha256Short(adminEmail))
                .build();

        FraudMlExperiment saved = experimentRepository.save(exp);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("RESEARCH_ABLATION_QUEUED")
                .performedBy(adminEmail != null ? adminEmail : "system")
                .details("Queued offline ablation " + expId + " on " + datasetVersion + " groups=" + groups)
                .ipAddress(ipAddress)
                .build());

        return toResearchRowDto(saved);
    }

    @Override
    public Map<String, Object> getModelComparison(Double costFp, Double costFn) {
        double fpCost = costFp != null ? Math.max(0.0, costFp) : 10.0;
        double fnCost = costFn != null ? Math.max(0.0, costFn) : 200.0;

        List<FraudMlExperiment> all = experimentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 200)).getContent();
        List<Map<String, Object>> supervised = new ArrayList<>();
        List<Map<String, Object>> unsupervised = new ArrayList<>();

        for (FraudMlExperiment e : all) {
            if (!"COMPLETED".equalsIgnoreCase(e.getStatus())) continue;
            Map<String, Object> row = toResearchRowDto(e);
            if (UNSUPERVISED_ALGOS.contains(e.getAlgorithm())) {
                unsupervised.add(row);
            } else {
                supervised.add(row);
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("status", (supervised.isEmpty() && unsupervised.isEmpty()) ? "NO_EXPERIMENTS" : "AVAILABLE");
        res.put("supervisedModels", supervised);
        res.put("unsupervisedBaselines", unsupervised);
        res.put("paradigmNote", "Supervised fraud classifiers and unsupervised anomaly baselines are kept strictly separate.");
        res.put("hypotheticalCostScenario", Map.of(
                "isHypothetical", true,
                "costFp", fpCost,
                "costFn", fnCost,
                "note", "Hypothetical cost scenario for offline research sensitivity analysis only."
        ));
        return res;
    }

    @Override
    public Map<String, Object> getExplainabilityReports() {
        List<FraudMlExperiment> completed = experimentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 50))
                .getContent().stream()
                .filter(e -> "COMPLETED".equalsIgnoreCase(e.getStatus()))
                .toList();

        if (completed.isEmpty()) {
            return Map.of(
                    "status", "NO_ARTIFACTS",
                    "advisoryOnly", true,
                    "reports", List.of(),
                    "limitations", List.of(
                            "No completed real-data ML experiment artifacts exist yet; no synthetic explanations fabricated.",
                            "Feature attributions reflect statistical associations, NOT causal fraud proof."
                    )
            );
        }

        List<Map<String, Object>> reports = completed.stream().map(e -> {
            Map<String, Object> r = new LinkedHashMap<>();
            r.put("experimentId", e.getExperimentId());
            r.put("algorithm", e.getAlgorithm());
            r.put("datasetVersion", e.getDatasetVersion());
            r.put("artifactChecksum", e.getArtifactChecksum());
            r.put("featureSchemaVersion", e.getFeatureSchemaVersion());
            r.put("explainability", fromJson(e.getExplainabilityJson()));
            return r;
        }).toList();

        return Map.of(
                "status", "AVAILABLE",
                "advisoryOnly", true,
                "reports", reports,
                "limitations", List.of(
                        "Explanations are associative, NOT causal evidence.",
                        "Correlated features within a group can share attribution weight."
                )
        );
    }

    @Override
    public Page<Map<String, Object>> getResearchHistory(Pageable pageable) {
        return experimentRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(this::toResearchRowDto);
    }

    private List<String> parseFeatureGroups(Object raw) {
        if (!(raw instanceof List<?> list) || list.isEmpty()) {
            return new ArrayList<>(FEATURE_GROUPS.keySet());
        }
        List<String> groups = new ArrayList<>();
        for (Object item : list) {
            String g = String.valueOf(item).trim();
            if (!FEATURE_GROUPS.containsKey(g)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unknown feature group: " + g);
            }
            if (!groups.contains(g)) {
                groups.add(g);
            }
        }
        return groups;
    }

    private Map<String, Object> toResearchRowDto(FraudMlExperiment e) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("experimentId", e.getExperimentId());
        dto.put("experimentName", e.getExperimentName());
        dto.put("datasetVersion", e.getDatasetVersion());
        dto.put("featureSchemaVersion", e.getFeatureSchemaVersion());
        dto.put("algorithm", e.getAlgorithm());
        dto.put("splitStrategy", e.getSplitStrategy());
        dto.put("status", e.getStatus());
        Map<String, Object> metrics = fromJson(e.getMetricsJson());
        dto.put("rocAuc", metrics.get("roc_auc"));
        dto.put("prAuc", metrics.get("pr_auc"));
        dto.put("f1Score", metrics.get("f1"));
        dto.put("brierScore", metrics.get("brier_score"));
        dto.put("artifactChecksum", e.getArtifactChecksum());
        dto.put("trainingDurationMs", e.getTrainingDurationMs());
        dto.put("hyperparameters", fromJson(e.getHyperparametersJson()));
        dto.put("createdAt", e.getCreatedAt());
        return dto;
    }

    private String str(Object obj, String field) {
        if (obj == null || String.valueOf(obj).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required.");
        }
        return String.valueOf(obj).trim();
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
