package com.securecommerce.platform.fraud.dto;

public record FeatureMetricDto(
        String featureName,
        String dataType,
        long nonNullCount,
        long missingCount,
        double missingPercentage,
        Double min,
        Double max,
        Double avg
) {}
