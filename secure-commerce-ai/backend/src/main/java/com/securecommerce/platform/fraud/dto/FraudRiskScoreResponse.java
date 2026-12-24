package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudDecision;
import com.securecommerce.platform.fraud.entity.FraudRiskScore;
import com.securecommerce.platform.fraud.entity.RiskLevel;

import java.time.Instant;
import java.util.Collections;
import java.util.List;

public record FraudRiskScoreResponse(
        Long id,
        Long orderId,
        String orderReference,
        Long userId,
        String userEmail,
        int riskScore,
        RiskLevel riskLevel,
        FraudDecision decision,
        List<RiskFactor> riskFactors,
        Instant evaluatedAt,
        String engineVersion
) {
    private static final ObjectMapper OBJECT_MAPPER = new ObjectMapper();

    public FraudRiskScoreResponse(Long id, Long orderId, String orderReference, Long userId, String userEmail, int riskScore, RiskLevel riskLevel, FraudDecision decision, List<RiskFactor> riskFactors, Instant evaluatedAt) {
        this(id, orderId, orderReference, userId, userEmail, riskScore, riskLevel, decision, riskFactors, evaluatedAt, "2.0");
    }

    public static FraudRiskScoreResponse from(FraudRiskScore score) {
        List<RiskFactor> factors = Collections.emptyList();
        if (score.getRiskFactors() != null && !score.getRiskFactors().isBlank()) {
            try {
                factors = OBJECT_MAPPER.readValue(score.getRiskFactors(), new TypeReference<List<RiskFactor>>() {});
            } catch (Exception ignored) {
            }
        }

        String orderRef = score.getOrder() != null ? score.getOrder().getOrderReference() : null;
        Long orderId = score.getOrder() != null ? score.getOrder().getId() : null;
        String email = score.getUser() != null ? score.getUser().getEmail() : "N/A";
        Long userId = score.getUser() != null ? score.getUser().getId() : null;
        String version = score.getEngineVersion() != null ? score.getEngineVersion() : "2.0";

        return new FraudRiskScoreResponse(
                score.getId(),
                orderId,
                orderRef,
                userId,
                email,
                score.getRiskScore(),
                score.getRiskLevel(),
                score.getDecision(),
                factors,
                score.getEvaluatedAt(),
                version
        );
    }
}
