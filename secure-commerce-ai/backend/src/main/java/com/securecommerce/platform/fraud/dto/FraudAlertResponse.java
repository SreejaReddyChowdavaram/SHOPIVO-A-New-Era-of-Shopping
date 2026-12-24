package com.securecommerce.platform.fraud.dto;

import com.securecommerce.platform.fraud.entity.AlertSeverity;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import com.securecommerce.platform.fraud.entity.FraudAlert;

import java.time.Instant;

public record FraudAlertResponse(
        Long id,
        Long userId,
        String userEmail,
        String userName,
        Long orderId,
        String orderReference,
        String alertType,
        AlertSeverity severity,
        String description,
        AlertStatus status,
        String resolutionNote,
        Long resolvedById,
        String resolvedByName,
        Instant resolvedAt,
        Instant createdAt,
        FraudAdjudicationOutcome adjudicationOutcome,
        Long adjudicatedById,
        String adjudicatedByName,
        Instant adjudicatedAt,
        String adjudicationNotes
) {
    // 15-arg backward-compatible constructor
    public FraudAlertResponse(
            Long id, Long userId, String userEmail, String userName,
            Long orderId, String orderReference, String alertType,
            AlertSeverity severity, String description, AlertStatus status,
            String resolutionNote, Long resolvedById, String resolvedByName,
            Instant resolvedAt, Instant createdAt
    ) {
        this(
                id, userId, userEmail, userName, orderId, orderReference,
                alertType, severity, description, status, resolutionNote,
                resolvedById, resolvedByName, resolvedAt, createdAt,
                FraudAdjudicationOutcome.UNVERIFIED, null, null, null, null
        );
    }

    public static FraudAlertResponse from(FraudAlert alert) {
        String userName = alert.getUser() != null ? alert.getUser().getFullName() : "N/A";
        String userEmail = alert.getUser() != null ? alert.getUser().getEmail() : "N/A";
        String orderRef = alert.getOrder() != null ? alert.getOrder().getOrderReference() : null;
        Long orderId = alert.getOrder() != null ? alert.getOrder().getId() : null;
        Long resById = alert.getResolvedBy() != null ? alert.getResolvedBy().getId() : null;
        String resByName = alert.getResolvedBy() != null ? alert.getResolvedBy().getFullName() : null;

        Long adjById = alert.getAdjudicatedBy() != null ? alert.getAdjudicatedBy().getId() : null;
        String adjByName = alert.getAdjudicatedBy() != null ? alert.getAdjudicatedBy().getFullName() : null;
        FraudAdjudicationOutcome outcome = alert.getAdjudicationOutcome() != null
                ? alert.getAdjudicationOutcome()
                : FraudAdjudicationOutcome.UNVERIFIED;

        return new FraudAlertResponse(
                alert.getId(),
                alert.getUser().getId(),
                userEmail,
                userName,
                orderId,
                orderRef,
                alert.getAlertType(),
                alert.getSeverity(),
                alert.getDescription(),
                alert.getStatus(),
                alert.getResolutionNote(),
                resById,
                resByName,
                alert.getResolvedAt(),
                alert.getCreatedAt(),
                outcome,
                adjById,
                adjByName,
                alert.getAdjudicatedAt(),
                alert.getAdjudicationNotes()
        );
    }
}
