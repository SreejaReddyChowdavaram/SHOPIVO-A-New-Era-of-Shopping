package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

public interface ExperimentOrchestrationService {
    Map<String, Object> validateConfig(Map<String, Object> payload);
    Map<String, Object> createConfig(Map<String, Object> payload, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getConfigs(Pageable pageable);

    Map<String, Object> createBatch(Map<String, Object> payload, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getBatches(Pageable pageable);
    Map<String, Object> getBatchDetail(String batchId);

    Page<Map<String, Object>> getRuns(Pageable pageable);
    Map<String, Object> getRunDetail(String runId);
    Map<String, Object> cancelRun(String runId, String adminEmail, String ipAddress);
    Map<String, Object> retryRun(String runId, String adminEmail, String ipAddress);

    Page<Map<String, Object>> getArtifacts(Pageable pageable);
    Map<String, Object> verifyArtifact(String artifactId, String adminEmail, String ipAddress);

    Map<String, Object> compareRuns(List<String> runIds);

    Map<String, Object> createEvidenceBundle(Map<String, Object> payload, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getEvidenceBundles(Pageable pageable);
    Map<String, Object> getEvidenceBundleDetail(String bundleId);
    byte[] exportEvidenceBundleZip(String bundleId, String adminEmail, String ipAddress);
}
