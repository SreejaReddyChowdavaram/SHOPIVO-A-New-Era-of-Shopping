package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface ResearchGovernanceService {
    Map<String, Object> validatePolicy(Map<String, Object> payload);
    Map<String, Object> createPolicy(Map<String, Object> payload, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getPolicies(Pageable pageable);

    Map<String, Object> runQualityGateAssessment(Map<String, Object> payload, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getAssessments(String datasetVersion, Pageable pageable);

    Map<String, Object> getLineage(String datasetVersion);
    Map<String, Object> getReproducibilityAssessment(String datasetVersion);
    Map<String, Object> getRemediationRecommendations(String datasetVersion);
}
