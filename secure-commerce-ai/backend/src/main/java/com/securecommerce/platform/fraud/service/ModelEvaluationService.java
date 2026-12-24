package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface ModelEvaluationService {
    Map<String, Object> saveEvaluationReport(Map<String, Object> reportPayload, String adminEmail);
    Map<String, Object> getLatestEvaluationSummary();
    Page<Map<String, Object>> getEvaluationHistory(Pageable pageable);
    Map<String, Object> getEvaluationDetail(String evaluationId);
    Map<String, Object> getEvaluationThresholds(String evaluationId);
    Map<String, Object> getEvaluationCalibration(String evaluationId);
    Map<String, Object> getEvaluationComparison(String evaluationId);
    Map<String, Object> getEvaluationDatasetQuality(String evaluationId);
}
