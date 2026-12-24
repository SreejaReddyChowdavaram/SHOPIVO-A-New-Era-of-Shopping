package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.RiskFactor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * BehaviouralAnomalyEvaluator — Statistical and behavioral anomaly detection.
 * Evaluates deviation from personal customer baseline using Z-score, ratio bounds,
 * basket size, and spending velocity.
 *
 * Missing baseline data (e.g. new accounts, small sample sizes) is marked unavailable,
 * never penalized.
 */
@Slf4j
@Component
public class BehaviouralAnomalyEvaluator {

    private static final BigDecimal MIN_AMOUNT_FOR_ANOMALY = new BigDecimal("5000.00");
    private static final int MAX_NORMAL_BASKET_ITEM_QTY = 20;

    public List<RiskFactor> evaluateAnomalies(FraudFeatures features) {
        List<RiskFactor> factors = new ArrayList<>();
        if (features == null || features.currentOrderAmount() == null) {
            return factors;
        }

        // 1. Statistical Z-Score Anomaly (Order amount vs customer personal historical distribution)
        evaluateZScoreAnomaly(features, factors);

        // 2. Fallback Ratio Anomaly (When Z-score cannot be safely calculated due to small N or zero variance)
        evaluateFallbackRatioAnomaly(features, factors);

        // 3. Basket Quantity Anomaly (Abnormally large single-item bulk quantity)
        evaluateBasketQuantityAnomaly(features, factors);

        // 4. Rolling Spending Velocity Anomaly (Concentrated burst within 24 hours for established customer)
        evaluateSpendingVelocityAnomaly(features, factors);

        return factors;
    }

    private void evaluateZScoreAnomaly(FraudFeatures features, List<RiskFactor> factors) {
        if (!features.isZScoreAvailable()) {
            return;
        }

        Double z = features.amountZScore();
        if (z == null) return;

        // If amount is >= 3 standard deviations above mean (p < 0.0013 in normal dist)
        if (z >= 3.0) {
            factors.add(new RiskFactor(
                    "Z_SCORE_ANOMALY",
                    25,
                    "Statistical Amount Anomaly (High)",
                    String.format("Order amount (₹%s) is %.2fσ above customer baseline mean (₹%s, σ=%.2f, N=%d).",
                            features.currentOrderAmount(), z, features.averageOrderValue(),
                            features.historicalStdDev(), features.historicalOrdersSampleSize()),
                    "HIGH",
                    1.0,
                    String.format("Z-Score: %.2f | Mean: ₹%s | StdDev: %.2f | Sample: %d",
                            z, features.averageOrderValue(), features.historicalStdDev(), features.historicalOrdersSampleSize())
            ));
        } else if (z >= 2.0) {
            factors.add(new RiskFactor(
                    "Z_SCORE_ANOMALY",
                    15,
                    "Statistical Amount Anomaly (Moderate)",
                    String.format("Order amount (₹%s) is %.2fσ above customer baseline mean (₹%s, σ=%.2f, N=%d).",
                            features.currentOrderAmount(), z, features.averageOrderValue(),
                            features.historicalStdDev(), features.historicalOrdersSampleSize()),
                    "MEDIUM",
                    1.0,
                    String.format("Z-Score: %.2f | Mean: ₹%s | StdDev: %.2f | Sample: %d",
                            z, features.averageOrderValue(), features.historicalStdDev(), features.historicalOrdersSampleSize())
            ));
        }
    }

    private void evaluateFallbackRatioAnomaly(FraudFeatures features, List<RiskFactor> factors) {
        // Only run when Z-score was NOT applicable, but we have at least 2 historical orders and amount >= 5000
        if (features.isZScoreAvailable() || features.historicalOrdersSampleSize() < 2) {
            return;
        }

        if (features.currentOrderAmount().compareTo(MIN_AMOUNT_FOR_ANOMALY) < 0) {
            return;
        }

        Double ratio = features.amountDeviationRatio();
        double minRatio = features.isTrustedEstablishedCustomer() ? 4.0 : 3.0;
        if (ratio != null && ratio > minRatio) {
            factors.add(new RiskFactor(
                    "AMOUNT_RATIO_ANOMALY",
                    20,
                    "Unusual Order Value",
                    String.format("Order amount (₹%s) is %.1fx historical average (₹%s) with low baseline variance (N=%d).",
                            features.currentOrderAmount(), ratio, features.averageOrderValue(), features.historicalOrdersSampleSize()),
                    "MEDIUM",
                    1.0,
                    String.format("Ratio: %.1fx | Historical Mean: ₹%s | Baseline Sample: %d",
                            ratio, features.averageOrderValue(), features.historicalOrdersSampleSize())
            ));
        }
    }

    private void evaluateBasketQuantityAnomaly(FraudFeatures features, List<RiskFactor> factors) {
        if (features.maxSingleItemQuantity() >= MAX_NORMAL_BASKET_ITEM_QTY) {
            factors.add(new RiskFactor(
                    "BASKET_QUANTITY_ANOMALY",
                    15,
                    "Bulk Item Quantity Anomaly",
                    String.format("Single item quantity of %d units exceeds normal consumer retail order profile.",
                            features.maxSingleItemQuantity()),
                    "MEDIUM",
                    1.0,
                    String.format("Max item quantity: %d units (Threshold: %d)",
                            features.maxSingleItemQuantity(), MAX_NORMAL_BASKET_ITEM_QTY)
            ));
        }
    }

    private void evaluateSpendingVelocityAnomaly(FraudFeatures features, List<RiskFactor> factors) {
        // Only for established customers (>= 3 prior orders) placing >= 5 orders in 24 hours
        // and with orders distributed across earlier sessions (to avoid double-counting short-term 10m/60m bursts)
        long velocityThreshold = features.isTrustedEstablishedCustomer() ? 8 : 5;
        if (features.historicalOrdersSampleSize() >= 3 && features.ordersInLast24Hours() >= velocityThreshold) {
            long prior23Hours = features.ordersInLast24Hours() - features.ordersInLast60Minutes();
            if (prior23Hours >= 2) {
                factors.add(new RiskFactor(
                        "SPENDING_VELOCITY_ANOMALY",
                        15,
                        "Elevated 24h Order Frequency",
                        String.format("Customer placed %d orders within 24 hours across multiple sessions, exceeding normal purchasing cadence.",
                                features.ordersInLast24Hours()),
                        "MEDIUM",
                        1.0,
                        String.format("Orders last 24h: %d (Prior session orders: %d) | Historical total: %d",
                                features.ordersInLast24Hours(), prior23Hours, features.totalOrdersCount())
                ));
            }
        }
    }
}
