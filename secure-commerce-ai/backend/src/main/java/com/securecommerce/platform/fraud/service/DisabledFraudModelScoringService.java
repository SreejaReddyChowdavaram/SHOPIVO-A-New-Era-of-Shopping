package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.ModelPredictionResult;
import com.securecommerce.platform.order.entity.Order;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

@Slf4j
@Service
public class DisabledFraudModelScoringService implements FraudModelScoringService {

    @Override
    public ModelPredictionResult predictRisk(FraudFeatures features, Order order) {
        return new ModelPredictionResult(
                "NONE",
                "0.0.0",
                null,
                0.0,
                0.0,
                0L,
                "DISABLED",
                "Machine Learning scoring engine is currently disabled or uninitialized. Operating in rule-based baseline mode."
        );
    }

    @Override
    public String getActiveModelId() {
        return "NONE";
    }

    @Override
    public String getActiveModelVersion() {
        return "0.0.0";
    }

    @Override
    public String getStatus() {
        return "DISABLED";
    }

    @Override
    public boolean isEnabled() {
        return false;
    }
}
