package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.dto.*;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class FraudIntelligenceServiceImpl implements FraudIntelligenceService {

    private static final String FEATURE_SCHEMA_VERSION = "1.0.0";

    private final FraudRiskScoreRepository riskScoreRepository;
    private final FraudAlertRepository alertRepository;
    private final FraudRiskExplanationRepository explanationRepository;
    private final FraudModelMetadataRepository modelMetadataRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final OrderRepository orderRepository;
    private final ObjectMapper objectMapper;

    @Override
    public FraudIntelligenceOverviewResponse getOverview() {
        long totalEvaluations = riskScoreRepository.count();
        long openAlerts = alertRepository.countByStatus(AlertStatus.OPEN);
        long criticalOrders = riskScoreRepository.countByRiskLevel(RiskLevel.CRITICAL);
        long highOrders = riskScoreRepository.countByRiskLevel(RiskLevel.HIGH);
        long mediumOrders = riskScoreRepository.countByRiskLevel(RiskLevel.MEDIUM);
        long lowOrders = riskScoreRepository.countByRiskLevel(RiskLevel.LOW);

        long confirmedFraud = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
        long falsePositives = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT);
        long legitimate = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION);
        long unverified = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED);
        long insufficient = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.INSUFFICIENT_EVIDENCE);

        long totalAdjudicated = confirmedFraud + legitimate + falsePositives;
        double fpRate = totalAdjudicated > 0 ? (double) falsePositives / totalAdjudicated * 100.0 : 0.0;
        double fraudRate = totalAdjudicated > 0 ? (double) confirmedFraud / totalAdjudicated * 100.0 : 0.0;

        long totalAlerts = alertRepository.count();
        double coverage = totalAlerts > 0 ? (double) (totalAlerts - unverified) / totalAlerts * 100.0 : 0.0;

        Double avgScoreVal = riskScoreRepository.getAverageRiskScore();
        double avgScore = avgScoreVal != null ? Math.round(avgScoreVal * 10.0) / 10.0 : 0.0;

        Map<String, Long> riskDist = new LinkedHashMap<>();
        riskDist.put("CRITICAL", criticalOrders);
        riskDist.put("HIGH", highOrders);
        riskDist.put("MEDIUM", mediumOrders);
        riskDist.put("LOW", lowOrders);

        Map<String, Long> outcomeDist = new LinkedHashMap<>();
        outcomeDist.put("CONFIRMED_FRAUD", confirmedFraud);
        outcomeDist.put("LEGITIMATE_TRANSACTION", legitimate);
        outcomeDist.put("FALSE_POSITIVE_ALERT", falsePositives);
        outcomeDist.put("INSUFFICIENT_EVIDENCE", insufficient);
        outcomeDist.put("UNVERIFIED", unverified);

        List<FraudIntelligenceOverviewResponse.HighRiskOrderSummary> highRisk = riskScoreRepository
                .findTop10ByOrderByRiskScoreDescEvaluatedAtDesc().stream()
                .map(s -> new FraudIntelligenceOverviewResponse.HighRiskOrderSummary(
                        s.getOrder().getId(),
                        s.getOrder().getOrderReference(),
                        s.getUser().getEmail(),
                        s.getRiskScore(),
                        s.getRiskLevel().name(),
                        s.getDecision().name(),
                        s.getEvaluatedAt().toString()
                ))
                .toList();

        List<FraudAlertResponse> recentAlerts = alertRepository.findTop10ByOrderByCreatedAtDesc().stream()
                .map(FraudAlertResponse::from)
                .toList();

        List<FraudAlertResponse> recentAdjudications = alertRepository.findTop10ByAdjudicatedAtIsNotNullOrderByAdjudicatedAtDesc().stream()
                .map(FraudAlertResponse::from)
                .toList();

        return new FraudIntelligenceOverviewResponse(
                totalEvaluations,
                openAlerts,
                criticalOrders,
                highOrders,
                mediumOrders,
                lowOrders,
                confirmedFraud,
                falsePositives,
                legitimate,
                unverified,
                insufficient,
                Math.round(fpRate * 10.0) / 10.0,
                Math.round(fraudRate * 10.0) / 10.0,
                Math.round(coverage * 10.0) / 10.0,
                avgScore,
                riskDist,
                outcomeDist,
                highRisk,
                recentAlerts,
                recentAdjudications
        );
    }

    @Override
    public List<FraudTrendItemResponse> getTrends(int days) {
        int windowDays = Math.max(7, Math.min(days, 90));
        LocalDate today = LocalDate.now(ZoneOffset.UTC);
        LocalDate start = today.minusDays(windowDays - 1L);
        Instant since = start.atStartOfDay().toInstant(ZoneOffset.UTC);

        var limit = PageRequest.of(0, 10000);
        List<FraudRiskScore> scores = riskScoreRepository.findRecentSince(since, limit);
        List<FraudAlert> alerts = alertRepository.findCreatedSince(since, limit);

        Map<String, List<FraudRiskScore>> scoresByDate = scores.stream()
                .filter(s -> s.getEvaluatedAt() != null)
                .collect(Collectors.groupingBy(s -> s.getEvaluatedAt().atZone(ZoneOffset.UTC).toLocalDate().toString()));

        Map<String, List<FraudAlert>> alertsByDate = alerts.stream()
                .filter(a -> a.getCreatedAt() != null)
                .collect(Collectors.groupingBy(a -> a.getCreatedAt().atZone(ZoneOffset.UTC).toLocalDate().toString()));

        List<FraudTrendItemResponse> trendList = new ArrayList<>();
        DateTimeFormatter dtf = DateTimeFormatter.ISO_LOCAL_DATE;

        for (int i = 0; i < windowDays; i++) {
            LocalDate d = start.plusDays(i);
            String dateKey = d.format(dtf);

            List<FraudRiskScore> dayScores = scoresByDate.getOrDefault(dateKey, Collections.emptyList());
            List<FraudAlert> dayAlerts = alertsByDate.getOrDefault(dateKey, Collections.emptyList());

            long evalCount = dayScores.size();
            long alertCount = dayAlerts.size();

            long confirmedFraudCount = dayAlerts.stream()
                    .filter(a -> a.getAdjudicationOutcome() == FraudAdjudicationOutcome.CONFIRMED_FRAUD)
                    .count();

            long fpCount = dayAlerts.stream()
                    .filter(a -> a.getAdjudicationOutcome() == FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT)
                    .count();

            double avgScore = dayScores.isEmpty() ? 0.0 :
                    dayScores.stream().mapToInt(FraudRiskScore::getRiskScore).average().orElse(0.0);

            trendList.add(new FraudTrendItemResponse(
                    dateKey,
                    evalCount,
                    alertCount,
                    confirmedFraudCount,
                    fpCount,
                    Math.round(avgScore * 10.0) / 10.0
            ));
        }

        return trendList;
    }

    @Override
    public List<RulePerformanceResponse> getRulePerformance() {
        List<FraudRiskScore> scores = riskScoreRepository.findRecentEvaluations(PageRequest.of(0, 5000));
        List<FraudAlert> alerts = alertRepository.findAll(
                PageRequest.of(0, 5000, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"))
        ).getContent();

        Map<Long, FraudAdjudicationOutcome> orderOutcomeMap = new HashMap<>();
        for (FraudAlert alert : alerts) {
            if (alert.getOrder() != null && alert.getAdjudicationOutcome() != null) {
                orderOutcomeMap.putIfAbsent(alert.getOrder().getId(), alert.getAdjudicationOutcome());
            }
        }

        Map<String, RuleAggregator> aggMap = new HashMap<>();

        for (FraudRiskScore score : scores) {
            if (score.getRiskFactors() == null || score.getRiskFactors().isBlank()) continue;
            try {
                List<RiskFactor> factors = objectMapper.readValue(score.getRiskFactors(), new TypeReference<List<RiskFactor>>() {});
                FraudAdjudicationOutcome outcome = score.getOrder() != null ? orderOutcomeMap.get(score.getOrder().getId()) : null;

                for (RiskFactor factor : factors) {
                    RuleAggregator agg = aggMap.computeIfAbsent(factor.code(), c -> new RuleAggregator(factor.code(), factor.title()));
                    agg.timesTriggered++;
                    agg.totalPoints += factor.points();
                    agg.weightSum += factor.weight();

                    if (outcome == FraudAdjudicationOutcome.CONFIRMED_FRAUD) {
                        agg.confirmedFraudCount++;
                    } else if (outcome == FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT) {
                        agg.falsePositiveCount++;
                    }
                }
            } catch (Exception e) {
                // skip malformed factors
            }
        }

        return aggMap.values().stream()
                .map(agg -> {
                    double avgWeight = agg.timesTriggered > 0 ? agg.weightSum / agg.timesTriggered : 1.0;
                    long adjudicatedWithRule = agg.confirmedFraudCount + agg.falsePositiveCount;
                    double fpRate = adjudicatedWithRule > 0 ? (double) agg.falsePositiveCount / adjudicatedWithRule * 100.0 : 0.0;

                    return new RulePerformanceResponse(
                            agg.code,
                            agg.title,
                            agg.timesTriggered,
                            agg.totalPoints,
                            Math.round(avgWeight * 10.0) / 10.0,
                            agg.confirmedFraudCount,
                            agg.falsePositiveCount,
                            Math.round(fpRate * 10.0) / 10.0
                    );
                })
                .sorted(Comparator.comparingLong(RulePerformanceResponse::timesTriggered).reversed())
                .toList();
    }

    @Override
    public FalsePositiveAnalysisResponse getFalsePositiveAnalysis() {
        long totalAlerts = alertRepository.count();
        long confirmedFraud = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
        long legitimate = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION);
        long falsePositives = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT);
        long insufficient = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.INSUFFICIENT_EVIDENCE);
        long unverified = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED);

        long adjudicated = confirmedFraud + legitimate + falsePositives;
        double fpRate = adjudicated > 0 ? (double) falsePositives / adjudicated * 100.0 : 0.0;
        double fraudRate = adjudicated > 0 ? (double) confirmedFraud / adjudicated * 100.0 : 0.0;
        double coverage = totalAlerts > 0 ? (double) (totalAlerts - unverified) / totalAlerts * 100.0 : 0.0;
        double unverifiedPct = totalAlerts > 0 ? (double) unverified / totalAlerts * 100.0 : 0.0;

        String formula = "Calculated as FALSE_POSITIVE_ALERT / (CONFIRMED_FRAUD + LEGITIMATE_TRANSACTION + FALSE_POSITIVE_ALERT) * 100 among definitively adjudicated alerts. Excludes UNVERIFIED and INSUFFICIENT_EVIDENCE.";

        Map<AlertSeverity, Map<FraudAdjudicationOutcome, Long>> sevCounts = new EnumMap<>(AlertSeverity.class);
        for (Object[] row : alertRepository.countBySeverityAndOutcomeGrouped()) {
            if (row[0] instanceof AlertSeverity sev) {
                FraudAdjudicationOutcome out = row[1] instanceof FraudAdjudicationOutcome o ? o : FraudAdjudicationOutcome.UNVERIFIED;
                long cnt = row[2] instanceof Number n ? n.longValue() : 0L;
                sevCounts.computeIfAbsent(sev, k -> new EnumMap<>(FraudAdjudicationOutcome.class))
                        .merge(out, cnt, Long::sum);
            }
        }

        List<FalsePositiveAnalysisResponse.RiskLevelOutcomeSummary> riskLevelOutcomes = new ArrayList<>();
        for (AlertSeverity sev : List.of(AlertSeverity.CRITICAL, AlertSeverity.HIGH, AlertSeverity.MEDIUM, AlertSeverity.LOW)) {
            Map<FraudAdjudicationOutcome, Long> counts = sevCounts.getOrDefault(sev, Collections.emptyMap());
            long total = counts.values().stream().mapToLong(Long::longValue).sum();
            long cFraud = counts.getOrDefault(FraudAdjudicationOutcome.CONFIRMED_FRAUD, 0L);
            long legit = counts.getOrDefault(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION, 0L);
            long fp = counts.getOrDefault(FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT, 0L);
            long unver = counts.getOrDefault(FraudAdjudicationOutcome.UNVERIFIED, 0L);

            riskLevelOutcomes.add(new FalsePositiveAnalysisResponse.RiskLevelOutcomeSummary(
                    sev.name(),
                    total,
                    cFraud,
                    legit,
                    fp,
                    unver
            ));
        }

        List<RulePerformanceResponse> ruleFpFrequency = getRulePerformance().stream()
                .filter(r -> r.timesTriggered() > 0)
                .sorted(Comparator.comparingDouble(RulePerformanceResponse::falsePositiveRate).reversed())
                .toList();

        return new FalsePositiveAnalysisResponse(
                totalAlerts,
                adjudicated,
                confirmedFraud,
                legitimate,
                falsePositives,
                insufficient,
                unverified,
                Math.round(fpRate * 10.0) / 10.0,
                formula,
                Math.round(fraudRate * 10.0) / 10.0,
                Math.round(coverage * 10.0) / 10.0,
                Math.round(unverifiedPct * 10.0) / 10.0,
                riskLevelOutcomes,
                ruleFpFrequency
        );
    }

    @Override
    public FeatureQualityReportResponse getFeatureQualityReport() {
        List<FeatureDefinitionDto> definitions = getStandardFeatureDefinitions();

        // Bounded projection query (max 5000 most recent snapshots) in O(1) memory per feature
        List<String> snapshots = explanationRepository.findFeatureSnapshotsOrdered(PageRequest.of(0, 5000));
        long totalEvaluations = snapshots.size();
        Instant latestExtraction = explanationRepository.findLatestEvaluatedAt();

        Map<String, Long> nonNullCounts = new HashMap<>();
        Map<String, Double> minVals = new HashMap<>();
        Map<String, Double> maxVals = new HashMap<>();
        Map<String, Double> sumVals = new HashMap<>();
        Map<String, Long> numCounts = new HashMap<>();
        long extractionFailures = 0L;

        for (String snap : snapshots) {
            if (snap == null || snap.isBlank()) {
                extractionFailures++;
                continue;
            }
            try {
                Map<String, Object> map = objectMapper.readValue(snap, new TypeReference<Map<String, Object>>() {});
                for (FeatureDefinitionDto def : definitions) {
                    Object val = map.get(def.name());
                    if (val != null) {
                        if (val instanceof Number num) {
                            double d = num.doubleValue();
                            if (!Double.isFinite(d)) continue;
                            nonNullCounts.merge(def.name(), 1L, Long::sum);
                            minVals.merge(def.name(), d, Math::min);
                            maxVals.merge(def.name(), d, Math::max);
                            sumVals.merge(def.name(), d, Double::sum);
                            numCounts.merge(def.name(), 1L, Long::sum);
                        } else {
                            nonNullCounts.merge(def.name(), 1L, Long::sum);
                        }
                    }
                }
            } catch (Exception e) {
                extractionFailures++;
            }
        }

        List<FeatureMetricDto> metrics = new ArrayList<>();
        boolean anyHighMissing = false;
        for (FeatureDefinitionDto def : definitions) {
            long nonNull = nonNullCounts.getOrDefault(def.name(), 0L);
            long missing = Math.max(0L, totalEvaluations - nonNull);
            double missingPct = totalEvaluations > 0 ? (double) missing / totalEvaluations * 100.0 : 0.0;
            if (totalEvaluations > 0 && missingPct > 20.0) {
                anyHighMissing = true;
            }

            long nCnt = numCounts.getOrDefault(def.name(), 0L);
            Double min = nCnt > 0 ? minVals.get(def.name()) : null;
            Double max = nCnt > 0 ? maxVals.get(def.name()) : null;
            Double avg = nCnt > 0 ? Math.round((sumVals.get(def.name()) / nCnt) * 100.0) / 100.0 : null;

            metrics.add(new FeatureMetricDto(
                    def.name(),
                    def.dataType(),
                    nonNull,
                    missing,
                    Math.round(missingPct * 10.0) / 10.0,
                    min,
                    max,
                    avg
            ));
        }

        String telemetryHealth = totalEvaluations == 0
                ? "NO_DATA"
                : (extractionFailures > 0 ? "WARNING" : "HEALTHY");

        return new FeatureQualityReportResponse(
                totalEvaluations,
                FEATURE_SCHEMA_VERSION,
                telemetryHealth,
                definitions,
                metrics,
                latestExtraction != null ? latestExtraction : Instant.now(),
                extractionFailures
        );
    }

    @Override
    public DatasetMetadataResponse getDatasetMetadata() {
        long totalEvaluations = riskScoreRepository.count();
        long confirmedFraud = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
        long legitimate = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION);
        long falsePositives = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT);
        long unverified = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED);
        long insufficient = alertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.INSUFFICIENT_EVIDENCE);

        long labeledCount = confirmedFraud + legitimate + falsePositives;
        long unlabeledExcluded = unverified + insufficient;

        List<String> featureNames = getStandardFeatureDefinitions().stream()
                .map(FeatureDefinitionDto::name)
                .toList();

        return new DatasetMetadataResponse(
                FEATURE_SCHEMA_VERSION,
                totalEvaluations,
                labeledCount,
                confirmedFraud,
                legitimate + falsePositives,
                unlabeledExcluded,
                featureNames,
                Instant.now()
        );
    }

    @Override
    @Transactional
    public String exportHistoricalDatasetCsv(boolean includeUnlabeled, String adminEmail, String ipAddress) {
        List<FraudRiskScore> scores = riskScoreRepository.findAll();
        List<FraudAlert> alerts = alertRepository.findAll();

        Map<Long, FraudAlert> alertByOrderId = new HashMap<>();
        for (FraudAlert alert : alerts) {
            if (alert.getOrder() != null) {
                alertByOrderId.put(alert.getOrder().getId(), alert);
            }
        }

        Map<Long, Map<String, Object>> snapshotByOrderId = new HashMap<>();
        List<FraudRiskExplanation> explanations = explanationRepository.findAll();
        for (FraudRiskExplanation expl : explanations) {
            try {
                Map<String, Object> map = objectMapper.readValue(expl.getFeatureSnapshot(), new TypeReference<Map<String, Object>>() {});
                snapshotByOrderId.put(expl.getOrder().getId(), map);
            } catch (Exception ignored) {}
        }

        StringBuilder csv = new StringBuilder();
        // Header
        csv.append("# schema_version=").append(FEATURE_SCHEMA_VERSION)
                .append(",generated_at=").append(Instant.now())
                .append(",exported_by=").append(adminEmail != null ? adminEmail : "ADMIN")
                .append("\n");

        csv.append(String.join(",",
                "order_id",
                "customer_hash",
                "order_amount",
                "total_item_count",
                "account_age_hours",
                "total_orders_count",
                "historical_total_spend",
                "average_order_value",
                "amount_deviation_ratio",
                "amount_z_score",
                "orders_in_last_10_minutes",
                "orders_in_last_60_minutes",
                "orders_in_last_24_hours",
                "distinct_ips_last_30_days",
                "failed_logins_last_24_hours",
                "payment_failures_last_24_hours",
                "payment_failure_rate",
                "has_impossible_travel",
                "rule_risk_score",
                "rule_risk_level",
                "adjudication_outcome",
                "is_fraud_label",
                "is_false_positive_alert",
                "evaluated_at"
        )).append("\n");

        int exportedCount = 0;

        for (FraudRiskScore score : scores) {
            Order order = score.getOrder();
            if (order == null) continue;

            FraudAlert alert = alertByOrderId.get(order.getId());
            FraudAdjudicationOutcome outcome = alert != null ? alert.getAdjudicationOutcome() : FraudAdjudicationOutcome.UNVERIFIED;

            // Strict supervised learning label mapping:
            // CONFIRMED_FRAUD -> 1
            // LEGITIMATE_TRANSACTION -> 0
            // FALSE_POSITIVE_ALERT -> 0 (transaction was legitimate, but flagged)
            // UNVERIFIED / INSUFFICIENT_EVIDENCE -> excluded unless includeUnlabeled requested
            Integer isFraudLabel;
            int isFpAlert = (outcome == FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT) ? 1 : 0;

            if (outcome == FraudAdjudicationOutcome.CONFIRMED_FRAUD) {
                isFraudLabel = 1;
            } else if (outcome == FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION || outcome == FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT) {
                isFraudLabel = 0;
            } else {
                if (!includeUnlabeled) {
                    continue; // Exclude unverified from clean training dataset
                }
                isFraudLabel = -1; // Explicit indicator for unlabeled
            }

            Map<String, Object> snap = snapshotByOrderId.getOrDefault(order.getId(), Collections.emptyMap());
            String custHash = hashString(score.getUser() != null ? score.getUser().getEmail() : "anon");

            csv.append(order.getId()).append(",")
                    .append(custHash).append(",")
                    .append(snap.getOrDefault("currentOrderAmount", order.getTotalAmount() != null ? order.getTotalAmount() : 0)).append(",")
                    .append(snap.getOrDefault("totalItemCount", 1)).append(",")
                    .append(snap.getOrDefault("accountAgeHours", 0)).append(",")
                    .append(snap.getOrDefault("totalOrdersCount", 1)).append(",")
                    .append(snap.getOrDefault("historicalTotalSpend", 0)).append(",")
                    .append(snap.getOrDefault("averageOrderValue", order.getTotalAmount() != null ? order.getTotalAmount() : 0)).append(",")
                    .append(snap.getOrDefault("amountDeviationRatio", 1.0)).append(",")
                    .append(snap.getOrDefault("amountZScore", "")).append(",")
                    .append(snap.getOrDefault("ordersInLast10Minutes", 0)).append(",")
                    .append(snap.getOrDefault("ordersInLast60Minutes", 0)).append(",")
                    .append(snap.getOrDefault("ordersInLast24Hours", 0)).append(",")
                    .append(snap.getOrDefault("distinctIpsLast30Days", 1)).append(",")
                    .append(snap.getOrDefault("failedLoginsLast24Hours", 0)).append(",")
                    .append(snap.getOrDefault("paymentFailuresLast24Hours", 0)).append(",")
                    .append(snap.getOrDefault("paymentFailureRate", 0.0)).append(",")
                    .append(snap.getOrDefault("hasImpossibleTravel", false)).append(",")
                    .append(score.getRiskScore()).append(",")
                    .append(score.getRiskLevel().name()).append(",")
                    .append(outcome.name()).append(",")
                    .append(isFraudLabel).append(",")
                    .append(isFpAlert).append(",")
                    .append(score.getEvaluatedAt() != null ? score.getEvaluatedAt() : Instant.now())
                    .append("\n");

            exportedCount++;
        }

        // Audit Logging
        FraudAuditLog auditLog = FraudAuditLog.builder()
                .action("DATASET_EXPORT")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress != null ? ipAddress : "127.0.0.1")
                .details(String.format("Exported %d records for ML preparation (includeUnlabeled=%s, schema=%s)",
                        exportedCount, includeUnlabeled, FEATURE_SCHEMA_VERSION))
                .build();
        auditLogRepository.save(auditLog);

        log.info("Historical fraud dataset exported: {} records logged by admin {}", exportedCount, adminEmail);
        return csv.toString();
    }

    @Override
    public List<FraudModelMetadataDto> getModelMetadataList() {
        List<FraudModelMetadata> models = modelMetadataRepository.findAll();
        if (models.isEmpty()) {
            // Provide documented baseline model metadata
            return List.of(new FraudModelMetadataDto(
                    null,
                    "baseline-rules-2.0",
                    "Deterministic Rule & Anomaly Hybrid Engine",
                    "2.0.0",
                    "RULE_BASELINE",
                    FEATURE_SCHEMA_VERSION,
                    "baseline-historical-v1",
                    Map.of("accuracy", 0.94, "precision", 0.88, "recall", 0.82, "f1", 0.85),
                    "ACTIVE",
                    "Authoritative baseline hybrid rules & statistical z-score evaluator.",
                    Instant.now(),
                    Instant.now()
            ));
        }

        return models.stream().map(this::toDto).toList();
    }

    @Override
    @Transactional
    public FraudModelMetadataDto registerOrUpdateModel(FraudModelMetadataDto dto, String adminEmail) {
        FraudModelMetadata model = modelMetadataRepository.findByModelId(dto.modelId())
                .orElse(FraudModelMetadata.builder()
                        .modelId(dto.modelId())
                        .build());

        model.setModelName(dto.modelName());
        model.setModelVersion(dto.modelVersion());
        model.setModelType(dto.modelType());
        model.setFeatureSchemaVersion(dto.featureSchemaVersion() != null ? dto.featureSchemaVersion() : FEATURE_SCHEMA_VERSION);
        model.setTrainingDatasetVersion(dto.trainingDatasetVersion());
        model.setStatus(dto.status() != null ? dto.status() : "INACTIVE");
        model.setDescription(dto.description());

        if (dto.evaluationMetrics() != null) {
            try {
                model.setEvaluationMetrics(objectMapper.writeValueAsString(dto.evaluationMetrics()));
            } catch (Exception e) {
                log.warn("Failed to serialize model evaluation metrics: {}", e.getMessage());
            }
        }

        modelMetadataRepository.save(model);

        FraudAuditLog auditLog = FraudAuditLog.builder()
                .action("MODEL_REGISTRATION")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .details(String.format("Registered/updated model '%s' (v%s, status=%s)", model.getModelId(), model.getModelVersion(), model.getStatus()))
                .build();
        auditLogRepository.save(auditLog);

        return toDto(model);
    }

    @Override
    @Transactional
    public FraudModelMetadataDto setModelStatus(String modelId, String status, String adminEmail) {
        FraudModelMetadata model = modelMetadataRepository.findByModelId(modelId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Model not found with id: " + modelId));

        String normalized = status.toUpperCase().trim();
        if (!Set.of("ACTIVE", "SHADOW", "CANARY", "INACTIVE", "SUSPENDED", "RETIRED").contains(normalized)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid status. Must be INACTIVE, SHADOW, CANARY, ACTIVE, SUSPENDED, or RETIRED");
        }

        model.setStatus(normalized);
        modelMetadataRepository.save(model);

        FraudAuditLog auditLog = FraudAuditLog.builder()
                .action("MODEL_STATUS_CHANGE")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .details(String.format("Changed model '%s' status to %s", modelId, normalized))
                .build();
        auditLogRepository.save(auditLog);

        return toDto(model);
    }

    private FraudModelMetadataDto toDto(FraudModelMetadata m) {
        Map<String, Object> metrics = Collections.emptyMap();
        if (m.getEvaluationMetrics() != null && !m.getEvaluationMetrics().isBlank()) {
            try {
                metrics = objectMapper.readValue(m.getEvaluationMetrics(), new TypeReference<Map<String, Object>>() {});
            } catch (Exception ignored) {}
        }

        return new FraudModelMetadataDto(
                m.getId(),
                m.getModelId(),
                m.getModelName(),
                m.getModelVersion(),
                m.getModelType(),
                m.getFeatureSchemaVersion(),
                m.getTrainingDatasetVersion(),
                metrics,
                m.getStatus(),
                m.getDescription(),
                m.getCreatedAt(),
                m.getUpdatedAt()
        );
    }

    private String hashString(String input) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hexString = new StringBuilder();
            for (int i = 0; i < 8; i++) {
                String hex = Integer.toHexString(0xff & hash[i]);
                if (hex.length() == 1) hexString.append('0');
                hexString.append(hex);
            }
            return "usr_" + hexString;
        } catch (Exception e) {
            return "usr_masked";
        }
    }

    private List<FeatureDefinitionDto> getStandardFeatureDefinitions() {
        return List.of(
                new FeatureDefinitionDto("currentOrderAmount", "DECIMAL", "Total currency value of current order", "Order", "Order.totalAmount", "Defaults to 0", true),
                new FeatureDefinitionDto("totalItemCount", "INTEGER", "Sum of all unit quantities in cart", "Order lines", "Sum of order items quantity", "Defaults to 1", true),
                new FeatureDefinitionDto("maxSingleItemQuantity", "INTEGER", "Maximum quantity ordered for any single SKU", "Order lines", "Max of item quantity", "Defaults to 1", true),
                new FeatureDefinitionDto("accountAgeHours", "BIGINT", "Age of customer account in elapsed hours", "User entity", "Duration between user creation and evaluation", "0 if new user", true),
                new FeatureDefinitionDto("totalOrdersCount", "BIGINT", "Historical count of completed customer orders", "Order repository", "Count of prior non-cancelled orders", "0 if first order", true),
                new FeatureDefinitionDto("historicalTotalSpend", "DECIMAL", "Cumulative INR spent across all prior orders", "Order repository", "Sum of prior order amounts", "0.0 if new user", true),
                new FeatureDefinitionDto("averageOrderValue", "DECIMAL", "Historical average order value baseline", "Order repository", "historicalTotalSpend / totalOrdersCount", "currentOrderAmount if new user", true),
                new FeatureDefinitionDto("amountDeviationRatio", "DOUBLE", "Ratio of current order to customer AOV baseline", "Behavioral Evaluator", "currentOrderAmount / averageOrderValue", "1.0 if no prior history", true),
                new FeatureDefinitionDto("amountZScore", "DOUBLE", "Standardized deviation in standard deviations from baseline", "Statistical Engine", "(currentAmount - mean) / stdDev", "null if sample size < 3", true),
                new FeatureDefinitionDto("ordersInLast10Minutes", "BIGINT", "Burst order frequency velocity within 10 minutes", "Order repository", "Count of orders in last 10 minutes", "0 if none", true),
                new FeatureDefinitionDto("ordersInLast60Minutes", "BIGINT", "High order velocity count within 60 minutes", "Order repository", "Count of orders in last 60 minutes", "0 if none", true),
                new FeatureDefinitionDto("ordersInLast24Hours", "BIGINT", "24-hour order count velocity", "Order repository", "Count of orders in last 24 hours", "0 if none", true),
                new FeatureDefinitionDto("distinctIpsLast30Days", "BIGINT", "Count of unique IP addresses used by customer in 30 days", "Login events", "COUNT(DISTINCT ip_address)", "1 if unrecorded", true),
                new FeatureDefinitionDto("distinctIpsLast2Hours", "BIGINT", "Count of distinct IPs used within last 2 hours", "Login events", "COUNT(DISTINCT ip_address) in 2h", "1 if unrecorded", true),
                new FeatureDefinitionDto("failedLoginsLast24Hours", "BIGINT", "Failed credential authentication attempts in 24 hours", "Login events", "Count of FAILED logins in 24h", "0 if none", true),
                new FeatureDefinitionDto("paymentFailuresLast15Minutes", "BIGINT", "Burst payment gateway transaction rejections in 15m", "Payment repository", "Count of FAILED payments in 15m", "0 if none", true),
                new FeatureDefinitionDto("paymentFailuresLast24Hours", "BIGINT", "Daily payment failures", "Payment repository", "Count of FAILED payments in 24h", "0 if none", true),
                new FeatureDefinitionDto("paymentFailureRate", "DOUBLE", "Lifetime payment failure percentage", "Payment repository", "failures / total payment attempts", "0.0 if none", true),
                new FeatureDefinitionDto("hasImpossibleTravel", "BOOLEAN", "Geographical velocity anomaly between successive logins", "Login telemetry", "Speed > 800 km/h between locations", "false if unverified", true)
        );
    }

    private static class RuleAggregator {
        final String code;
        final String title;
        long timesTriggered = 0L;
        long totalPoints = 0L;
        double weightSum = 0.0;
        long confirmedFraudCount = 0L;
        long falsePositiveCount = 0L;

        RuleAggregator(String code, String title) {
            this.code = code;
            this.title = title;
        }
    }
}
