package com.securecommerce.platform.fraud.dto;

import java.time.Instant;

public record ShadowComparisonDto(
        Long orderId,
        String orderReference,
        int ruleRiskScore,
        String ruleRiskLevel,
        String modelId,
        String modelVersion,
        int modelScore,
        Double modelConfidence,
        Double mlProbability,
        Double mlThreshold,
        String mlPrediction,
        String featureSchemaVersion,
        Boolean agreement,
        String disagreementType,
        String evaluationStatus,
        String failureReason,
        int scoreDisagreement,
        long inferenceTimeMs,
        Instant evaluatedAt
) {}
