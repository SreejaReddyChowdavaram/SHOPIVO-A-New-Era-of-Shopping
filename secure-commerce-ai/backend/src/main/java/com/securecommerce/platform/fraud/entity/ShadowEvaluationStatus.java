package com.securecommerce.platform.fraud.entity;

public enum ShadowEvaluationStatus {
    PENDING,
    COMPLETED,
    SKIPPED_DISABLED,
    SKIPPED_MODEL_UNAVAILABLE,
    FAILED,
    FAILED_SCHEMA_MISMATCH
}
