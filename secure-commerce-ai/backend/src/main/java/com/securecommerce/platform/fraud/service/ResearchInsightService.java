package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

public interface ResearchInsightService {
    Map<String, Object> generateInsights(String adminEmail, String ipAddress);
    Page<Map<String, Object>> getInsights(String category, String severity, String status, String search, Pageable pageable);
    Map<String, Object> getOverview();
    Map<String, Object> getInsightDetail(String insightId);
    Map<String, Object> acknowledgeInsight(String insightId, String reason, String adminEmail, String ipAddress);
    Map<String, Object> resolveInsight(String insightId, String reason, String adminEmail, String ipAddress);
    Map<String, Object> dismissInsight(String insightId, String reason, String adminEmail, String ipAddress);
    Page<Map<String, Object>> getHistory(String insightId, Pageable pageable);
    List<Map<String, Object>> getRules();
}
