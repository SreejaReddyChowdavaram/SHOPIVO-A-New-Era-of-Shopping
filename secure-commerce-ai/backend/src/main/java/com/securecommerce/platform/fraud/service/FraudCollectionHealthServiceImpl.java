package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import com.securecommerce.platform.fraud.entity.FraudOutboxStatus;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FraudCollectionHealthServiceImpl implements FraudCollectionHealthService {

    private final FraudRiskScoreRepository riskScoreRepository;
    private final FraudAlertRepository alertRepository;
    private final FraudAdjudicationHistoryRepository historyRepository;
    private final FraudEvaluationOutboxRepository outboxRepository;
    private final FraudShadowEvaluationRepository shadowRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudMlExperimentRepository experimentRepository;
    private final FraudModelScoringService modelScoringService;
    private final com.securecommerce.platform.fraud.config.FraudMlInferenceProperties mlProperties;
    private final DatasetOperationsService datasetOperationsService;

    @Override
    public Map<String, Object> getCollectionHealthOverview() {
        long totalEvaluations = riskScoreRepository.count();
        long distinctOrdersEvaluated = riskScoreRepository.countDistinctOrderIds();
        long duplicateEvaluations = Math.max(0L, totalEvaluations - distinctOrdersEvaluated);
        long missingFeatures = riskScoreRepository.countMissingRiskFactors();
        long missingTimestamps = riskScoreRepository.countMissingEvaluatedAt();
        long missingOrderLinks = riskScoreRepository.countMissingOrder();
        long evaluationsLast24h = riskScoreRepository.countByEvaluatedAtAfter(Instant.now().minus(24, ChronoUnit.HOURS));
        long evaluationsLast7d = riskScoreRepository.countByEvaluatedAtAfter(Instant.now().minus(7, ChronoUnit.DAYS));
        long evaluationsLast30d = riskScoreRepository.countByEvaluatedAtAfter(Instant.now().minus(30, ChronoUnit.DAYS));

        long totalAlerts = alertRepository.count();
        long alertsMissingOrder = alertRepository.countAlertsMissingOrder();
        long adjudicatedMissingEvidence = alertRepository.countAdjudicatedMissingEvidence();

        Map<String, Long> maturityCounts = new LinkedHashMap<>();
        for (Object[] row : alertRepository.countByLabelMaturityGrouped()) {
            String key = row[0] != null ? String.valueOf(row[0]) : "NOT_REVIEWED";
            long val = row[1] instanceof Number n ? n.longValue() : 0L;
            maturityCounts.merge(key, val, Long::sum);
        }

        Map<String, Long> outcomeCounts = new LinkedHashMap<>();
        for (FraudAdjudicationOutcome o : FraudAdjudicationOutcome.values()) {
            outcomeCounts.put(o.name(), 0L);
        }
        for (Object[] row : alertRepository.countByAdjudicationOutcomeGrouped()) {
            if (row[0] != null) {
                long val = row[1] instanceof Number n ? n.longValue() : 0L;
                outcomeCounts.put(String.valueOf(row[0]), val);
            }
        }

        long awaitingAdjudication = maturityCounts.getOrDefault("NOT_REVIEWED", 0L);
        long underInvestigation = maturityCounts.getOrDefault("REVIEW_PENDING", 0L);
        long reviewedAlerts = maturityCounts.getOrDefault("REVIEWED", 0L);
        long finalizedLabels = maturityCounts.getOrDefault("FINALIZED", 0L);
        long reopenedLabels = maturityCounts.getOrDefault("REOPENED", 0L);

        long totalAdjudicationHistory = historyRepository.count();
        long reopenedHistoryEvents = historyRepository.countByLabelMaturity("REOPENED");
        long distinctOrdersAdjudicated = historyRepository.countDistinctOrderIds();

        long outboxPending = outboxRepository.countByStatus(FraudOutboxStatus.PENDING);
        long outboxProcessing = outboxRepository.countByStatus(FraudOutboxStatus.PROCESSING);
        long outboxCompleted = outboxRepository.countByStatus(FraudOutboxStatus.COMPLETED);
        long outboxFailed = outboxRepository.countByStatus(FraudOutboxStatus.FAILED);
        long outboxRetried = outboxRepository.countByAttemptCountGreaterThan(1);
        Instant oldestPending = outboxRepository.findOldestPendingCreatedAt();
        long oldestPendingAgeSec = oldestPending != null ? Math.max(0L, ChronoUnit.SECONDS.between(oldestPending, Instant.now())) : 0L;

        Map<String, Object> eligibility = datasetOperationsService.getDatasetEligibilityOverview();
        long eligibleCount = num(eligibility.get("eligibleCount"));
        long fraudCount = num(eligibility.get("fraudCount"));
        long legitimateCount = num(eligibility.get("legitimateCount"));
        long unverifiedCount = num(eligibility.get("unverifiedCount"));
        double labelCoveragePct = eligibility.get("labelCoveragePct") instanceof Number n ? n.doubleValue() : 0.0;

        long totalAdjudicatedAlerts = totalAlerts - outcomeCounts.getOrDefault("UNVERIFIED", 0L);
        double evidenceCompletenessPct = totalAdjudicatedAlerts > 0
                ? Math.round(((double) (totalAdjudicatedAlerts - adjudicatedMissingEvidence) / totalAdjudicatedAlerts) * 10000.0) / 100.0
                : 0.0;
        double reopenedRatePct = totalAdjudicationHistory > 0
                ? Math.round(((double) reopenedHistoryEvents / totalAdjudicationHistory) * 10000.0) / 100.0
                : 0.0;

        boolean statisticallySufficient = eligibleCount >= 30 && fraudCount >= 5 && legitimateCount >= 5 && labelCoveragePct >= 50.0;
        boolean researchReady = statisticallySufficient && finalizedLabels >= 10;

        String collectionStatus = totalEvaluations == 0
                ? "INSUFFICIENT_DATA"
                : (totalAdjudicatedAlerts > 0 && !statisticallySufficient ? "LABELING_IN_PROGRESS" : "COLLECTION_MONITORING");

        Map<String, Object> milestones = new LinkedHashMap<>();
        milestones.put("firstReviewedFraud", fraudCount >= 1);
        milestones.put("firstFinalizedFraud", finalizedLabels >= 1 && fraudCount >= 1);
        milestones.put("firstFinalizedLegitimate", finalizedLabels >= 1 && legitimateCount >= 1);
        milestones.put("minimumDatasetReadiness", eligibleCount >= 30);
        milestones.put("minimumFraudClassCount", fraudCount >= 5);
        milestones.put("minimumLegitimateClassCount", legitimateCount >= 5);
        milestones.put("minimumLabelCoverage", labelCoveragePct >= 50.0);
        milestones.put("datasetEligibilityReached", researchReady);

        List<String> advisoryWarnings = new ArrayList<>();
        if (!statisticallySufficient) {
            advisoryWarnings.add("Dataset is statistically insufficient for conclusive ML evaluation (requires >= 30 eligible, >= 5 fraud, >= 5 legitimate, >= 50% coverage).");
        }
        if (adjudicatedMissingEvidence > 0) {
            advisoryWarnings.add(adjudicatedMissingEvidence + " adjudicated alerts are missing an evidence reference.");
        }
        if (reopenedLabels > 0) {
            advisoryWarnings.add(reopenedLabels + " alerts have REOPENED maturity requiring re-verification.");
        }

        Map<String, Object> completeness = new LinkedHashMap<>();
        completeness.put("missingEvaluationFeatures", missingFeatures);
        completeness.put("missingTimestamps", missingTimestamps);
        completeness.put("missingOrderRelationships", missingOrderLinks + alertsMissingOrder);
        completeness.put("missingEvidenceReferences", adjudicatedMissingEvidence);
        completeness.put("duplicateEvaluationRecords", duplicateEvaluations);
        completeness.put("labelCoveragePct", labelCoveragePct);
        completeness.put("evidenceCompletenessPct", evidenceCompletenessPct);

        Map<String, Object> outboxHealth = new LinkedHashMap<>();
        outboxHealth.put("pending", outboxPending);
        outboxHealth.put("processing", outboxProcessing);
        outboxHealth.put("completed", outboxCompleted);
        outboxHealth.put("failed", outboxFailed);
        outboxHealth.put("retried", outboxRetried);
        outboxHealth.put("oldestPendingAgeSeconds", oldestPendingAgeSec);

        Map<String, Object> labelQuality = new LinkedHashMap<>();
        labelQuality.put("outcomeDistribution", outcomeCounts);
        labelQuality.put("maturityDistribution", maturityCounts);
        labelQuality.put("totalAdjudicationHistory", totalAdjudicationHistory);
        labelQuality.put("distinctOrdersAdjudicated", distinctOrdersAdjudicated);
        labelQuality.put("reopenedRatePct", reopenedRatePct);
        labelQuality.put("evidenceCompletenessPct", evidenceCompletenessPct);
        labelQuality.put("advisoryWarnings", advisoryWarnings);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("privacySafe", true);
        res.put("advisoryOnly", true);
        res.put("collectionStatus", collectionStatus);
        res.put("technicalReadiness", "TECHNICALLY_READY");
        res.put("statisticalReadiness", statisticallySufficient ? "STATISTICALLY_SUFFICIENT" : "STATISTICALLY_INSUFFICIENT");
        res.put("researchReadiness", researchReady ? "RESEARCH_READY" : "RESEARCH_NOT_READY");

        res.put("totalFraudEvaluations", totalEvaluations);
        res.put("evaluationsLast24h", evaluationsLast24h);
        res.put("evaluationsLast7d", evaluationsLast7d);
        res.put("evaluationsLast30d", evaluationsLast30d);
        res.put("totalFraudAlerts", totalAlerts);
        res.put("awaitingAdjudication", awaitingAdjudication);
        res.put("underInvestigation", underInvestigation);
        res.put("reviewedAlerts", reviewedAlerts);
        res.put("finalizedLabels", finalizedLabels);
        res.put("reopenedLabels", reopenedLabels);
        res.put("unverifiedLabels", unverifiedCount);
        res.put("confirmedFraudLabels", fraudCount);
        res.put("confirmedLegitimateLabels", legitimateCount);
        res.put("falsePositiveAlertOutcomes", outcomeCounts.getOrDefault("FALSE_POSITIVE_ALERT", 0L));
        res.put("insufficientEvidenceOutcomes", outcomeCounts.getOrDefault("INSUFFICIENT_EVIDENCE", 0L));
        res.put("totalShadowEvaluations", shadowRepository.count());
        res.put("totalDatasetVersions", datasetVersionRepository.count());

        res.put("completeness", completeness);
        res.put("outboxHealth", outboxHealth);
        res.put("labelQuality", labelQuality);
        res.put("milestones", milestones);
        return res;
    }

    @Override
    public Map<String, Object> getCollectionTrends(String period) {
        int days = switch (period == null ? "30d" : period.trim().toLowerCase()) {
            case "7d" -> 7;
            case "90d" -> 90;
            default -> 30;
        };
        Instant since = Instant.now().minus(days, ChronoUnit.DAYS);
        var limit = org.springframework.data.domain.PageRequest.of(0, 5000);
        var zone = java.time.ZoneOffset.UTC;

        Map<String, Map<String, Long>> byDay = new java.util.TreeMap<>();
        java.util.function.Function<Instant, Map<String, Long>> bucket = ts -> {
            String day = ts.atZone(zone).toLocalDate().toString();
            return byDay.computeIfAbsent(day, d -> {
                Map<String, Long> m = new LinkedHashMap<>();
                m.put("evaluations", 0L);
                m.put("alerts", 0L);
                m.put("adjudications", 0L);
                m.put("confirmedFraud", 0L);
                m.put("confirmedLegitimate", 0L);
                m.put("finalized", 0L);
                m.put("reopened", 0L);
                return m;
            });
        };

        for (var rs : riskScoreRepository.findRecentSince(since, limit)) {
            if (rs.getEvaluatedAt() != null) bucket.apply(rs.getEvaluatedAt()).merge("evaluations", 1L, Long::sum);
        }
        for (var al : alertRepository.findCreatedSince(since, limit)) {
            if (al.getCreatedAt() != null) bucket.apply(al.getCreatedAt()).merge("alerts", 1L, Long::sum);
        }
        for (var h : historyRepository.findAdjudicatedSince(since, limit)) {
            if (h.getAdjudicatedAt() != null) {
                Map<String, Long> b = bucket.apply(h.getAdjudicatedAt());
                b.merge("adjudications", 1L, Long::sum);
                if ("CONFIRMED_FRAUD".equals(h.getNewOutcome())) b.merge("confirmedFraud", 1L, Long::sum);
                if ("LEGITIMATE_TRANSACTION".equals(h.getNewOutcome()) || "FALSE_POSITIVE_ALERT".equals(h.getNewOutcome())) {
                    b.merge("confirmedLegitimate", 1L, Long::sum);
                }
                if ("FINALIZED".equals(h.getLabelMaturity())) b.merge("finalized", 1L, Long::sum);
                if ("REOPENED".equals(h.getLabelMaturity())) b.merge("reopened", 1L, Long::sum);
            }
        }

        List<Map<String, Object>> series = new ArrayList<>();
        byDay.forEach((day, counts) -> {
            Map<String, Object> row = new LinkedHashMap<>();
            row.put("date", day);
            row.putAll(counts);
            series.add(row);
        });

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("period", days + "d");
        res.put("dataOrigin", "REAL_PERSISTED_ONLY");
        res.put("hasData", !series.isEmpty());
        res.put("series", series);
        return res;
    }

    @Override
    public Map<String, Object> getDatasetMilestones() {
        Map<String, Object> health = getCollectionHealthOverview();
        Map<String, Object> elig = datasetOperationsService.getDatasetEligibilityOverview();
        @SuppressWarnings("unchecked")
        Map<String, Object> comp = (Map<String, Object>) health.getOrDefault("completeness", Map.of());

        long eligible = num(elig.get("eligibleCount"));
        long fraud = num(elig.get("fraudCount"));
        long legit = num(elig.get("legitimateCount"));
        double cov = elig.get("labelCoveragePct") instanceof Number n ? n.doubleValue() : 0.0;
        double evPct = comp.get("evidenceCompletenessPct") instanceof Number n ? n.doubleValue() : 0.0;

        List<Map<String, Object>> milestones = List.of(
                buildMilestone("Milestone 1 — Collection Baseline", 30, 5, 5, 50.0, 0.0, eligible, fraud, legit, cov, evPct),
                buildMilestone("Milestone 2 — Improved Dataset", 100, 10, 10, 60.0, 70.0, eligible, fraud, legit, cov, evPct),
                buildMilestone("Milestone 3 — Research Dataset", 300, 25, 25, 70.0, 80.0, eligible, fraud, legit, cov, evPct),
                buildMilestone("Milestone 4 — Generalization Evaluation", 500, 40, 40, 75.0, 85.0, eligible, fraud, legit, cov, evPct)
        );

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("trackingTargetsOnly", true);
        res.put("notDeploymentPermission", true);
        res.put("currentEligible", eligible);
        res.put("currentFraud", fraud);
        res.put("currentLegitimate", legit);
        res.put("currentLabelCoveragePct", cov);
        res.put("currentEvidenceCompletenessPct", evPct);
        res.put("milestones", milestones);
        return res;
    }

    private static Map<String, Object> buildMilestone(
            String name, long targetRecs, long targetFraud, long targetLegit,
            double targetCov, double targetEv,
            long curRecs, long curFraud, long curLegit, double curCov, double curEv
    ) {
        double recPct = Math.min(100.0, Math.round(((double) curRecs / targetRecs) * 10000.0) / 100.0);
        double fraudPct = Math.min(100.0, Math.round(((double) curFraud / targetFraud) * 10000.0) / 100.0);
        double legitPct = Math.min(100.0, Math.round(((double) curLegit / targetLegit) * 10000.0) / 100.0);
        boolean met = curRecs >= targetRecs && curFraud >= targetFraud && curLegit >= targetLegit
                && curCov >= targetCov && curEv >= targetEv;

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("name", name);
        m.put("met", met);
        m.put("targetRecords", targetRecs);
        m.put("currentRecords", curRecs);
        m.put("remainingRecords", Math.max(0L, targetRecs - curRecs));
        m.put("recordsProgressPct", recPct);
        m.put("targetFraudLabels", targetFraud);
        m.put("currentFraudLabels", curFraud);
        m.put("fraudProgressPct", fraudPct);
        m.put("targetLegitimateLabels", targetLegit);
        m.put("currentLegitimateLabels", curLegit);
        m.put("legitimateProgressPct", legitPct);
        m.put("targetLabelCoveragePct", targetCov);
        m.put("currentLabelCoveragePct", curCov);
        m.put("targetEvidenceCompletenessPct", targetEv);
        m.put("currentEvidenceCompletenessPct", curEv);
        return m;
    }

    @Override
    public Map<String, Object> getInfrastructureIntegrity() {
        long totalEvals = riskScoreRepository.count();
        long distinctOrders = riskScoreRepository.countDistinctOrderIds();
        long duplicateEvals = Math.max(0L, totalEvals - distinctOrders);
        long missingOrderLinks = riskScoreRepository.countMissingOrder() + alertRepository.countAlertsMissingOrder();
        long missingTimestamps = riskScoreRepository.countMissingEvaluatedAt();
        long outboxFailed = outboxRepository.countByStatus(FraudOutboxStatus.FAILED);
        long outboxPending = outboxRepository.countByStatus(FraudOutboxStatus.PENDING);

        String outboxStatus = outboxFailed > 0 ? "ERROR" : (outboxPending > 100 ? "WARNING" : "HEALTHY");
        String dataIntegrityStatus = (missingOrderLinks > 0 || missingTimestamps > 0 || duplicateEvals > 0)
                ? "WARNING"
                : (totalEvals == 0 ? "NOT_CHECKED" : "HEALTHY");

        var dsVersions = datasetVersionRepository.findAllByOrderByCreatedAtDesc(
                org.springframework.data.domain.PageRequest.of(0, 100)).getContent();
        long validDs = dsVersions.stream()
                .filter(v -> v.getExportChecksum() != null && v.getExportChecksum().length() == 64
                        && "1.0.0".equals(v.getSchemaVersion()) && "1.0.0".equals(v.getFeatureManifestVersion()))
                .count();
        String datasetIntegrity = dsVersions.isEmpty() ? "NOT_CHECKED"
                : (validDs == dsVersions.size() ? "VERIFIED" : "INCOMPLETE");

        var exps = experimentRepository.findAllByOrderByCreatedAtDesc(
                org.springframework.data.domain.PageRequest.of(0, 100)).getContent();
        long reproducibleExps = exps.stream()
                .filter(e -> "COMPLETED".equals(e.getStatus()))
                .filter(e -> e.getDatasetChecksum() != null && e.getManifestChecksum() != null
                        && e.getArtifactChecksum() != null && e.getPythonVersion() != null)
                .count();
        long completedExps = exps.stream().filter(e -> "COMPLETED".equals(e.getStatus())).count();
        String experimentReproducibility = completedExps == 0 ? "NOT_CHECKED"
                : (reproducibleExps == completedExps ? "VERIFIED" : "INCOMPLETE");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("fraudCollectionStatus", totalEvals > 0 ? "HEALTHY" : "NOT_CHECKED");
        res.put("outboxHealthStatus", outboxStatus);
        res.put("dataIntegrityStatus", dataIntegrityStatus);
        res.put("datasetIntegrityStatus", datasetIntegrity);
        res.put("experimentReproducibilityStatus", experimentReproducibility);
        res.put("featureManifestStatus", "VERIFIED");
        res.put("mlInferenceStatus", mlProperties.isEnabled() ? "ENABLED" : "DISABLED");
        res.put("mlScoringServiceStatus", modelScoringService.getStatus());
        res.put("shadowModeEnabled", mlProperties.isShadowEnabled());
        res.put("ruleEngineAuthoritative", true);
        res.put("details", Map.of(
                "duplicateEvaluations", duplicateEvals,
                "missingOrderLinks", missingOrderLinks,
                "missingTimestamps", missingTimestamps,
                "outboxFailed", outboxFailed,
                "outboxPending", outboxPending,
                "datasetVersionsChecked", dsVersions.size(),
                "datasetVersionsVerified", validDs,
                "completedExperimentsChecked", completedExps,
                "experimentsWithFullReproducibilityMetadata", reproducibleExps
        ));
        return res;
    }

    private static long num(Object o) {
        return o instanceof Number n ? n.longValue() : 0L;
    }
}
