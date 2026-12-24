package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.ModelPredictionResult;
import com.securecommerce.platform.order.entity.Order;

public interface FraudModelScoringService {
    ModelPredictionResult predictRisk(FraudFeatures features, Order order);
    String getActiveModelId();
    String getActiveModelVersion();
    String getStatus();
    boolean isEnabled();
}
