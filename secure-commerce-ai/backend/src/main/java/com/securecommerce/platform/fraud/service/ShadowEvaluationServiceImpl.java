package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.config.FraudMlInferenceProperties;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.MlInferenceResponse;
import com.securecommerce.platform.fraud.dto.ModelPredictionResult;
import com.securecommerce.platform.fraud.dto.ShadowComparisonDto;
import com.securecommerce.platform.fraud.dto.ShadowMetricsResponse;
import com.securecommerce.platform.fraud.entity.FraudShadowEvaluation;
import com.securecommerce.platform.fraud.entity.RiskLevel;
import com.securecommerce.platform.fraud.entity.ShadowEvaluationStatus;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import com.securecommerce.platform.fraud.repository.FraudShadowEvaluationRepository;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.repository.OrderRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
public class ShadowEvaluationServiceImpl implements ShadowEvaluationService {

    private static final int RULE_HIGH_RISK_THRESHOLD = 50;
    private static final double NEAR_THRESHOLD_BAND = 0.05;

    private final FraudModelScoringService modelScoringService;
    private final FraudShadowEvaluationRepository shadowEvaluationRepository;
    private final FraudMlInferenceClient mlInferenceClient;
    private final FraudMlInferenceProperties inferenceProperties;
    private final OrderRepository orderRepository;
    private final FraudRiskScoreRepository riskScoreRepository;
    private final ShadowMlMetricsTracker metricsTracker;

    @Autowired
    public ShadowEvaluationServiceImpl(
            FraudModelScoringService modelScoringService,
            FraudShadowEvaluationRepository shadowEvaluationRepository,
            FraudMlInferenceClient mlInferenceClient,
            FraudMlInferenceProperties inferenceProperties,
            OrderRepository orderRepository,
            FraudRiskScoreRepository riskScoreRepository,
            ShadowMlMetricsTracker metricsTracker
    ) {
        this.modelScoringService = modelScoringService;
        this.shadowEvaluationRepository = shadowEvaluationRepository;
        this.mlInferenceClient = mlInferenceClient;
        this.inferenceProperties = inferenceProperties;
        this.orderRepository = orderRepository;
        this.riskScoreRepository = riskScoreRepository;
        this.metricsTracker = metricsTracker;
    }

    // Convenience constructor for unit tests
    public ShadowEvaluationServiceImpl(
            FraudModelScoringService modelScoringService,
            FraudShadowEvaluationRepository shadowEvaluationRepository
    ) {
        this(
                modelScoringService,
                shadowEvaluationRepository,
                null,
                new FraudMlInferenceProperties(),
                null,
                null,
                new ShadowMlMetricsTracker()
        );
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void evaluateShadow(Order order, int ruleRiskScore, RiskLevel ruleRiskLevel, FraudFeatures features) {
        if (!modelScoringService.isEnabled()) {
            return; // Safe passive no-op: local scoring service disabled
        }

        try {
            long startTime = System.currentTimeMillis();
            ModelPredictionResult pred = modelScoringService.predictRisk(features, order);
            long elapsed = System.currentTimeMillis() - startTime;

            if (pred != null && pred.predictedScore() != null) {
                int modelScore = pred.predictedScore();
                int disagreement = Math.abs(ruleRiskScore - modelScore);

                FraudShadowEvaluation shadow = FraudShadowEvaluation.builder()
                        .order(order)
                        .ruleRiskScore(ruleRiskScore)
                        .ruleRiskLevel(ruleRiskLevel)
                        .modelId(pred.modelId() != null ? pred.modelId() : modelScoringService.getActiveModelId())
                        .modelVersion(pred.modelVersion() != null ? pred.modelVersion() : modelScoringService.getActiveModelVersion())
                        .modelScore(modelScore)
                        .modelConfidence(pred.confidence())
                        .scoreDisagreement(disagreement)
                        .inferenceTimeMs(elapsed)
                        .evaluationStatus(ShadowEvaluationStatus.COMPLETED)
                        .build();

                shadowEvaluationRepository.save(shadow);
                log.info("Recorded shadow evaluation for order #{}: ruleScore={}, modelScore={}, disagreement={}",
                        order.getId(), ruleRiskScore, modelScore, disagreement);
            }
        } catch (Exception e) {
            log.warn("Shadow evaluation failed silently for order {}: {}", order.getId(), e.getMessage());
        }
    }

    @Override
    public void executeAsyncShadowEvaluation(
            Long orderId,
            int ruleRiskScore,
            RiskLevel ruleRiskLevel,
            FraudFeatures features
    ) {
        if (orderId == null || mlInferenceClient == null || inferenceProperties == null) {
            return;
        }
        if (!inferenceProperties.isShadowEnabled() || !inferenceProperties.isEnabled()) {
            return;
        }
        if (orderRepository == null || riskScoreRepository == null) {
            return;
        }

        // Verify order and committed rule evaluation exist
        Order order = orderRepository.findById(orderId).orElse(null);
        if (order == null) {
            log.debug("Skipping shadow ML evaluation: order #{} not found.", orderId);
            return;
        }
        if (riskScoreRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(orderId).isEmpty()) {
            log.debug("Skipping shadow ML evaluation: rule evaluation not yet committed for order #{}.", orderId);
            return;
        }

        // Idempotency check before calling Python service
        if (shadowEvaluationRepository.existsByOrderIdAndEvaluationStatus(orderId, ShadowEvaluationStatus.COMPLETED)) {
            log.debug("Skipping duplicate shadow ML evaluation for already completed order #{}.", orderId);
            return;
        }

        metricsTracker.recordRequest();
        // Perform HTTP inference OUTSIDE any database transaction
        MlInferenceResponse response = mlInferenceClient.predict(features, order.getOrderReference());
        recordShadowPrediction(order, ruleRiskScore, ruleRiskLevel, response);
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordShadowPrediction(Order order, int ruleRiskScore, RiskLevel ruleRiskLevel, MlInferenceResponse response) {
        if (order == null || response == null) {
            return;
        }

        String statusStr = response.status() != null ? response.status().toUpperCase(Locale.ROOT) : "INVALID_RESPONSE";
        RiskLevel effectiveRuleLevel = ruleRiskLevel != null ? ruleRiskLevel : RiskLevel.LOW;
        long latencyMs = response.latencyMs() != null ? Math.round(response.latencyMs()) : 0L;

        try {
            if ("DISABLED".equals(statusStr)) {
                metricsTracker.recordFailure();
                saveOperationalShadowRecord(order, ruleRiskScore, effectiveRuleLevel,
                        "NONE", "0.0.0", response.featureSchemaVersion(),
                        ShadowEvaluationStatus.SKIPPED_DISABLED, "DISABLED",
                        "ML model is disabled on inference service", latencyMs);
                return;
            }

            if ("SCHEMA_MISMATCH".equals(statusStr)) {
                metricsTracker.recordSchemaMismatch();
                saveOperationalShadowRecord(order, ruleRiskScore, effectiveRuleLevel,
                        "NONE", "0.0.0", response.featureSchemaVersion(),
                        ShadowEvaluationStatus.FAILED_SCHEMA_MISMATCH, "UNAVAILABLE",
                        "Feature schema version mismatch", latencyMs);
                return;
            }

            if ("UNAVAILABLE".equals(statusStr) || "CIRCUIT_OPEN".equals(statusStr) || statusStr.startsWith("HTTP_5")) {
                if ("UNAVAILABLE".equals(statusStr)) {
                    metricsTracker.recordTimeout();
                } else {
                    metricsTracker.recordFailure();
                }
                saveOperationalShadowRecord(order, ruleRiskScore, effectiveRuleLevel,
                        "NONE", "0.0.0", response.featureSchemaVersion(),
                        ShadowEvaluationStatus.SKIPPED_MODEL_UNAVAILABLE, "UNAVAILABLE",
                        "Inference service unavailable (" + statusStr + ")", latencyMs);
                return;
            }

            if (!response.isSuccess()) {
                metricsTracker.recordInvalidResponse();
                saveOperationalShadowRecord(order, ruleRiskScore, effectiveRuleLevel,
                        "NONE", "0.0.0", response.featureSchemaVersion(),
                        ShadowEvaluationStatus.FAILED, "UNAVAILABLE",
                        "Invalid or rejected inference response (" + statusStr + ")", latencyMs);
                return;
            }

            // Validate probability & threshold bounds
            double prob = response.fraudProbability();
            Double thr = response.threshold();
            if (!Double.isFinite(prob) || prob < 0.0 || prob > 1.0
                    || thr == null || !Double.isFinite(thr) || thr <= 0.0 || thr >= 1.0
                    || response.modelVersion() == null || response.modelVersion().isBlank()) {
                metricsTracker.recordInvalidResponse();
                saveOperationalShadowRecord(order, ruleRiskScore, effectiveRuleLevel,
                        "NONE", "0.0.0", response.featureSchemaVersion(),
                        ShadowEvaluationStatus.FAILED, "UNAVAILABLE",
                        "Invalid probability, threshold, or model version", latencyMs);
                return;
            }

            String modelId = response.modelName() != null ? response.modelName() : "ml-model";
            String modelVersion = response.modelVersion();

            // Idempotency guard for specific order + model + version
            if (shadowEvaluationRepository.existsByOrderIdAndModelIdAndModelVersionAndEvaluationStatus(
                    order.getId(), modelId, modelVersion, ShadowEvaluationStatus.COMPLETED)) {
                log.debug("Shadow evaluation already recorded for order #{}, model={}@{}", order.getId(), modelId, modelVersion);
                return;
            }

            int modelScore = (int) Math.round(prob * 100.0);
            int scoreDisagreement = Math.abs(ruleRiskScore - modelScore);

            boolean ruleHigh = ruleRiskScore >= RULE_HIGH_RISK_THRESHOLD;
            boolean mlHigh = "HIGHER_RISK".equalsIgnoreCase(response.prediction()) || prob >= thr;
            boolean agreement = (ruleHigh == mlHigh);
            String disagreementType = classifyDisagreement(ruleHigh, mlHigh, prob, thr);

            FraudShadowEvaluation shadow = FraudShadowEvaluation.builder()
                    .order(order)
                    .ruleRiskScore(ruleRiskScore)
                    .ruleRiskLevel(effectiveRuleLevel)
                    .modelId(modelId)
                    .modelVersion(modelVersion)
                    .modelScore(modelScore)
                    .modelConfidence(prob)
                    .mlProbability(prob)
                    .mlThreshold(thr)
                    .mlPrediction(mlHigh ? "HIGHER_RISK" : "LOWER_RISK")
                    .featureSchemaVersion(response.featureSchemaVersion())
                    .agreement(agreement)
                    .disagreementType(disagreementType)
                    .evaluationStatus(ShadowEvaluationStatus.COMPLETED)
                    .scoreDisagreement(scoreDisagreement)
                    .inferenceTimeMs(latencyMs)
                    .build();

            shadowEvaluationRepository.save(shadow);
            metricsTracker.recordSuccess();
            log.info("Recorded shadow ML evaluation for order #{}: ruleScore={}, mlProb={}, mlPred={}, agreement={}, latencyMs={}",
                    order.getId(), ruleRiskScore, prob, shadow.getMlPrediction(), agreement, latencyMs);
        } catch (DataIntegrityViolationException dive) {
            log.debug("Concurrent duplicate shadow evaluation prevented for order #{}: {}", order.getId(), dive.getMessage());
        } catch (Exception e) {
            metricsTracker.recordShadowRecordFailure();
            log.warn("Shadow prediction logging failed silently for order {}: {}", order.getId(), e.getMessage());
        }
    }

    private void saveOperationalShadowRecord(
            Order order,
            int ruleRiskScore,
            RiskLevel ruleRiskLevel,
            String modelId,
            String modelVersion,
            String schemaVersion,
            ShadowEvaluationStatus status,
            String mlPrediction,
            String failureReason,
            long latencyMs
    ) {
        // Avoid unbounded duplicate operational failure rows for the same order & status
        if (shadowEvaluationRepository.existsByOrderIdAndEvaluationStatus(order.getId(), status)) {
            return;
        }
        FraudShadowEvaluation shadow = FraudShadowEvaluation.builder()
                .order(order)
                .ruleRiskScore(ruleRiskScore)
                .ruleRiskLevel(ruleRiskLevel)
                .modelId(modelId)
                .modelVersion(modelVersion)
                .modelScore(0)
                .modelConfidence(null)
                .mlProbability(null)
                .mlThreshold(null)
                .mlPrediction(mlPrediction)
                .featureSchemaVersion(schemaVersion)
                .agreement(null)
                .disagreementType("UNAVAILABLE")
                .evaluationStatus(status)
                .failureReason(failureReason != null && failureReason.length() > 250
                        ? failureReason.substring(0, 250) : failureReason)
                .scoreDisagreement(0)
                .inferenceTimeMs(latencyMs)
                .build();
        shadowEvaluationRepository.save(shadow);
    }

    private static String classifyDisagreement(boolean ruleHigh, boolean mlHigh, double prob, double thr) {
        if (ruleHigh && !mlHigh) {
            return "RULE_HIGH_ML_LOW";
        }
        if (!ruleHigh && mlHigh) {
            return "RULE_LOW_ML_HIGH";
        }
        if (Math.abs(prob - thr) <= NEAR_THRESHOLD_BAND) {
            return "NEAR_THRESHOLD";
        }
        return ruleHigh ? "AGREE_HIGH" : "AGREE_LOW";
    }

    @Override
    @Transactional(readOnly = true)
    public ShadowMetricsResponse getShadowMetrics() {
        boolean shadowEnabled = inferenceProperties != null && inferenceProperties.isShadowEnabled();
        boolean clientEnabled = inferenceProperties != null && inferenceProperties.isEnabled();
        boolean legacyEnabled = modelScoringService.isEnabled();

        String activeModelId = modelScoringService.getActiveModelId();
        String activeModelVersion = modelScoringService.getActiveModelVersion();
        String status = (shadowEnabled && clientEnabled) ? "SHADOW_ACTIVE" : modelScoringService.getStatus();

        long total = shadowEvaluationRepository.count();
        long completed = shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.COMPLETED);
        long failed = shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.FAILED)
                + shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.FAILED_SCHEMA_MISMATCH);
        long unavailable = shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.SKIPPED_MODEL_UNAVAILABLE)
                + shadowEvaluationRepository.countByEvaluationStatus(ShadowEvaluationStatus.SKIPPED_DISABLED);

        long agreedCount = shadowEvaluationRepository.countByEvaluationStatusAndAgreement(ShadowEvaluationStatus.COMPLETED, true);
        long disagreedCount = shadowEvaluationRepository.countByEvaluationStatusAndAgreement(ShadowEvaluationStatus.COMPLETED, false);
        long comparable = agreedCount + disagreedCount;

        double agreementRate = comparable > 0 ? Math.round((double) agreedCount / comparable * 1000.0) / 10.0 : 0.0;
        double disagreementRate = comparable > 0 ? Math.round((double) disagreedCount / comparable * 1000.0) / 10.0 : 0.0;

        long ruleHighMlLow = shadowEvaluationRepository.countByEvaluationStatusAndDisagreementType(
                ShadowEvaluationStatus.COMPLETED, "RULE_HIGH_ML_LOW");
        long ruleLowMlHigh = shadowEvaluationRepository.countByEvaluationStatusAndDisagreementType(
                ShadowEvaluationStatus.COMPLETED, "RULE_LOW_ML_HIGH");

        Double avgDisagreement = shadowEvaluationRepository.getAverageScoreDisagreement();
        Double avgInferenceTime = shadowEvaluationRepository.getAverageInferenceTimeMs();
        long within10 = shadowEvaluationRepository.countByScoreDisagreementLessThanEqual(10);
        double within10Rate = completed > 0 ? Math.round((double) within10 / completed * 1000.0) / 10.0 : 0.0;

        List<FraudShadowEvaluation> allRows = shadowEvaluationRepository.findAll();
        Map<String, Long> modelVersionDist = new LinkedHashMap<>();
        Map<String, Long> mlClassDist = new LinkedHashMap<>();
        List<Long> latencies = new ArrayList<>();

        for (FraudShadowEvaluation row : allRows) {
            if (row.getModelVersion() != null) {
                modelVersionDist.merge(row.getModelVersion(), 1L, Long::sum);
            }
            if (row.getMlPrediction() != null) {
                mlClassDist.merge(row.getMlPrediction(), 1L, Long::sum);
            }
            if (row.getEvaluationStatus() == ShadowEvaluationStatus.COMPLETED) {
                latencies.add(row.getInferenceTimeMs());
            }
        }

        double p95Latency = 0.0;
        if (!latencies.isEmpty()) {
            Collections.sort(latencies);
            int idx = Math.min(latencies.size() - 1, (int) Math.ceil(0.95 * latencies.size()) - 1);
            p95Latency = latencies.get(Math.max(0, idx));
        }

        List<ShadowComparisonDto> comparisons = shadowEvaluationRepository.findTop20ByOrderByEvaluatedAtDesc().stream()
                .map(this::toComparisonDto)
                .toList();

        return new ShadowMetricsResponse(
                legacyEnabled || (shadowEnabled && clientEnabled),
                shadowEnabled,
                clientEnabled,
                activeModelId,
                activeModelVersion,
                status,
                total,
                completed,
                failed,
                unavailable,
                agreementRate,
                disagreementRate,
                ruleHighMlLow,
                ruleLowMlHigh,
                avgDisagreement != null ? Math.round(avgDisagreement * 100.0) / 100.0 : 0.0,
                within10,
                within10Rate,
                avgInferenceTime != null ? Math.round(avgInferenceTime * 100.0) / 100.0 : 0.0,
                p95Latency,
                modelVersionDist,
                mlClassDist,
                metricsTracker != null ? metricsTracker.snapshot() : Collections.emptyMap(),
                comparisons
        );
    }

    @Override
    @Transactional(readOnly = true)
    public Page<ShadowComparisonDto> getShadowEvaluations(
            Instant startDate,
            Instant endDate,
            String modelVersion,
            Boolean agreement,
            String mlPrediction,
            RiskLevel ruleRiskLevel,
            Pageable pageable
    ) {
        Specification<FraudShadowEvaluation> spec = (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("evaluatedAt"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("evaluatedAt"), endDate));
            }
            if (modelVersion != null && !modelVersion.isBlank()) {
                predicates.add(cb.equal(root.get("modelVersion"), modelVersion.trim()));
            }
            if (agreement != null) {
                predicates.add(cb.equal(root.get("agreement"), agreement));
            }
            if (mlPrediction != null && !mlPrediction.isBlank()) {
                predicates.add(cb.equal(root.get("mlPrediction"), mlPrediction.trim().toUpperCase(Locale.ROOT)));
            }
            if (ruleRiskLevel != null) {
                predicates.add(cb.equal(root.get("ruleRiskLevel"), ruleRiskLevel));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        };

        return shadowEvaluationRepository.findAll(spec, pageable).map(this::toComparisonDto);
    }

    private ShadowComparisonDto toComparisonDto(FraudShadowEvaluation s) {
        return new ShadowComparisonDto(
                s.getOrder() != null ? s.getOrder().getId() : null,
                s.getOrder() != null ? s.getOrder().getOrderReference() : null,
                s.getRuleRiskScore(),
                s.getRuleRiskLevel() != null ? s.getRuleRiskLevel().name() : "LOW",
                s.getModelId(),
                s.getModelVersion(),
                s.getModelScore(),
                s.getModelConfidence(),
                s.getMlProbability(),
                s.getMlThreshold(),
                s.getMlPrediction(),
                s.getFeatureSchemaVersion(),
                s.getAgreement(),
                s.getDisagreementType(),
                s.getEvaluationStatus() != null ? s.getEvaluationStatus().name() : "COMPLETED",
                s.getFailureReason(),
                s.getScoreDisagreement(),
                s.getInferenceTimeMs(),
                s.getEvaluatedAt()
        );
    }
}
