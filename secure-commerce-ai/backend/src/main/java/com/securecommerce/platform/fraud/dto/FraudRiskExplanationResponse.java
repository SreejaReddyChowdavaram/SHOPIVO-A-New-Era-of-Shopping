package com.securecommerce.platform.fraud.dto;

import com.securecommerce.platform.fraud.entity.RiskLevel;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public record FraudRiskExplanationResponse(
        Long explanationId,
        Long orderId,
        String orderReference,
        int riskScore,
        RiskLevel riskLevel,
        String engineVersion,
        String explanationSummary,
        List<RuleContributionDto> ruleContributions,
        Map<String, Object> featureSnapshot,
        Instant evaluatedAt
) {}
