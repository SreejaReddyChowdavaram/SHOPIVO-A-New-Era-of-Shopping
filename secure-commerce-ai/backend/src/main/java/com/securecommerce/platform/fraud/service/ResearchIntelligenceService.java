package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface ResearchIntelligenceService {
    Map<String, Object> getFeatureGroups();
    Page<Map<String, Object>> getAblationExperiments(Pageable pageable);
    Map<String, Object> requestAblationExperiment(Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> getModelComparison(Double costFp, Double costFn);
    Map<String, Object> getExplainabilityReports();
    Page<Map<String, Object>> getResearchHistory(Pageable pageable);
}
