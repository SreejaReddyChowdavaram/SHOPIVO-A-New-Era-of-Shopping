package com.securecommerce.platform.fraud.dto;

import java.time.Instant;
import java.util.List;

public record FeatureQualityReportResponse(
        long totalEvaluationsAnalyzed,
        String schemaVersion,
        String telemetryHealth,
        List<FeatureDefinitionDto> features,
        List<FeatureMetricDto> qualityMetrics,
        Instant lastExtractionTime,
        long extractionFailures
) {}
