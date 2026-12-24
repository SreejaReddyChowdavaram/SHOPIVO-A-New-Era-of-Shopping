package com.securecommerce.platform.fraud.dto;

import java.util.List;

public record FalsePositiveAnalysisResponse(
        long totalAlerts,
        long adjudicatedAlerts,
        long confirmedFraud,
        long legitimateTransactions,
        long falsePositiveAlerts,
        long insufficientEvidence,
        long unverifiedAlerts,
        double falsePositiveRate,
        String formulaDocumentation,
        double confirmedFraudRate,
        double adjudicationCoverage,
        double unverifiedPercentage,
        List<RiskLevelOutcomeSummary> riskLevelOutcomes,
        List<RulePerformanceResponse> ruleFalsePositiveFrequency
) {
    public record RiskLevelOutcomeSummary(
            String riskLevel,
            long totalAlerts,
            long confirmedFraud,
            long legitimateTransactions,
            long falsePositiveAlerts,
            long unverifiedAlerts
    ) {}
}
