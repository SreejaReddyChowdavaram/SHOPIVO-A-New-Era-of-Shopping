package com.securecommerce.platform.fraud.dto;

import com.securecommerce.platform.fraud.entity.FraudDecision;
import com.securecommerce.platform.fraud.entity.RiskLevel;

import java.time.Instant;
import java.util.List;

public record FraudEvaluationResult(
        int riskScore,
        RiskLevel riskLevel,
        FraudDecision decision,
        List<RiskFactor> riskFactors,
        Instant evaluatedAt,
        String engineVersion
) {
    public FraudEvaluationResult(int riskScore, RiskLevel riskLevel, FraudDecision decision, List<RiskFactor> riskFactors) {
        this(riskScore, riskLevel, decision, riskFactors, Instant.now(), "2.0");
    }
}
