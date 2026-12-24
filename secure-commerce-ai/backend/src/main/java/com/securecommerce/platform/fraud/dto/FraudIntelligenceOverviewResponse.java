package com.securecommerce.platform.fraud.dto;

import java.util.List;
import java.util.Map;

public record FraudIntelligenceOverviewResponse(
        long totalEvaluations,
        long openAlerts,
        long criticalRiskOrders,
        long highRiskOrders,
        long mediumRiskOrders,
        long lowRiskOrders,
        long confirmedFraudCases,
        long falsePositiveCases,
        long legitimateTransactions,
        long unverifiedCases,
        long insufficientEvidenceCases,
        double falsePositiveRate,
        double confirmedFraudRate,
        double adjudicationCoverage,
        double averageRiskScore,
        Map<String, Long> riskLevelDistribution,
        Map<String, Long> outcomeDistribution,
        List<HighRiskOrderSummary> highestRiskOrders,
        List<FraudAlertResponse> recentlyDetectedAlerts,
        List<FraudAlertResponse> recentlyAdjudicatedAlerts
) {
    public record HighRiskOrderSummary(
            Long orderId,
            String orderReference,
            String customerEmail,
            int riskScore,
            String riskLevel,
            String decision,
            String evaluatedAt
    ) {}
}
