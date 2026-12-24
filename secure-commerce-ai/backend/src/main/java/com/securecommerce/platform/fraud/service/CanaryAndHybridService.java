package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.entity.FraudCanaryAssignment;
import com.securecommerce.platform.fraud.entity.FraudHybridScoreExperiment;
import com.securecommerce.platform.order.entity.Order;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface CanaryAndHybridService {
    Map<String, Object> getCanaryConfiguration();
    Map<String, Object> getCanaryStatus();
    Map<String, Object> proposeCanaryConfiguration(Map<String, Object> payload, String adminEmail, String ipAddress);
    Map<String, Object> activateCanary(String approvedRequestId, String adminEmail, String ipAddress);
    Map<String, Object> deactivateCanary(String reason, String adminEmail, String ipAddress);

    FraudCanaryAssignment assignCanaryDeterministic(Order order, String stableCustomerKey);
    FraudHybridScoreExperiment computeIsolatedHybridScore(
            Order order, int ruleScore, Double mlProbability, String modelId, String modelVersion, String schemaVersion
    );

    Map<String, Object> getHybridConfiguration();
    Page<Map<String, Object>> getHybridExperiments(Pageable pageable);
    Map<String, Object> getHybridScoreAnalysis();

    Map<String, Object> getCanaryMonitoringOverview();
    Page<Map<String, Object>> getCanaryMonitoringHistory(Pageable pageable);
    Map<String, Object> getRollbackRecommendations();
}
