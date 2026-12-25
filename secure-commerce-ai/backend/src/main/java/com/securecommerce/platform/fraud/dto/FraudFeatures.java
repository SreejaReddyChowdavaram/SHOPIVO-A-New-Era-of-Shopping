package com.securecommerce.platform.fraud.dto;

import java.math.BigDecimal;
import java.util.List;

/**
 * FraudFeatures — Structured feature extraction layer encapsulating customer, transaction,
 * device/network, and payment behavior signals for hybrid risk scoring.
 */
public record FraudFeatures(
        // Customer Behavior
        Long customerId,
        String customerEmail,
        Long accountAgeHours,
        long totalOrdersCount,
        BigDecimal historicalTotalSpend,
        BigDecimal averageOrderValue,
        int historicalOrdersSampleSize,
        /** Delivered orders only: an order that was merely placed proves nothing about the buyer. */
        int completedOrdersCount,
        Double historicalStdDev,
        long ordersInLast60Minutes,
        long ordersInLast10Minutes,
        long ordersInLast24Hours,
        long cartItemCount,
        long recentProductViewsCount,

        // Transaction Behavior
        Long orderId,
        BigDecimal currentOrderAmount,
        int totalItemCount,
        int maxSingleItemQuantity,
        Double amountDeviationRatio,
        Double amountZScore,
        boolean hasSufficientHistoricalBaseline,

        // Device and Network Behavior
        long distinctIpsLast30Days,
        long distinctIpsLast2Hours,
        long failedLoginsLast24Hours,
        boolean hasImpossibleTravel,
        String lastLoginCountry,
        String previousLoginCountry,
        Long minutesBetweenCountryChange,
        boolean isGeoDataReliable,

        // Payment Behavior
        long paymentFailuresLast15Minutes,
        long paymentFailuresLast24Hours,
        long lifetimePaymentsCount,
        long lifetimePaymentFailuresCount,
        Double paymentFailureRate,

        // Cross-Account Network & Seller Behavior
        long sharedIpAccountsCount,
        long sharedIpNewAccountsCount,
        long sharedDeviceAccountsCount,
        long sharedDeviceNewAccountsCount,
        Long primarySellerId,
        long sellerNewBuyersLast24Hours,
        long sellerPaymentFailuresLast24Hours,
        boolean buyerSellerSharedIp
) {
    public FraudFeatures(
            Long customerId, String customerEmail, Long accountAgeHours, long totalOrdersCount,
            BigDecimal historicalTotalSpend, BigDecimal averageOrderValue, int historicalOrdersSampleSize,
            Double historicalStdDev, long ordersInLast60Minutes, long ordersInLast10Minutes,
            long ordersInLast24Hours, long cartItemCount, long recentProductViewsCount,
            Long orderId, BigDecimal currentOrderAmount, int totalItemCount, int maxSingleItemQuantity,
            Double amountDeviationRatio, Double amountZScore, boolean hasSufficientHistoricalBaseline,
            long distinctIpsLast30Days, long distinctIpsLast2Hours, long failedLoginsLast24Hours,
            boolean hasImpossibleTravel, String lastLoginCountry, String previousLoginCountry,
            Long minutesBetweenCountryChange, boolean isGeoDataReliable,
            long paymentFailuresLast15Minutes, long paymentFailuresLast24Hours,
            long lifetimePaymentsCount, long lifetimePaymentFailuresCount, Double paymentFailureRate
    ) {
        this(
                customerId, customerEmail, accountAgeHours, totalOrdersCount,
                historicalTotalSpend, averageOrderValue, historicalOrdersSampleSize, historicalOrdersSampleSize,
                historicalStdDev, ordersInLast60Minutes, ordersInLast10Minutes,
                ordersInLast24Hours, cartItemCount, recentProductViewsCount,
                orderId, currentOrderAmount, totalItemCount, maxSingleItemQuantity,
                amountDeviationRatio, amountZScore, hasSufficientHistoricalBaseline,
                distinctIpsLast30Days, distinctIpsLast2Hours, failedLoginsLast24Hours,
                hasImpossibleTravel, lastLoginCountry, previousLoginCountry,
                minutesBetweenCountryChange, isGeoDataReliable,
                paymentFailuresLast15Minutes, paymentFailuresLast24Hours,
                lifetimePaymentsCount, lifetimePaymentFailuresCount, paymentFailureRate,
                0, 0, 0, 0, null, 0, 0, false
        );
    }

    public boolean isZScoreAvailable() {
        return amountZScore != null && hasSufficientHistoricalBaseline;
    }

    public boolean isNewCustomer() {
        return totalOrdersCount <= 1;
    }

    public boolean isTrustedEstablishedCustomer() {
        return accountAgeHours != null && accountAgeHours >= 24L * 30L
                && historicalOrdersSampleSize >= 3
                && paymentFailuresLast24Hours == 0
                && failedLoginsLast24Hours == 0
                && distinctIpsLast2Hours <= 1
                && !hasImpossibleTravel
                && sharedIpAccountsCount <= 1
                && sharedDeviceAccountsCount <= 1
                && !buyerSellerSharedIp;
    }
}
