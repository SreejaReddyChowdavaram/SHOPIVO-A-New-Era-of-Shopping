package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

public interface ExperimentService {
    Map<String, Object> getExperimentOverview();
    Page<Map<String, Object>> getExperiments(Pageable pageable);
    Map<String, Object> getExperimentDetail(String experimentId);
    Map<String, Object> createExperiment(Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> completeExperiment(String experimentId, Map<String, Object> resultPayload, String adminEmail);
    Map<String, Object> cancelExperiment(String experimentId, String adminEmail, String ipAddress);
    Map<String, Object> compareExperiments(List<String> experimentIds);
    Map<String, Object> getAdvisoryRecommendations(String datasetVersion);
}
