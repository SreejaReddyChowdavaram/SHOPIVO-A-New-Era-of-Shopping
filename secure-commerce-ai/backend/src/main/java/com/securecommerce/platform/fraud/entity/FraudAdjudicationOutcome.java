package com.securecommerce.platform.fraud.entity;

public enum FraudAdjudicationOutcome {
    UNVERIFIED,
    CONFIRMED_FRAUD,
    LEGITIMATE_TRANSACTION,
    FALSE_POSITIVE_ALERT,
    INSUFFICIENT_EVIDENCE
}
