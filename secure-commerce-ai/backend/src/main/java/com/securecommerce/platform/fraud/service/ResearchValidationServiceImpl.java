package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import com.securecommerce.platform.fraud.entity.FraudMlExperiment;
import com.securecommerce.platform.fraud.entity.FraudTrustedLabel;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudDatasetVersionRepository;
import com.securecommerce.platform.fraud.repository.FraudMlExperimentRepository;
import com.securecommerce.platform.fraud.repository.FraudTrustedLabelRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Duration;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResearchValidationServiceImpl implements ResearchValidationService {

    private static final int MIN_TOTAL_SAMPLES = 50;
    private static final int MIN_POSITIVE_SAMPLES = 10;
    private static final int MIN_NEGATIVE_SAMPLES = 20;

    private final FraudTrustedLabelRepository labelRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudMlExperimentRepository experimentRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getDatasetSufficiency(String datasetVersion) {
        List<FraudTrustedLabel> labels = labelRepository.findAll(PageRequest.of(0, 5000)).getContent();
        FraudDatasetVersion ds = (datasetVersion != null && !datasetVersion.isBlank())
                ? datasetVersionRepository.findByDatasetVersion(datasetVersion.trim())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion))
                : null;

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("datasetVersion", ds != null ? ds.getDatasetVersion() : "ALL_TRUSTED_LABELS");

        if (labels.isEmpty()) {
            res.put("status", "NO_DATA");
            res.put("totalSamples", 0);
            res.put("positiveSamples", 0);
            res.put("negativeSamples", 0);
            res.put("temporalSpanDays", 0.0);
            res.put("distinctCustomers", 0);
            res.put("leakageStatus", ds != null ? ds.getLeakageStatus() : "UNKNOWN");
            res.put("reasons", List.of("Zero trusted fraud labels exist; dataset is not ready for statistical research."));
            return res;
        }

        int pos = 0;
        int neg = 0;
        Set<Long> customers = new HashSet<>();
        Instant minTs = null;
        Instant maxTs = null;

        for (FraudTrustedLabel l : labels) {
            if ("CONFIRMED_FRAUD".equals(l.getAdjudicationOutcome())) pos++;
            if ("CONFIRMED_LEGITIMATE".equals(l.getAdjudicationOutcome())) neg++;
            if (l.getOrder() != null) {
                if (l.getOrder().getCustomer() != null) {
                    customers.add(l.getOrder().getCustomer().getId());
                }
                Instant created = l.getOrder().getCreatedAt();
                if (created != null) {
                    if (minTs == null || created.isBefore(minTs)) minTs = created;
                    if (maxTs == null || created.isAfter(maxTs)) maxTs = created;
                }
            }
        }

        double spanDays = (minTs != null && maxTs != null)
                ? round2(Duration.between(minTs, maxTs).toHours() / 24.0)
                : 0.0;
        int labeled = pos + neg;
        List<String> reasons = new ArrayList<>();
        String status;
        if (ds != null && !"PASSED".equalsIgnoreCase(ds.getLeakageStatus())) {
            status = "GROUP_LEAKAGE_RISK";
            reasons.add("Dataset failed leakage validation.");
        } else if (labeled < MIN_TOTAL_SAMPLES) {
            status = "INSUFFICIENT_DATA";
            reasons.add("Confirmed labeled samples (" + labeled + ") < " + MIN_TOTAL_SAMPLES + ".");
        } else if (pos < MIN_POSITIVE_SAMPLES) {
            status = "INSUFFICIENT_POSITIVE_SAMPLES";
            reasons.add("Confirmed fraud samples (" + pos + ") < " + MIN_POSITIVE_SAMPLES + ".");
        } else if (neg < MIN_NEGATIVE_SAMPLES) {
            status = "INSUFFICIENT_NEGATIVE_SAMPLES";
            reasons.add("Confirmed legitimate samples (" + neg + ") < " + MIN_NEGATIVE_SAMPLES + ".");
        } else if (spanDays < 7.0) {
            status = "TEMPORAL_COVERAGE_INSUFFICIENT";
            reasons.add("Temporal coverage (" + spanDays + " days) < 7.0 days.");
        } else if (customers.size() < 5) {
            status = "GROUP_LEAKAGE_RISK";
            reasons.add("Distinct customer groups (" + customers.size() + ") < 5.");
        } else {
            status = (labeled >= 200 && pos >= 30) ? "READY_FOR_ADVANCED_VALIDATION" : "READY_FOR_RESEARCH";
        }

        res.put("status", status);
        res.put("totalSamples", labels.size());
        res.put("confirmedSamples", labeled);
        res.put("positiveSamples", pos);
        res.put("negativeSamples", neg);
        res.put("temporalSpanDays", spanDays);
        res.put("distinctCustomers", customers.size());
        res.put("leakageStatus", ds != null ? ds.getLeakageStatus() : "NOT_CHECKED");
        res.put("reasons", reasons);
        return res;
    }

    @Override
    public Map<String, Object> getConfidenceReport(String datasetVersion) {
        Map<String, Object> suff = getDatasetSufficiency(datasetVersion);
        if (!List.of("READY_FOR_RESEARCH", "READY_FOR_ADVANCED_VALIDATION").contains(String.valueOf(suff.get("status")))) {
            return Map.of(
                    "status", "INSUFFICIENT_DATA",
                    "advisoryOnly", true,
                    "confidenceLevel", 0.95,
                    "metrics", Map.of(),
                    "limitations", List.of("Bootstrap confidence intervals withheld until dataset sufficiency passes."),
                    "sufficiencyStatus", suff.get("status")
            );
        }
        return Map.of(
                "status", "AWAITING_PYTHON_VALIDATION_RUN",
                "advisoryOnly", true,
                "confidenceLevel", 0.95,
                "metrics", Map.of(),
                "limitations", List.of("Run offline Python statistical_confidence module on the exported dataset to populate bootstrap CIs.")
        );
    }

    @Override
    public Map<String, Object> getRobustnessAnalysis(String datasetVersion) {
        List<FraudMlExperiment> completed = experimentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100))
                .getContent().stream()
                .filter(e -> "COMPLETED".equalsIgnoreCase(e.getStatus()))
                .filter(e -> datasetVersion == null || datasetVersion.isBlank() || datasetVersion.equals(e.getDatasetVersion()))
                .toList();

        if (completed.size() < 2) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "INSUFFICIENT_RUNS");
            out.put("advisoryOnly", true);
            out.put("runCount", completed.size());
            out.put("stabilityScore", null);
            out.put("limitations", List.of("At least 2 completed offline experiments on the same dataset are required for stability analysis."));
            return out;
        }

        List<Double> f1s = new ArrayList<>();
        for (FraudMlExperiment e : completed) {
            Map<String, Object> m = fromJson(e.getMetricsJson());
            if (m.get("f1") instanceof Number n) f1s.add(n.doubleValue());
        }

        if (f1s.size() < 2) {
            Map<String, Object> out = new LinkedHashMap<>();
            out.put("status", "INSUFFICIENT_METRICS");
            out.put("advisoryOnly", true);
            out.put("runCount", completed.size());
            out.put("stabilityScore", null);
            out.put("limitations", List.of("Completed experiments lack F1 metrics for variability calculation."));
            return out;
        }

        double mean = f1s.stream().mapToDouble(Double::doubleValue).average().orElse(0.0);
        double var = f1s.stream().mapToDouble(v -> Math.pow(v - mean, 2)).average().orElse(0.0);
        double std = Math.sqrt(var);
        double cv = std / Math.max(Math.abs(mean), 1e-6);
        double stabilityScore = round2(100.0 * Math.max(0.0, 1.0 - cv));

        return Map.of(
                "status", "COMPUTED",
                "advisoryOnly", true,
                "runCount", f1s.size(),
                "f1Mean", round4(mean),
                "f1Std", round4(std),
                "stabilityScore", stabilityScore,
                "methodology", "Stability score = 100 * max(0, 1 - CV(F1 across completed runs))."
        );
    }

    @Override
    public Map<String, Object> getOperatingPoints(Double minPrecision, Double minRecall, Double maxFpr) {
        double minP = minPrecision != null ? clamp01(minPrecision, "minPrecision") : 0.70;
        double minR = minRecall != null ? clamp01(minRecall, "minRecall") : 0.60;
        double maxF = maxFpr != null ? clamp01(maxFpr, "maxFpr") : 0.15;

        List<FraudMlExperiment> completed = experimentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 20))
                .getContent().stream()
                .filter(e -> "COMPLETED".equalsIgnoreCase(e.getStatus()))
                .toList();

        if (completed.isEmpty()) {
            return Map.of(
                    "status", "NO_EXPERIMENTS",
                    "advisoryOnly", true,
                    "optimizationPartition", "VALIDATION_ONLY",
                    "constraints", Map.of("minPrecision", minP, "minRecall", minR, "maxFpr", maxF),
                    "note", "No completed offline experiments available for threshold operating-point analysis."
            );
        }

        return Map.of(
                "status", "AVAILABLE",
                "advisoryOnly", true,
                "optimizationPartition", "VALIDATION_ONLY",
                "constraints", Map.of("minPrecision", minP, "minRecall", minR, "maxFpr", maxF),
                "experimentCount", completed.size()
        );
    }

    @Override
    @Transactional
    public Map<String, Object> estimateWorkload(Map<String, Object> payload, String adminEmail, String ipAddress) {
        double flaggedRate = payload.get("flaggedRate") instanceof Number n ? clamp01(n.doubleValue(), "flaggedRate") : 0.05;
        double precision = payload.get("precision") instanceof Number n ? clamp01(n.doubleValue(), "precision") : 0.50;
        int dailyTx = payload.get("dailyTxVolume") instanceof Number n ? n.intValue() : 10_000;
        double avgMin = payload.get("avgReviewMinutes") instanceof Number n ? n.doubleValue() : 8.0;
        double workHours = payload.get("workHoursPerDay") instanceof Number n ? n.doubleValue() : 7.5;
        int reviewers = payload.get("reviewersAvailable") instanceof Number n ? n.intValue() : 5;

        if (dailyTx < 1 || dailyTx > 10_000_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "dailyTxVolume must be in [1, 10000000]");
        }
        if (avgMin <= 0 || avgMin > 480 || workHours <= 0 || workHours > 24 || reviewers < 1 || reviewers > 10_000) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid review capacity parameters.");
        }

        double alertsPer1k = round2(flaggedRate * 1000.0);
        double fraudAlertsPer1k = round2(alertsPer1k * precision);
        double legitAlertsPer1k = round2(alertsPer1k * (1.0 - precision));
        double dailyAlerts = round2(dailyTx * flaggedRate);
        double weeklyAlerts = round2(dailyAlerts * 7.0);
        double monthlyAlerts = round2(dailyAlerts * 30.0);
        double dailyHours = round2(dailyAlerts * avgMin / 60.0);
        double staffNeeded = round2(dailyHours / workHours);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("RESEARCH_WORKLOAD_ESTIMATED")
                .performedBy(adminEmail != null ? adminEmail : "system")
                .details("Hypothetical workload estimate: dailyTx=" + dailyTx + ", flaggedRate=" + flaggedRate)
                .ipAddress(ipAddress)
                .build());

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("label", "HYPOTHETICAL_RESEARCH_ESTIMATES");
        res.put("isHypothetical", true);
        res.put("alertsPer1kTx", alertsPer1k);
        res.put("fraudAlertsPer1kTx", fraudAlertsPer1k);
        res.put("legitimateAlertsPer1kTx", legitAlertsPer1k);
        res.put("projectedDailyAlerts", dailyAlerts);
        res.put("projectedWeeklyAlerts", weeklyAlerts);
        res.put("projectedMonthlyAlerts", monthlyAlerts);
        res.put("estimatedDailyReviewHours", dailyHours);
        res.put("estimatedReviewersRequired", staffNeeded);
        res.put("dailyCapacityGapHours", round2(dailyHours - reviewers * workHours));
        return res;
    }

    @Override
    public Map<String, Object> getPairedRuleVsMlComparison(String datasetVersion) {
        Map<String, Object> suff = getDatasetSufficiency(datasetVersion);
        if ("NO_DATA".equals(suff.get("status")) || ((Number) suff.getOrDefault("confirmedSamples", 0)).intValue() == 0) {
            return Map.of(
                    "status", "REFUSED_INSUFFICIENT_GROUND_TRUTH",
                    "advisoryOnly", true,
                    "reason", "Paired rule-vs-ML comparison requires trusted adjudicated ground-truth labels."
            );
        }
        return Map.of(
                "status", "AWAITING_PAIRED_EVALUATION",
                "advisoryOnly", true,
                "confirmedSamples", suff.get("confirmedSamples"),
                "note", "Rule engine remains authoritative; paired McNemar/bootstrap evaluation runs offline once ML predictions exist."
        );
    }

    @Override
    @Transactional
    public Map<String, Object> getDecisionReport(String datasetVersion, String adminEmail, String ipAddress) {
        Map<String, Object> suff = getDatasetSufficiency(datasetVersion);
        Map<String, Object> conf = getConfidenceReport(datasetVersion);
        Map<String, Object> rob = getRobustnessAnalysis(datasetVersion);
        Map<String, Object> paired = getPairedRuleVsMlComparison(datasetVersion);

        String suffStatus = String.valueOf(suff.get("status"));
        String overallStatus;
        if ("NO_DATA".equals(suffStatus)) {
            overallStatus = "INSUFFICIENT_DATA";
        } else if (!List.of("READY_FOR_RESEARCH", "READY_FOR_ADVANCED_VALIDATION").contains(suffStatus)) {
            overallStatus = "NOT_READY";
        } else if (!"COMPUTED".equals(rob.get("status"))) {
            overallStatus = "NEEDS_MORE_VALIDATION";
        } else {
            overallStatus = "RESEARCH_ONLY";
        }

        auditLogRepository.save(FraudAuditLog.builder()
                .action("RESEARCH_DECISION_REPORT_GENERATED")
                .performedBy(adminEmail != null ? adminEmail : "system")
                .details("Generated Sprint 12 decision report: status=" + overallStatus)
                .ipAddress(ipAddress)
                .build());

        Map<String, Object> report = new LinkedHashMap<>();
        report.put("reportVersion", "1.0.0");
        report.put("generatedAt", Instant.now().toString());
        report.put("datasetVersion", datasetVersion != null && !datasetVersion.isBlank() ? datasetVersion : "ALL_TRUSTED_LABELS");
        report.put("overallResearchStatus", overallStatus);
        report.put("authorizesShadowMode", false);
        report.put("liveMlActive", false);
        report.put("datasetSufficiency", suff);
        report.put("statisticalConfidence", conf);
        report.put("robustness", rob);
        report.put("ruleVsMlComparison", paired);
        report.put("limitations", List.of(
                "READY_FOR_SHADOW_REVIEW never automatically activates or approves any ML model.",
                "Rule-based fraud engine remains authoritative."
        ));
        return report;
    }

    @Override
    public Page<Map<String, Object>> getValidationHistory(Pageable pageable) {
        return datasetVersionRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(ds -> Map.of(
                        "datasetVersion", ds.getDatasetVersion(),
                        "readinessStatus", ds.getReadinessStatus(),
                        "leakageStatus", ds.getLeakageStatus(),
                        "eligibleCount", ds.getEligibleCount(),
                        "createdAt", ds.getCreatedAt()
                ));
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
    }

    private static double clamp01(double val, String field) {
        if (val < 0.0 || val > 1.0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " must be in [0.0, 1.0]");
        }
        return val;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
    }

    private static double round4(double v) {
        return Math.round(v * 10000.0) / 10000.0;
    }
}
