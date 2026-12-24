package com.securecommerce.platform.fraud.service;

import java.util.Map;

public interface FraudCollectionHealthService {
    Map<String, Object> getCollectionHealthOverview();
    Map<String, Object> getCollectionTrends(String period);
    Map<String, Object> getDatasetMilestones();
    Map<String, Object> getInfrastructureIntegrity();
}
