package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.annotation.JsonAlias;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import jakarta.validation.constraints.NotNull;

public record FraudResolveAlertRequest(
        @NotNull(message = "Alert status is required")
        AlertStatus status,
        @JsonAlias({"resolutionNotes", "notes"})
        String resolutionNote,
        FraudAdjudicationOutcome adjudicationOutcome
) {
    public FraudResolveAlertRequest(AlertStatus status, String resolutionNote) {
        this(status, resolutionNote, null);
    }
}
