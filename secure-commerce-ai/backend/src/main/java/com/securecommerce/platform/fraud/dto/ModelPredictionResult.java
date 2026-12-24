package com.securecommerce.platform.fraud.dto;

public record ModelPredictionResult(
        String modelId,
        String modelVersion,
        Integer predictedScore,
        Double confidence,
        Double anomalyProbability,
        long inferenceTimeMs,
        String status,
        String notes
) {}
