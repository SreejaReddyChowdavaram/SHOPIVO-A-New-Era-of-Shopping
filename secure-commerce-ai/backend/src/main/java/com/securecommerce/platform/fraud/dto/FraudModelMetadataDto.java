package com.securecommerce.platform.fraud.dto;

import java.time.Instant;
import java.util.Map;

public record FraudModelMetadataDto(
        Long id,
        String modelId,
        String modelName,
        String modelVersion,
        String modelType,
        String featureSchemaVersion,
        String trainingDatasetVersion,
        Map<String, Object> evaluationMetrics,
        String status,
        String description,
        Instant createdAt,
        Instant updatedAt
) {}
