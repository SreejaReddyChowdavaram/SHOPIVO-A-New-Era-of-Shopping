package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Map;

public interface DatasetOperationsService {
    Page<Map<String, Object>> getAdjudicationQueue(
            String outcome, String riskLevel, Boolean disagreement,
            Boolean mlFailure, String labelMaturity, String search, Pageable pageable
    );
    Page<Map<String, Object>> getAdjudicationQueue(
            String outcome, String riskLevel, Boolean disagreement,
            Boolean mlFailure, String labelMaturity, String search,
            Boolean evidenceComplete, String reviewPriority,
            Instant startDate, Instant endDate, String sortBy, Pageable pageable
    );
    Map<String, Object> getAdjudicationDetail(Long orderId);
    Page<Map<String, Object>> getAdjudicationHistory(Long orderId, Pageable pageable);
    Map<String, Object> adjudicateOrder(Long orderId, Map<String, Object> payload, String adminEmail, String ipAddress);

    Map<String, Object> getDatasetEligibilityOverview();
    Map<String, Object> getDatasetQualityOverview();
    Map<String, Object> getFeatureManifest();

    Page<Map<String, Object>> getDatasetVersions(Pageable pageable);
    Map<String, Object> getDatasetVersionDetail(String datasetVersion);
    Map<String, Object> createDatasetVersion(Map<String, Object> payload, String adminEmail, String ipAddress);
    String exportPrivacySafeCsv(boolean eligibleOnly, String adminEmail, String ipAddress);
}
