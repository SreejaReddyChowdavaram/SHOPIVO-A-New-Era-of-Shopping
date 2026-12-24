package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface MlMonitoringService {
    Map<String, Object> getMonitoringSummary();
    Map<String, Object> getLatestRun();
    Page<Map<String, Object>> getRuns(Pageable pageable);
    Map<String, Object> getRunDetail(String runId);
    Page<Map<String, Object>> getAlerts(String status, Pageable pageable);
    Map<String, Object> getAlertDetail(String alertId);
    Map<String, Object> acknowledgeAlert(String alertId, String adminId);
    Map<String, Object> resolveAlert(String alertId, String notes, String adminId);
    Map<String, Object> getConfig();
    Map<String, Object> updateConfig(Map<String, Object> payload, String adminId);
    Map<String, Object> triggerManualMonitoringRun(Map<String, Object> payload, String adminId, String correlationId);
}
