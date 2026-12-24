package com.securecommerce.platform.fraud.dto;

public record RuleContributionDto(
        String code,
        String title,
        int points,
        double weight,
        double weightedPoints,
        String severity,
        String evidence
) {}
