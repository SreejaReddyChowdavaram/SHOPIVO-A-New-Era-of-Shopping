package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.order.entity.Order;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class CanaryAndHybridServiceImpl implements CanaryAndHybridService {

    private static final String DEFAULT_KEY = "DEFAULT";
    private static final Set<Integer> ALLOWED_PCTS = Set.of(0, 1, 5, 10);

    private final FraudCanaryConfigurationRepository canaryConfigRepository;
    private final FraudCanaryAssignmentRepository canaryAssignmentRepository;
    private final FraudHybridScoreExperimentRepository hybridExperimentRepository;
    private final FraudCanaryMonitoringSnapshotRepository monitoringSnapshotRepository;
    private final FraudModelPromotionRequestRepository promotionRequestRepository;
    private final FraudShadowEvaluationRepository shadowEvaluationRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    private FraudCanaryConfiguration getOrDefaultConfig() {
        return canaryConfigRepository.findByConfigKey(DEFAULT_KEY)
                .orElseGet(() -> FraudCanaryConfiguration.builder()
                        .configKey(DEFAULT_KEY)
                        .canaryEnabled(false)
                        .canaryStatus("DISABLED")
                        .canaryPercentage(0)
                        .modelId("NONE")
                        .modelVersion("0.0.0")
                        .ruleWeight(1.0)
                        .mlWeight(0.0)
                        .build());
    }

    @Override
    public Map<String, Object> getCanaryConfiguration() {
        return toConfigDto(getOrDefaultConfig());
    }

    @Override
    public Map<String, Object> getCanaryStatus() {
        FraudCanaryConfiguration cfg = getOrDefaultConfig();
        long canaryCount = canaryAssignmentRepository.countByAssignedToCanary(true);
        long nonCanaryCount = canaryAssignmentRepository.countByAssignedToCanary(false);
        Map<String, Object> m = toConfigDto(cfg);
        m.put("canaryAssignedOrders", canaryCount);
        m.put("nonCanaryOrders", nonCanaryCount);
        return m;
    }

    @Override
    @Transactional
    public Map<String, Object> proposeCanaryConfiguration(Map<String, Object> payload, String adminEmail, String ipAddress) {
        int pct = intVal(payload.get("canaryPercentage"), 0);
        double ruleWeight = doubleVal(payload.get("ruleWeight"), 1.0);
        double mlWeight = doubleVal(payload.get("mlWeight"), 0.0);

        if (!ALLOWED_PCTS.contains(pct)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "canaryPercentage must be 0, 1, 5, or 10.");
        }
        if (!Double.isFinite(ruleWeight) || !Double.isFinite(mlWeight)
                || ruleWeight < 0.0 || mlWeight < 0.0 || Math.abs((ruleWeight + mlWeight) - 1.0) > 1e-6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "ruleWeight + mlWeight must equal 1.0.");
        }

        FraudCanaryConfiguration cfg = canaryConfigRepository.findByConfigKey(DEFAULT_KEY)
                .orElseGet(() -> FraudCanaryConfiguration.builder().configKey(DEFAULT_KEY).build());

        // Proposal never auto-enables canary
        cfg.setCanaryPercentage(pct);
        cfg.setRuleWeight(ruleWeight);
        cfg.setMlWeight(mlWeight);
        cfg.setMinEligibleSampleSize(Math.max(10, intVal(payload.get("minEligibleSampleSize"), 30)));
        cfg.setMaxFailureRate(clamp01(doubleVal(payload.get("maxFailureRate"), 0.10)));
        cfg.setMaxP95LatencyMs(Math.max(50.0, doubleVal(payload.get("maxP95LatencyMs"), 500.0)));
        cfg.setMaxDisagreementRate(clamp01(doubleVal(payload.get("maxDisagreementRate"), 0.40)));
        cfg.setUpdatedBy(adminEmail != null ? adminEmail : "ADMIN");

        canaryConfigRepository.save(cfg);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("CANARY_CONFIG_PROPOSED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details(String.format("Proposed canary config: pct=%d%%, ruleW=%.2f, mlW=%.2f (enabled=%s)",
                        pct, ruleWeight, mlWeight, cfg.isCanaryEnabled()))
                .build());

        return toConfigDto(cfg);
    }

    @Override
    @Transactional
    public Map<String, Object> activateCanary(String approvedRequestId, String adminEmail, String ipAddress) {
        if (approvedRequestId == null || approvedRequestId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "approvedRequestId is required.");
        }

        FraudModelPromotionRequest req = promotionRequestRepository.findByRequestId(approvedRequestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Promotion request not found."));

        if (!"APPROVED".equalsIgnoreCase(req.getRequestStatus())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Canary activation requires an APPROVED dual-approval promotion request.");
        }
        if (!Set.of("CANARY", "ACTIVE").contains(req.getTargetStatus().toUpperCase(Locale.ROOT))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Promotion request targetStatus must be CANARY or ACTIVE.");
        }

        FraudCanaryConfiguration cfg = canaryConfigRepository.findByConfigKey(DEFAULT_KEY)
                .orElseGet(() -> FraudCanaryConfiguration.builder().configKey(DEFAULT_KEY).build());

        cfg.setCanaryEnabled(true);
        cfg.setCanaryStatus("ACTIVE");
        cfg.setCanaryPercentage(req.getCanaryPercentage());
        cfg.setModelId(req.getModelId());
        cfg.setModelVersion(req.getModelVersion());
        cfg.setRuleWeight(req.getRuleWeight());
        cfg.setMlWeight(req.getMlWeight());
        cfg.setApprovedRequestId(approvedRequestId);
        cfg.setStartTime(Instant.now());
        cfg.setEndTime(null);
        cfg.setUpdatedBy(adminEmail != null ? adminEmail : "ADMIN");

        canaryConfigRepository.save(cfg);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("CANARY_ACTIVATED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details(String.format("Activated canary via %s: %s v%s at %d%% (ruleW=%.2f, mlW=%.2f)",
                        approvedRequestId, req.getModelId(), req.getModelVersion(),
                        req.getCanaryPercentage(), req.getRuleWeight(), req.getMlWeight()))
                .build());

        return toConfigDto(cfg);
    }

    @Override
    @Transactional
    public Map<String, Object> deactivateCanary(String reason, String adminEmail, String ipAddress) {
        FraudCanaryConfiguration cfg = canaryConfigRepository.findByConfigKey(DEFAULT_KEY)
                .orElseGet(() -> FraudCanaryConfiguration.builder().configKey(DEFAULT_KEY).build());

        cfg.setCanaryEnabled(false);
        cfg.setCanaryStatus("DISABLED");
        cfg.setCanaryPercentage(0);
        cfg.setEndTime(Instant.now());
        cfg.setUpdatedBy(adminEmail != null ? adminEmail : "ADMIN");
        canaryConfigRepository.save(cfg);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("CANARY_DEACTIVATED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details("Canary deactivated (rollback). Reason: " + (reason != null ? reason : "Manual admin action"))
                .build());

        return toConfigDto(cfg);
    }

    @Override
    @Transactional
    public FraudCanaryAssignment assignCanaryDeterministic(Order order, String stableCustomerKey) {
        if (order == null || order.getId() == null) {
            return null;
        }
        Optional<FraudCanaryAssignment> existing = canaryAssignmentRepository.findByOrderId(order.getId());
        if (existing.isPresent()) {
            return existing.get();
        }

        FraudCanaryConfiguration cfg = getOrDefaultConfig();
        String seed = (stableCustomerKey != null ? stableCustomerKey : String.valueOf(order.getId()))
                + ":" + (cfg.getId() != null ? cfg.getId() : 0L);
        int bucket = deterministicBucket(seed);
        boolean assigned = cfg.isCanaryEnabled() && bucket < cfg.getCanaryPercentage();

        FraudCanaryAssignment record = FraudCanaryAssignment.builder()
                .order(order)
                .customerBucket(bucket)
                .assignedToCanary(assigned)
                .modelId(cfg.getModelId())
                .modelVersion(cfg.getModelVersion())
                .config(cfg.getId() != null ? cfg : null)
                .build();

        return canaryAssignmentRepository.save(record);
    }

    @Override
    @Transactional
    public FraudHybridScoreExperiment computeIsolatedHybridScore(
            Order order,
            int ruleScore,
            Double mlProbability,
            String modelId,
            String modelVersion,
            String schemaVersion
    ) {
        if (order == null) {
            return null;
        }
        FraudCanaryConfiguration cfg = getOrDefaultConfig();
        int boundedRule = Math.max(0, Math.min(100, ruleScore));

        if (mlProbability == null || !Double.isFinite(mlProbability) || mlProbability < 0.0 || mlProbability > 1.0) {
            FraudHybridScoreExperiment exp = FraudHybridScoreExperiment.builder()
                    .order(order)
                    .ruleScore(boundedRule)
                    .mlProbability(null)
                    .ruleWeight(cfg.getRuleWeight())
                    .mlWeight(cfg.getMlWeight())
                    .hybridScore(null)
                    .status("ML_UNAVAILABLE")
                    .modelId(modelId != null ? modelId : "NONE")
                    .modelVersion(modelVersion != null ? modelVersion : "0.0.0")
                    .featureSchemaVersion(schemaVersion != null ? schemaVersion : "1.0.0")
                    .build();
            return hybridExperimentRepository.save(exp);
        }

        double mlScaled = mlProbability * 100.0;
        int hybrid = (int) Math.round(cfg.getRuleWeight() * boundedRule + cfg.getMlWeight() * mlScaled);
        hybrid = Math.max(0, Math.min(100, hybrid));

        FraudHybridScoreExperiment exp = FraudHybridScoreExperiment.builder()
                .order(order)
                .ruleScore(boundedRule)
                .mlProbability(mlProbability)
                .ruleWeight(cfg.getRuleWeight())
                .mlWeight(cfg.getMlWeight())
                .hybridScore(hybrid)
                .status("COMPUTED_OBSERVATIONAL")
                .modelId(modelId != null ? modelId : cfg.getModelId())
                .modelVersion(modelVersion != null ? modelVersion : cfg.getModelVersion())
                .featureSchemaVersion(schemaVersion != null ? schemaVersion : "1.0.0")
                .build();
        return hybridExperimentRepository.save(exp);
    }

    @Override
    public Map<String, Object> getHybridConfiguration() {
        FraudCanaryConfiguration cfg = getOrDefaultConfig();
        return Map.of(
                "experimentalOnly", true,
                "liveEnforcementEnabled", false,
                "ruleWeight", cfg.getRuleWeight(),
                "mlWeight", cfg.getMlWeight(),
                "modelId", cfg.getModelId(),
                "modelVersion", cfg.getModelVersion()
        );
    }

    @Override
    public Page<Map<String, Object>> getHybridExperiments(Pageable pageable) {
        return hybridExperimentRepository.findAllByOrderByComputedAtDesc(pageable).map(e -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", e.getId());
            m.put("orderId", e.getOrder() != null ? e.getOrder().getId() : null);
            m.put("ruleScore", e.getRuleScore());
            m.put("mlProbability", e.getMlProbability());
            m.put("ruleWeight", e.getRuleWeight());
            m.put("mlWeight", e.getMlWeight());
            m.put("hybridScore", e.getHybridScore());
            m.put("status", e.getStatus());
            m.put("modelId", e.getModelId());
            m.put("modelVersion", e.getModelVersion());
            m.put("computedAt", e.getComputedAt());
            return m;
        });
    }

    @Override
    public Map<String, Object> getHybridScoreAnalysis() {
        long total = hybridExperimentRepository.count();
        if (total == 0) {
            return Map.of("available", false, "totalExperiments", 0);
        }
        long computed = hybridExperimentRepository.countComputed();
        Double avgRuleObj = hybridExperimentRepository.avgRuleScore();
        Double avgHybridObj = hybridExperimentRepository.avgHybridScore();
        double avgRule = avgRuleObj != null ? avgRuleObj : 0.0;
        double avgHybrid = avgHybridObj != null ? avgHybridObj : 0.0;
        return Map.of(
                "available", true,
                "totalExperiments", total,
                "computedCount", computed,
                "mlUnavailableCount", total - computed,
                "avgRuleScore", Math.round(avgRule * 100.0) / 100.0,
                "avgHybridScore", Math.round(avgHybrid * 100.0) / 100.0
        );
    }

    @Override
    @Transactional
    public Map<String, Object> getCanaryMonitoringOverview() {
        FraudCanaryConfiguration cfg = getOrDefaultConfig();
        long canaryOrders = canaryAssignmentRepository.countByAssignedToCanary(true);
        long nonCanaryOrders = canaryAssignmentRepository.countByAssignedToCanary(false);

        long totalShadow = shadowEvaluationRepository.count();
        long completed = shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.COMPLETED);
        long failed = shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.FAILED)
                + shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.FAILED_SCHEMA_MISMATCH)
                + shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.SKIPPED_MODEL_UNAVAILABLE);

        if (totalShadow == 0 && canaryOrders == 0) {
            return buildMonitoringMap("NO_DATA", cfg, canaryOrders, nonCanaryOrders, 0, 0, 0, 0, 0, false, List.of("No canary or shadow telemetry recorded yet."));
        }

        double successRate = totalShadow > 0 ? Math.round((double) completed / totalShadow * 1000.0) / 10.0 : 0.0;
        double failureRate = totalShadow > 0 ? Math.round((double) failed / totalShadow * 1000.0) / 10.0 : 0.0;
        Double avgLatObj = shadowEvaluationRepository.getAverageInferenceTimeMs();
        double avgLatency = avgLatObj != null ? Math.round(avgLatObj * 100.0) / 100.0 : 0.0;

        long disagreed = shadowEvaluationRepository.countByEvaluationStatusAndAgreement(ShadowEvaluationStatus.COMPLETED, false);
        double disagreementRate = completed > 0 ? Math.round((double) disagreed / completed * 1000.0) / 10.0 : 0.0;

        List<Long> latencies = shadowEvaluationRepository.findCompletedLatencies(
                org.springframework.data.domain.PageRequest.of(0, 5000)
        );
        double p95Latency = 0.0;
        if (!latencies.isEmpty()) {
            int idx = Math.min(latencies.size() - 1, (int) Math.ceil(0.95 * latencies.size()) - 1);
            p95Latency = latencies.get(Math.max(0, idx));
        }

        List<String> rollbackReasons = new ArrayList<>();
        if (totalShadow < cfg.getMinEligibleSampleSize()) {
            return buildMonitoringMap("INSUFFICIENT_DATA", cfg, canaryOrders, nonCanaryOrders,
                    successRate, failureRate, avgLatency, p95Latency, disagreementRate, false,
                    List.of("Sample size (" + totalShadow + ") below minimum threshold (" + cfg.getMinEligibleSampleSize() + ")."));
        }

        if ((failureRate / 100.0) > cfg.getMaxFailureRate()) {
            rollbackReasons.add(String.format("Inference failure rate %.1f%% exceeds max %.1f%%", failureRate, cfg.getMaxFailureRate() * 100.0));
        }
        if (p95Latency > cfg.getMaxP95LatencyMs()) {
            rollbackReasons.add(String.format("P95 inference latency %.1f ms exceeds max %.1f ms", p95Latency, cfg.getMaxP95LatencyMs()));
        }
        if ((disagreementRate / 100.0) > cfg.getMaxDisagreementRate()) {
            rollbackReasons.add(String.format("Rule-vs-ML disagreement rate %.1f%% exceeds max %.1f%%", disagreementRate, cfg.getMaxDisagreementRate() * 100.0));
        }

        boolean rollbackRecommended = !rollbackReasons.isEmpty();
        String monitoringStatus = rollbackRecommended ? "CRITICAL" : "HEALTHY";

        return buildMonitoringMap(monitoringStatus, cfg, canaryOrders, nonCanaryOrders,
                successRate, failureRate, avgLatency, p95Latency, disagreementRate, rollbackRecommended, rollbackReasons);
    }

    @Override
    public Page<Map<String, Object>> getCanaryMonitoringHistory(Pageable pageable) {
        return monitoringSnapshotRepository.findAllByOrderBySnapshotAtDesc(pageable).map(s -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", s.getId());
            m.put("monitoringStatus", s.getMonitoringStatus());
            m.put("canaryOrders", s.getCanaryOrders());
            m.put("nonCanaryOrders", s.getNonCanaryOrders());
            m.put("inferenceSuccessRate", s.getInferenceSuccessRate());
            m.put("inferenceFailureRate", s.getInferenceFailureRate());
            m.put("avgLatencyMs", s.getAvgLatencyMs());
            m.put("p95LatencyMs", s.getP95LatencyMs());
            m.put("disagreementRate", s.getDisagreementRate());
            m.put("rollbackRecommended", s.isRollbackRecommended());
            m.put("rollbackReasonsJson", s.getRollbackReasonsJson());
            m.put("snapshotAt", s.getSnapshotAt());
            return m;
        });
    }

    @Override
    public Map<String, Object> getRollbackRecommendations() {
        Map<String, Object> overview = getCanaryMonitoringOverview();
        return Map.of(
                "passiveOnly", true,
                "autoRollbackExecuted", false,
                "monitoringStatus", overview.get("monitoringStatus"),
                "rollbackRecommended", overview.get("rollbackRecommended"),
                "reasons", overview.get("rollbackReasons")
        );
    }

    private Map<String, Object> buildMonitoringMap(
            String status, FraudCanaryConfiguration cfg, long canaryOrders, long nonCanaryOrders,
            double successRate, double failureRate, double avgLatency, double p95Latency,
            double disagreementRate, boolean rollbackRecommended, List<String> reasons
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("monitoringStatus", status);
        m.put("canaryEnabled", cfg.isCanaryEnabled());
        m.put("canaryPercentage", cfg.getCanaryPercentage());
        m.put("modelId", cfg.getModelId());
        m.put("modelVersion", cfg.getModelVersion());
        m.put("canaryOrders", canaryOrders);
        m.put("nonCanaryOrders", nonCanaryOrders);
        m.put("inferenceSuccessRate", successRate);
        m.put("inferenceFailureRate", failureRate);
        m.put("avgLatencyMs", avgLatency);
        m.put("p95LatencyMs", p95Latency);
        m.put("disagreementRate", disagreementRate);
        m.put("rollbackRecommended", rollbackRecommended);
        m.put("rollbackReasons", reasons);
        return m;
    }

    public static int deterministicBucket(String seed) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] digest = md.digest(seed.getBytes(StandardCharsets.UTF_8));
            int val = ((digest[0] & 0xFF) << 8) | (digest[1] & 0xFF);
            return Math.floorMod(val, 100);
        } catch (Exception e) {
            return Math.floorMod(seed.hashCode(), 100);
        }
    }

    private Map<String, Object> toConfigDto(FraudCanaryConfiguration c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("configKey", c.getConfigKey());
        m.put("canaryEnabled", c.isCanaryEnabled());
        m.put("canaryStatus", c.getCanaryStatus());
        m.put("canaryPercentage", c.getCanaryPercentage());
        m.put("modelId", c.getModelId());
        m.put("modelVersion", c.getModelVersion());
        m.put("ruleWeight", c.getRuleWeight());
        m.put("mlWeight", c.getMlWeight());
        m.put("minEligibleSampleSize", c.getMinEligibleSampleSize());
        m.put("maxFailureRate", c.getMaxFailureRate());
        m.put("maxP95LatencyMs", c.getMaxP95LatencyMs());
        m.put("maxDisagreementRate", c.getMaxDisagreementRate());
        m.put("approvedRequestId", c.getApprovedRequestId());
        m.put("startTime", c.getStartTime());
        m.put("endTime", c.getEndTime());
        m.put("updatedBy", c.getUpdatedBy());
        m.put("updatedAt", c.getUpdatedAt());
        return m;
    }

    private static double clamp01(double v) { return Math.max(0.0, Math.min(1.0, v)); }
    private static int intVal(Object o, int d) { return o instanceof Number n ? n.intValue() : d; }
    private static double doubleVal(Object o, double d) { return o instanceof Number n ? n.doubleValue() : d; }
}
