package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.time.Instant;

public record TrustScoreResponse(
        Long userId,
        String email,
        String fullName,
        String role,
        int trustScore,
        String trustGrade,
        long totalOrders,
        long successfulOrders,
        long flaggedAlerts,
        Instant lastActivityAt
) {
    @JsonProperty("trustLevel")
    public String getTrustLevel() {
        return trustGrade;
    }
}
