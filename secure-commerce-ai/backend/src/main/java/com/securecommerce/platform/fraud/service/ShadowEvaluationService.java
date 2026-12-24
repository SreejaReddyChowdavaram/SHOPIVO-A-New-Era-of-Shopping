package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.MlInferenceResponse;
import com.securecommerce.platform.fraud.dto.ShadowComparisonDto;
import com.securecommerce.platform.fraud.dto.ShadowMetricsResponse;
import com.securecommerce.platform.fraud.entity.RiskLevel;
import com.securecommerce.platform.order.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;

public interface ShadowEvaluationService {
    void evaluateShadow(Order order, int ruleRiskScore, RiskLevel ruleRiskLevel, FraudFeatures features);

    void executeAsyncShadowEvaluation(Long orderId, int ruleRiskScore, RiskLevel ruleRiskLevel, FraudFeatures features);

    void recordShadowPrediction(Order order, int ruleRiskScore, RiskLevel ruleRiskLevel, MlInferenceResponse response);

    ShadowMetricsResponse getShadowMetrics();

    Page<ShadowComparisonDto> getShadowEvaluations(
            Instant startDate,
            Instant endDate,
            String modelVersion,
            Boolean agreement,
            String mlPrediction,
            RiskLevel ruleRiskLevel,
            Pageable pageable
    );
}
