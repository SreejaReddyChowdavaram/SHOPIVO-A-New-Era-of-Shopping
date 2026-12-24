package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface ResearchValidationService {
    Map<String, Object> getDatasetSufficiency(String datasetVersion);
    Map<String, Object> getConfidenceReport(String datasetVersion);
    Map<String, Object> getRobustnessAnalysis(String datasetVersion);
    Map<String, Object> getOperatingPoints(Double minPrecision, Double minRecall, Double maxFpr);
    Map<String, Object> estimateWorkload(Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> getPairedRuleVsMlComparison(String datasetVersion);
    Map<String, Object> getDecisionReport(String datasetVersion, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getValidationHistory(Pageable pageable);
}
