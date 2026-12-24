package com.securecommerce.platform.fraud.dto;

public record FraudTrendItemResponse(
        String date,
        long evaluationsCount,
        long alertsCount,
        long confirmedFraudCount,
        long falsePositiveCount,
        double averageScore
) {}
