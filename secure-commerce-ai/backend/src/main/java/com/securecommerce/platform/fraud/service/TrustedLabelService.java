package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface TrustedLabelService {
    Page<Map<String, Object>> getLabelInventory(String outcome, String reviewStatus, Pageable pageable);
    Map<String, Object> getLabelDetail(String labelUuid);
    Page<Map<String, Object>> getLabelHistory(String labelUuid, Pageable pageable);
    Map<String, Object> createLabel(Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> reviewLabel(String labelUuid, Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> correctLabel(String labelUuid, Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> disputeLabel(String labelUuid, Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> getLabelQualitySummary(Integer minSampleSize, Double minCoveragePct, Double maxPendingPct);

    Page<Map<String, Object>> getDatasetInventory(Pageable pageable);
    Map<String, Object> createDataset(Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> getDatasetGenerationStatus(String datasetVersion);
    Map<String, Object> getDatasetManifest(String datasetVersion, String adminEmail, String ipAddress);
    Map<String, Object> getDatasetQualityReport(String datasetVersion);
    Map<String, Object> getDatasetLeakageReport(String datasetVersion);
    Map<String, Object> getDatasetReadinessReport(String datasetVersion);
    String exportDatasetSafe(String datasetVersion, String format, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getDatasetAccessHistory(String datasetVersion, Pageable pageable);
}
