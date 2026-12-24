package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.Map;

public interface ResearchAnalyticsService {
    Map<String, Object> getOverview(Instant startDate, Instant endDate);
    Map<String, Object> getDatasetAnalytics(String datasetVersion, Instant startDate, Instant endDate);
    Map<String, Object> getExperimentAnalytics(String datasetVersion, String algorithm, Instant startDate, Instant endDate);
    Map<String, Object> getModelAnalytics(String lifecycleStatus);
    Map<String, Object> getGovernanceAnalytics(String decisionStatus, Instant startDate, Instant endDate);
    Map<String, Object> getReproducibilityAnalytics(String datasetVersion);
    Map<String, Object> getMonitoringAnalytics(String alertStatus, Instant startDate, Instant endDate);
    Page<Map<String, Object>> getActivityTimeline(String category, String datasetVersion, Instant startDate, Instant endDate, Pageable pageable);
    Map<String, Object> getTrends(Instant startDate, Instant endDate);
}
