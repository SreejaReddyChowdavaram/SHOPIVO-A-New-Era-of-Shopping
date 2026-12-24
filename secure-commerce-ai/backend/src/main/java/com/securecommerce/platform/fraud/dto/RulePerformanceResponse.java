package com.securecommerce.platform.fraud.dto;

public record RulePerformanceResponse(
        String ruleCode,
        String ruleTitle,
        long timesTriggered,
        long totalPoints,
        double averageWeight,
        long confirmedFraudCount,
        long falsePositiveCount,
        double falsePositiveRate
) {}
