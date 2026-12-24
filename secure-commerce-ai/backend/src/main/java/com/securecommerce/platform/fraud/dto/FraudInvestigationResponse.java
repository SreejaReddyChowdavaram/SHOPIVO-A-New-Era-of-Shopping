package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.annotation.JsonProperty;
import com.securecommerce.platform.event.dto.EventResponse;
import com.securecommerce.platform.event.dto.LoginEventResponse;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

public record FraudInvestigationResponse(
        Long userId,
        String email,
        String fullName,
        String role,
        boolean enabled,
        Instant accountCreatedAt,
        int computedTrustScore,
        String trustLevel,
        long totalOrders,
        BigDecimal totalSpent,
        long cancelledOrders,
        long failedPaymentsLast24h,
        long flaggedAlertsCount,
        List<FraudRiskScoreResponse> riskHistory,
        List<FraudAlertResponse> alerts,
        List<LoginEventResponse> recentLogins,
        List<EventResponse> recentEvents
) {
    @JsonProperty("userStatus")
    public String getUserStatus() {
        return enabled ? "ACTIVE" : "INACTIVE";
    }

    @JsonProperty("alertsCount")
    public long getAlertsCount() {
        return flaggedAlertsCount;
    }

    public FraudInvestigationResponse(
            Long userId,
            String email,
            String fullName,
            String role,
            boolean enabled,
            int computedTrustScore,
            String trustLevel,
            long totalOrders,
            long flaggedAlertsCount,
            List<FraudRiskScoreResponse> riskHistory,
            List<FraudAlertResponse> alerts,
            List<LoginEventResponse> recentLogins,
            List<EventResponse> recentEvents
    ) {
        this(
                userId, email, fullName, role, enabled, Instant.now(),
                computedTrustScore, trustLevel, totalOrders, BigDecimal.ZERO,
                0L, 0L, flaggedAlertsCount, riskHistory, alerts, recentLogins, recentEvents
        );
    }
}
