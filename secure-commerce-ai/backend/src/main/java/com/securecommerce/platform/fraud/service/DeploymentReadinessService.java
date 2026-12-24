package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

/**
 * Sprint 20 — Deployment Readiness, Configuration Governance & Environment Validation.
 *
 * <p>Assessment-only service. Never deploys, never modifies configuration, never exposes secrets,
 * and never activates ML scoring.</p>
 */
public interface DeploymentReadinessService {

    Map<String, Object> getOverview();

    Map<String, Object> getConfigurationInventory();

    Map<String, Object> validateConfiguration();

    Map<String, Object> validateConfigurationValues(Map<String, String> candidateConfig);

    Map<String, Object> detectConfigurationDrift();

    Map<String, Object> getSecurityReadiness();

    Map<String, Object> getDependencyCompatibility();

    Map<String, Object> getMigrationReadiness();

    Map<String, Object> getApiCompatibility();

    Map<String, Object> runAssessment(String adminEmail, String ipAddress);

    Page<Map<String, Object>> getAssessmentHistory(Pageable pageable);

    Page<Map<String, Object>> getRiskFindings(String assessmentId, Pageable pageable);

    Map<String, Object> exportReleaseEvidence(String assessmentId, String adminEmail, String ipAddress);
}
