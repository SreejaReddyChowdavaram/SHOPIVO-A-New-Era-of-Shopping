package com.securecommerce.platform.fraud.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.math.BigDecimal;

/**
 * Transaction-time ML inference request DTO matching Python schema v1.0.0.
 * Excludes PII (customerEmail, customerId), rule scores, and adjudication outcomes.
 */
public record MlInferenceRequest(
        @JsonProperty("feature_schema_version") String featureSchemaVersion,
        @JsonProperty("order_reference") String orderReference,
        @JsonProperty("features") FeaturePayload features
) {
    public record FeaturePayload(
            @JsonProperty("order_amount") double orderAmount,
            @JsonProperty("total_item_count") int totalItemCount,
            @JsonProperty("account_age_hours") long accountAgeHours,
            @JsonProperty("total_orders_count") long totalOrdersCount,
            @JsonProperty("historical_total_spend") double historicalTotalSpend,
            @JsonProperty("average_order_value") double averageOrderValue,
            @JsonProperty("amount_deviation_ratio") double amountDeviationRatio,
            @JsonProperty("amount_z_score") Double amountZScore,
            @JsonProperty("orders_in_last_10_minutes") long ordersInLast10Minutes,
            @JsonProperty("orders_in_last_60_minutes") long ordersInLast60Minutes,
            @JsonProperty("orders_in_last_24_hours") long ordersInLast24Hours,
            @JsonProperty("distinct_ips_last_30_days") long distinctIpsLast30Days,
            @JsonProperty("failed_logins_last_24_hours") long failedLoginsLast24Hours,
            @JsonProperty("payment_failures_last_24_hours") long paymentFailuresLast24Hours,
            @JsonProperty("payment_failure_rate") double paymentFailureRate,
            @JsonProperty("has_impossible_travel") boolean hasImpossibleTravel
    ) {}

    public static MlInferenceRequest from(FraudFeatures f, String orderReference, String schemaVersion) {
        FeaturePayload payload = new FeaturePayload(
                toDouble(f.currentOrderAmount(), 0.0),
                Math.max(0, f.totalItemCount()),
                f.accountAgeHours() != null ? Math.max(0L, f.accountAgeHours()) : 0L,
                Math.max(0L, f.totalOrdersCount()),
                toDouble(f.historicalTotalSpend(), 0.0),
                toDouble(f.averageOrderValue(), 0.0),
                f.amountDeviationRatio() != null ? Math.max(0.0, f.amountDeviationRatio()) : 1.0,
                f.amountZScore(),
                Math.max(0L, f.ordersInLast10Minutes()),
                Math.max(0L, f.ordersInLast60Minutes()),
                Math.max(0L, f.ordersInLast24Hours()),
                Math.max(0L, f.distinctIpsLast30Days()),
                Math.max(0L, f.failedLoginsLast24Hours()),
                Math.max(0L, f.paymentFailuresLast24Hours()),
                f.paymentFailureRate() != null ? Math.max(0.0, Math.min(1.0, f.paymentFailureRate())) : 0.0,
                f.hasImpossibleTravel()
        );
        return new MlInferenceRequest(schemaVersion, orderReference, payload);
    }

    private static double toDouble(BigDecimal bd, double fallback) {
        return bd != null ? Math.max(0.0, bd.doubleValue()) : fallback;
    }
}
