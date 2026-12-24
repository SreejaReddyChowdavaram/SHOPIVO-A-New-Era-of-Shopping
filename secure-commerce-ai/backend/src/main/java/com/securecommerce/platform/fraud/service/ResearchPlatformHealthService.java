package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface ResearchPlatformHealthService {
    Map<String, Object> getPlatformHealthOverview();
    Map<String, Object> runReadOnlyIntegrityValidation(String adminEmail, String ipAddress);
    Page<Map<String, Object>> getIntegrityRuns(Pageable pageable);
    Page<Map<String, Object>> getIntegrityFindings(String runId, String severity, String resolutionStatus, Pageable pageable);
    Map<String, Object> getPerformanceOverview();
    String exportIntegrityFindingsJson(String runId, String adminEmail, String ipAddress);
}
