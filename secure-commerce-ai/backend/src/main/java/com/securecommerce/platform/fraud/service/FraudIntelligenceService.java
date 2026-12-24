package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.*;

import java.time.Instant;
import java.util.List;

public interface FraudIntelligenceService {

    FraudIntelligenceOverviewResponse getOverview();

    List<FraudTrendItemResponse> getTrends(int days);

    List<RulePerformanceResponse> getRulePerformance();

    FalsePositiveAnalysisResponse getFalsePositiveAnalysis();

    FeatureQualityReportResponse getFeatureQualityReport();

    DatasetMetadataResponse getDatasetMetadata();

    String exportHistoricalDatasetCsv(boolean includeUnlabeled, String adminEmail, String ipAddress);

    List<FraudModelMetadataDto> getModelMetadataList();

    FraudModelMetadataDto registerOrUpdateModel(FraudModelMetadataDto dto, String adminEmail);

    FraudModelMetadataDto setModelStatus(String modelId, String status, String adminEmail);
}
