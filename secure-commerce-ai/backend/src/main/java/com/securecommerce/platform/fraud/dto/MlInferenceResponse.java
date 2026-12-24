package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

public record MlInferenceResponse(
        @JsonProperty("status") String status,
        @JsonProperty("model_name") String modelName,
        @JsonProperty("model_version") String modelVersion,
        @JsonProperty("feature_schema_version") String featureSchemaVersion,
        @JsonProperty("fraud_probability") Double fraudProbability,
        @JsonProperty("threshold") Double threshold,
        @JsonProperty("prediction") String prediction,
        @JsonProperty("latency_ms") Double latencyMs,
        @JsonProperty("evaluated_at") String evaluatedAt
) {
    public static MlInferenceResponse unavailable(String status, String schemaVersion) {
        return new MlInferenceResponse(
                status,
                "NONE",
                "0.0.0",
                schemaVersion,
                null,
                null,
                "DISABLED",
                0.0,
                null
        );
    }

    public boolean isSuccess() {
        return "SUCCESS".equalsIgnoreCase(status) && fraudProbability != null;
    }
}
