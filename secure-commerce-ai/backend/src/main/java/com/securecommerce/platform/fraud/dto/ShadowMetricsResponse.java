package com.securecommerce.platform.fraud.dto;

import java.util.List;
import java.util.Map;

public record ShadowMetricsResponse(
        boolean shadowModeEnabled,
        boolean shadowIntegrationEnabled,
        boolean inferenceClientEnabled,
        String activeModelId,
        String activeModelVersion,
        String modelStatus,
        long totalShadowEvaluations,
        long completedEvaluations,
        long failedEvaluations,
        long unavailableCount,
        double agreementRate,
        double disagreementRate,
        long ruleHighMlLowCount,
        long ruleLowMlHighCount,
        double averageDisagreement,
        long within10PointsCount,
        double within10PointsRate,
        double averageInferenceTimeMs,
        double p95InferenceTimeMs,
        Map<String, Long> modelVersionDistribution,
        Map<String, Long> mlClassificationDistribution,
        Map<String, Long> operationalCounters,
        List<ShadowComparisonDto> recentComparisons
) {}
