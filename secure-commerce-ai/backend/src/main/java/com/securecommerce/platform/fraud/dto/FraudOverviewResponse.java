package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.Map;

public record FraudOverviewResponse(
        long totalEvaluations,
        long lowRiskCount,
        long mediumRiskCount,
        long highRiskCount,
        long criticalRiskCount,
        long openAlertsCount,
        long investigatingAlertsCount,
        long resolvedAlertsCount,
        long falsePositiveAlertsCount,
        long flaggedOrdersCount,
        double averageRiskScore,
        double alertResolutionRate,
        double falsePositiveRate,
        Map<String, Long> alertTypeDistribution,
        Map<String, Long> topRiskFactors,
        long unverifiedCount,
        long confirmedFraudCount,
        long legitimateCount,
        long falsePositiveOutcomeCount,
        long insufficientEvidenceCount
) {
    @JsonProperty("totalAlerts")
    public long getTotalAlerts() {
        return openAlertsCount + investigatingAlertsCount + resolvedAlertsCount + falsePositiveAlertsCount;
    }

    @JsonProperty("pendingAlerts")
    public long getPendingAlerts() {
        return openAlertsCount + investigatingAlertsCount;
    }

    @JsonProperty("criticalAlerts")
    public long getCriticalAlerts() {
        return criticalRiskCount;
    }

    @JsonProperty("resolvedAlerts")
    public long getResolvedAlerts() {
        return resolvedAlertsCount;
    }

    // 15-arg backward-compatible constructor
    public FraudOverviewResponse(
            long totalEvaluations,
            long lowRiskCount,
            long mediumRiskCount,
            long highRiskCount,
            long criticalRiskCount,
            long openAlertsCount,
            long investigatingAlertsCount,
            long resolvedAlertsCount,
            long falsePositiveAlertsCount,
            long flaggedOrdersCount,
            double averageRiskScore,
            double alertResolutionRate,
            double falsePositiveRate,
            Map<String, Long> alertTypeDistribution,
            Map<String, Long> topRiskFactors
    ) {
        this(
                totalEvaluations, lowRiskCount, mediumRiskCount, highRiskCount, criticalRiskCount,
                openAlertsCount, investigatingAlertsCount, resolvedAlertsCount, falsePositiveAlertsCount,
                flaggedOrdersCount, averageRiskScore, alertResolutionRate, falsePositiveRate,
                alertTypeDistribution, topRiskFactors,
                openAlertsCount + investigatingAlertsCount + resolvedAlertsCount + falsePositiveAlertsCount,
                0L, 0L, 0L, 0L
        );
    }

    // 10-arg backward-compatible constructor
    public FraudOverviewResponse(
            long totalEvaluations,
            long lowRiskCount,
            long mediumRiskCount,
            long highRiskCount,
            long criticalRiskCount,
            long openAlertsCount,
            long investigatingAlertsCount,
            long resolvedAlertsCount,
            double averageRiskScore,
            Map<String, Long> alertTypeDistribution
    ) {
        this(
                totalEvaluations,
                lowRiskCount,
                mediumRiskCount,
                highRiskCount,
                criticalRiskCount,
                openAlertsCount,
                investigatingAlertsCount,
                resolvedAlertsCount,
                0L,
                highRiskCount + criticalRiskCount,
                averageRiskScore,
                (openAlertsCount + investigatingAlertsCount + resolvedAlertsCount) > 0
                        ? Math.round(((double) resolvedAlertsCount / (openAlertsCount + investigatingAlertsCount + resolvedAlertsCount)) * 1000.0) / 10.0
                        : 0.0,
                0.0,
                alertTypeDistribution,
                Map.of(),
                openAlertsCount + investigatingAlertsCount + resolvedAlertsCount,
                0L, 0L, 0L, 0L
        );
    }
}
