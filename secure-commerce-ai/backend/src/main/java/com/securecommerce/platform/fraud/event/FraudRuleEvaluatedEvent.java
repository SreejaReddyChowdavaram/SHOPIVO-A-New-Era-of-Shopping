package com.securecommerce.platform.fraud.event;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.entity.RiskLevel;

public record FraudRuleEvaluatedEvent(
        Long orderId,
        int ruleRiskScore,
        RiskLevel ruleRiskLevel,
        FraudFeatures features
) {}
