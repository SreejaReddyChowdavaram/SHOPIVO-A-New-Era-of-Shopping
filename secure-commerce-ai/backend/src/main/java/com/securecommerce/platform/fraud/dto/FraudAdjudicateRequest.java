package com.securecommerce.platform.fraud.dto;

import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import jakarta.validation.constraints.NotNull;

/**
 * FraudAdjudicateRequest — Administrative request to record ground-truth fraud adjudication.
 */
public record FraudAdjudicateRequest(
        @NotNull(message = "Adjudication outcome is required")
        FraudAdjudicationOutcome outcome,
        AlertStatus status,
        String notes
) {}
