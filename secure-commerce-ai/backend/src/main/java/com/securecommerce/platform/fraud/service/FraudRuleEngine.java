package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.RiskFactor;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * FraudRuleEngine — Deterministic heuristic security rules evaluator.
 * Evaluates transaction velocity, bursts of payment failures, new account risk,
 * and geographic/impossible travel anomalies.
 *
 * Missing telemetry is never penalized.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FraudRuleEngine {

    private final FraudFeatureExtractor featureExtractor;

    private static final java.util.Set<String> DISPOSABLE_EMAIL_DOMAINS = java.util.Set.of(
            "mailinator.com", "tempmail.com", "guerrillamail.com", "10minutemail.com",
            "throwawaymail.com", "dispostable.com", "trashmail.com", "fakeinbox.com",
            "yopmail.com", "sharklasers.com", "getairmail.com", "temp-mail.org",
            "generator.email", "mohmal.com", "burnermail.io"
    );

    /**
     * Evaluates rules against extracted fraud features.
     */
    public List<RiskFactor> evaluateRules(FraudFeatures features) {
        List<RiskFactor> factors = new ArrayList<>();
        if (features == null) {
            return factors;
        }

        // Rule 1: Order Velocity (Past 60 Minutes)
        evaluateOrderVelocity60m(features, factors);

        // Rule 2: Rapid Velocity Surge (Past 10 Minutes)
        evaluateOrderVelocity10m(features, factors);

        // Rule 3: Payment Failure Burst (>=3 failed attempts in last 15 minutes)
        evaluatePaymentFailureBurst(features, factors);

        // Rule 4: New Account High Value (Account < 2 hours old placing order >= ₹10,000)
        evaluateNewAccountHighValue(features, factors);

        // Rule 5: Exceptionally High Total Amount (Order >= ₹50,000)
        evaluateHighTotalAmount(features, factors);

        // Rule 6: Geographically Dispersed IP Burst (>= 3 distinct IPs in 2 hours)
        evaluateGeographicIpBurst(features, factors);

        // Rule 7: Suspicious Disposable Email Domain
        evaluateSuspiciousEmailDomain(features, factors);

        // Rule 8: First-Time High-Value Order (0 prior orders placing order >= ₹15,000)
        evaluateFirstTimeHighValue(features, factors);

        // Rule 9: Geolocation Anomaly (Impossible travel velocity between verified countries)
        evaluateGeolocationAnomaly(features, factors);

        // Rule 10: Suspicious Failed Logins Burst (>= 5 failed logins in 24 hours)
        evaluateFailedLoginBurst(features, factors);

        // Rule 11: Disposable Email + High-Value / New Account Combination
        evaluateDisposableEmailCombo(features, factors);

        // Rule 12: Account Takeover Combo (IP Dispersion / Impossible Travel + Failed Logins)
        evaluateAccountTakeoverCombo(features, factors);

        // Rule 13: Coordinated Shared IP Ring (distinguishes benign shared NAT from multi-account rings)
        evaluateCoordinatedSharedIp(features, factors);

        // Rule 14: Shared Device Ring (distinguishes benign household device from multi-account rings)
        evaluateSharedDeviceRing(features, factors);

        // Rule 15: Buyer-Seller Shared Infrastructure (collusion / self-dealing)
        evaluateBuyerSellerSharedInfrastructure(features, factors);

        // Rule 16: Seller Coordinated New Buyers
        evaluateSellerCoordinatedNewBuyers(features, factors);

        // Rule 17: Seller Payment Failure Surge
        evaluateSellerPaymentFailureSurge(features, factors);

        return factors;
    }

    /**
     * Backward-compatible convenience method.
     */
    public List<RiskFactor> evaluateRules(Order order, User customer) {
        if (order == null || customer == null) {
            return new ArrayList<>();
        }
        FraudFeatures features = featureExtractor.extractFeatures(order, customer);
        return evaluateRules(features);
    }

    private void evaluateOrderVelocity60m(FraudFeatures features, List<RiskFactor> factors) {
        // >= 5 orders in past 60 minutes
        if (features.ordersInLast60Minutes() >= 5) {
            factors.add(new RiskFactor(
                    "VELOCITY_BURST",
                    25,
                    "High Order Velocity",
                    String.format("Customer placed %d orders in the past 60 minutes.", features.ordersInLast60Minutes()),
                    "MEDIUM",
                    1.0,
                    String.format("Count: %d orders in 60m (Threshold: 5)", features.ordersInLast60Minutes())
            ));
        }
    }

    private void evaluateOrderVelocity10m(FraudFeatures features, List<RiskFactor> factors) {
        // >= 4 orders in past 10 minutes (rapid repeat burst)
        if (features.ordersInLast10Minutes() >= 4) {
            factors.add(new RiskFactor(
                    "VELOCITY_SURGE_10M",
                    20,
                    "Rapid Order Burst (10m)",
                    String.format("Customer placed %d orders in the past 10 minutes.", features.ordersInLast10Minutes()),
                    "MEDIUM",
                    1.0,
                    String.format("Count: %d orders in 10m (Threshold: 4)", features.ordersInLast10Minutes())
            ));
        }
    }

    private void evaluatePaymentFailureBurst(FraudFeatures features, List<RiskFactor> factors) {
        // >= 3 failed payments in last 15 minutes
        if (features.paymentFailuresLast15Minutes() >= 3) {
            factors.add(new RiskFactor(
                    "PAYMENT_FAILURE_BURST",
                    30,
                    "Repeated Payment Failures",
                    String.format("Detected %d failed payment attempts in the past 15 minutes.", features.paymentFailuresLast15Minutes()),
                    "HIGH",
                    1.0,
                    String.format("Failures: %d in 15m (Threshold: 3)", features.paymentFailuresLast15Minutes())
            ));
        }
    }

    private void evaluateNewAccountHighValue(FraudFeatures features, List<RiskFactor> factors) {
        if (features.accountAgeHours() != null && features.currentOrderAmount() != null) {
            if (features.accountAgeHours() < 2 && features.currentOrderAmount().compareTo(new BigDecimal("10000.00")) >= 0) {
                factors.add(new RiskFactor(
                        "NEW_ACCOUNT_HIGH_VALUE",
                        25,
                        "New Account High-Value Purchase",
                        String.format("Account created %d hours ago placed an order for ₹%s.",
                                features.accountAgeHours(), features.currentOrderAmount()),
                        "MEDIUM",
                        1.0,
                        String.format("Account age: %d hours | Amount: ₹%s (Thresholds: <2h, >=₹10,000)",
                                features.accountAgeHours(), features.currentOrderAmount())
                ));
            }
        }
    }

    private void evaluateGeolocationAnomaly(FraudFeatures features, List<RiskFactor> factors) {
        if (features.isGeoDataReliable() && features.hasImpossibleTravel()) {
            factors.add(new RiskFactor(
                    "GEOGRAPHIC_ANOMALY",
                    25,
                    "Impossible Travel Velocity",
                    String.format("Logins observed from %s and %s within %d minutes.",
                            features.previousLoginCountry(), features.lastLoginCountry(),
                            features.minutesBetweenCountryChange() != null ? features.minutesBetweenCountryChange() : 0),
                    "HIGH",
                    1.0,
                    String.format("Origin: %s | Destination: %s | Transit: %d min",
                            features.previousLoginCountry(), features.lastLoginCountry(),
                            features.minutesBetweenCountryChange() != null ? features.minutesBetweenCountryChange() : 0)
            ));
        }
    }

    private void evaluateFailedLoginBurst(FraudFeatures features, List<RiskFactor> factors) {
        if (features.failedLoginsLast24Hours() >= 5) {
            factors.add(new RiskFactor(
                    "SUSPICIOUS_LOGIN_BURST",
                    15,
                    "Multiple Failed Login Attempts",
                    String.format("Detected %d failed login attempts in the past 24 hours.", features.failedLoginsLast24Hours()),
                    "MEDIUM",
                    1.0,
                    String.format("Failed logins: %d in 24h (Threshold: 5)", features.failedLoginsLast24Hours())
            ));
        }
    }

    private void evaluateHighTotalAmount(FraudFeatures features, List<RiskFactor> factors) {
        if (features.isTrustedEstablishedCustomer()) {
            return;
        }
        if (features.currentOrderAmount() != null && features.currentOrderAmount().compareTo(new BigDecimal("50000.00")) >= 0) {
            factors.add(new RiskFactor(
                    "HIGH_TOTAL_AMOUNT",
                    20,
                    "High Total Order Amount",
                    String.format("Order total of ₹%s exceeds standard consumer transaction threshold.", features.currentOrderAmount()),
                    "MEDIUM",
                    1.0,
                    String.format("Amount: ₹%s (Threshold: >=₹50,000)", features.currentOrderAmount())
            ));
        }
    }

    private void evaluateGeographicIpBurst(FraudFeatures features, List<RiskFactor> factors) {
        if (features.distinctIpsLast2Hours() >= 3) {
            factors.add(new RiskFactor(
                    "GEOGRAPHIC_IP_BURST",
                    25,
                    "Rapid IP Address Dispersion",
                    String.format("Observed %d distinct IP addresses accessing this account within 2 hours.", features.distinctIpsLast2Hours()),
                    "HIGH",
                    1.0,
                    String.format("Distinct IPs in 2h: %d (Threshold: 3)", features.distinctIpsLast2Hours())
            ));
        }
    }

    private void evaluateSuspiciousEmailDomain(FraudFeatures features, List<RiskFactor> factors) {
        if (features.customerEmail() != null && features.customerEmail().contains("@")) {
            String domain = features.customerEmail().substring(features.customerEmail().indexOf('@') + 1).toLowerCase().trim();
            if (DISPOSABLE_EMAIL_DOMAINS.contains(domain)) {
                factors.add(new RiskFactor(
                        "SUSPICIOUS_EMAIL_DOMAIN",
                        15,
                        "Disposable Email Domain",
                        String.format("Customer email uses disposable or burner provider domain (@%s).", domain),
                        "MEDIUM",
                        1.0,
                        String.format("Domain: %s (Disposable provider detected)", domain)
                ));
            }
        }
    }

    private void evaluateFirstTimeHighValue(FraudFeatures features, List<RiskFactor> factors) {
        if (features.completedOrdersCount() == 0 && features.currentOrderAmount() != null
                && features.currentOrderAmount().compareTo(new BigDecimal("15000.00")) >= 0) {
            factors.add(new RiskFactor(
                    "FIRST_TIME_HIGH_VALUE",
                    20,
                    "First-Time High-Value Order",
                    String.format("First-time customer placing high-value transaction of ₹%s with zero completed order history.",
                            features.currentOrderAmount()),
                    "MEDIUM",
                    1.0,
                    String.format("Completed prior orders: 0 | Amount: ₹%s (Threshold: >=₹15,000)", features.currentOrderAmount())
            ));
        }
    }

    private void evaluateDisposableEmailCombo(FraudFeatures features, List<RiskFactor> factors) {
        if (features.customerEmail() == null || !features.customerEmail().contains("@")) {
            return;
        }
        String domain = features.customerEmail().substring(features.customerEmail().indexOf('@') + 1).toLowerCase().trim();
        if (!DISPOSABLE_EMAIL_DOMAINS.contains(domain)) {
            return;
        }
        boolean highValueOrNew = (features.currentOrderAmount() != null && features.currentOrderAmount().compareTo(new BigDecimal("10000.00")) >= 0)
                || (features.accountAgeHours() != null && features.accountAgeHours() < 48);
        if (highValueOrNew && features.completedOrdersCount() == 0) {
            factors.add(new RiskFactor(
                    "DISPOSABLE_EMAIL_HIGH_VALUE_COMBO",
                    20,
                    "Disposable Email + High-Value/New Account",
                    String.format("Disposable domain (@%s) combined with zero completed history and high-value or new-account checkout.", domain),
                    "HIGH",
                    1.0,
                    String.format("Domain: %s | Completed orders: %d | Amount: ₹%s", domain, features.completedOrdersCount(), features.currentOrderAmount())
            ));
        }
    }

    private void evaluateAccountTakeoverCombo(FraudFeatures features, List<RiskFactor> factors) {
        boolean networkAnomaly = features.distinctIpsLast2Hours() >= 3 || (features.isGeoDataReliable() && features.hasImpossibleTravel());
        if (networkAnomaly && features.failedLoginsLast24Hours() >= 3) {
            factors.add(new RiskFactor(
                    "ATO_IP_LOGIN_COMBO",
                    20,
                    "Account Takeover Signal Combination",
                    String.format("Rapid IP/geographic dispersion (%d IPs/2h) combined with %d failed logins in 24h.",
                            features.distinctIpsLast2Hours(), features.failedLoginsLast24Hours()),
                    "HIGH",
                    1.0,
                    String.format("IPs 2h: %d | Failed logins 24h: %d", features.distinctIpsLast2Hours(), features.failedLoginsLast24Hours())
            ));
        }
    }

    private void evaluateCoordinatedSharedIp(FraudFeatures features, List<RiskFactor> factors) {
        if (features.sharedIpAccountsCount() < 3) {
            return;
        }
        boolean coordinatedSignals = features.sharedIpNewAccountsCount() >= 2
                || features.paymentFailuresLast24Hours() >= 2
                || features.failedLoginsLast24Hours() >= 3
                || (features.accountAgeHours() != null && features.accountAgeHours() < 48
                    && features.currentOrderAmount() != null && features.currentOrderAmount().compareTo(new BigDecimal("2000.00")) >= 0);
        if (coordinatedSignals) {
            int pts = (features.sharedIpNewAccountsCount() >= 2 && features.currentOrderAmount() != null
                    && features.currentOrderAmount().compareTo(new BigDecimal("2500.00")) >= 0) ? 55 : 35;
            factors.add(new RiskFactor(
                    "COORDINATED_SHARED_IP",
                    pts,
                    "Coordinated Multi-Account Shared IP",
                    String.format("%d distinct accounts (including %d new accounts) share the login IP within 7 days.",
                            features.sharedIpAccountsCount(), features.sharedIpNewAccountsCount()),
                    "HIGH",
                    1.0,
                    String.format("Shared IP accounts: %d | New accounts (<72h): %d",
                            features.sharedIpAccountsCount(), features.sharedIpNewAccountsCount())
            ));
        }
    }

    private void evaluateSharedDeviceRing(FraudFeatures features, List<RiskFactor> factors) {
        // UserLoginEvent stores coarse (deviceType, operatingSystem, browser) rather than a unique
        // hardware fingerprint: unrelated shoppers on a common browser match. Require new-account
        // concentration, non-established customer context, and a second signal linking the accounts.
        if (features.isTrustedEstablishedCustomer() || features.sharedDeviceAccountsCount() < 2) {
            return;
        }
        boolean customerIsNewOrFailing = (features.accountAgeHours() != null && features.accountAgeHours() < 72)
                || features.paymentFailuresLast24Hours() >= 1;
        boolean corroborated = features.sharedIpAccountsCount() >= 2
                || features.paymentFailuresLast24Hours() >= 1;
        boolean ringSignals = customerIsNewOrFailing
                && corroborated
                && features.sharedDeviceNewAccountsCount() >= 2
                && features.currentOrderAmount() != null
                && features.currentOrderAmount().compareTo(new BigDecimal("2000.00")) >= 0;
        if (ringSignals) {
            factors.add(new RiskFactor(
                    "SHARED_DEVICE_RING",
                    55,
                    "Shared Device Multi-Account Ring",
                    String.format("%d distinct accounts (%d new) share the same device signature within 7 days.",
                            features.sharedDeviceAccountsCount(), features.sharedDeviceNewAccountsCount()),
                    "HIGH",
                    1.0,
                    String.format("Shared device accounts: %d | New accounts (<72h): %d",
                            features.sharedDeviceAccountsCount(), features.sharedDeviceNewAccountsCount())
            ));
        }
    }

    private void evaluateBuyerSellerSharedInfrastructure(FraudFeatures features, List<RiskFactor> factors) {
        if (features.buyerSellerSharedIp()) {
            factors.add(new RiskFactor(
                    "BUYER_SELLER_SHARED_INFRASTRUCTURE",
                    55,
                    "Buyer-Seller Shared Network Infrastructure",
                    String.format("Buyer and primary seller #%s share a non-localhost login IP within 7 days.",
                            features.primarySellerId()),
                    "HIGH",
                    1.0,
                    String.format("Seller ID: %s | Shared IP detected", features.primarySellerId())
            ));
        }
    }

    private void evaluateSellerCoordinatedNewBuyers(FraudFeatures features, List<RiskFactor> factors) {
        if (features.sellerNewBuyersLast24Hours() >= 3) {
            // A matching browser signature is not evidence here: most unrelated shoppers share one.
            boolean corroborated = features.sellerPaymentFailuresLast24Hours() >= 2
                    || features.buyerSellerSharedIp()
                    || features.sharedIpAccountsCount() >= 2
                    || features.paymentFailuresLast24Hours() >= 1;
            int pts = corroborated ? 50 : 20;
            String severity = corroborated ? "HIGH" : "LOW";
            factors.add(new RiskFactor(
                    "SELLER_COORDINATED_NEW_BUYERS",
                    pts,
                    corroborated ? "Seller Targeted by Coordinated New Accounts" : "Seller New-Buyer Volume Notice",
                    String.format("Seller #%s received orders from %d distinct newly created buyer accounts within 24h (corroborated=%s).",
                            features.primarySellerId(), features.sellerNewBuyersLast24Hours(), corroborated),
                    severity,
                    1.0,
                    String.format("Seller ID: %s | New buyers 24h: %d | Seller failures 24h: %d",
                            features.primarySellerId(), features.sellerNewBuyersLast24Hours(), features.sellerPaymentFailuresLast24Hours())
            ));
        } else if (features.sellerNewBuyersLast24Hours() >= 2 && features.sellerPaymentFailuresLast24Hours() >= 2) {
            factors.add(new RiskFactor(
                    "SELLER_COORDINATED_NEW_BUYERS",
                    30,
                    "Seller New-Buyer + Payment Failure Pattern",
                    String.format("Seller #%s has %d new buyers and %d failed payments in 24h.",
                            features.primarySellerId(), features.sellerNewBuyersLast24Hours(), features.sellerPaymentFailuresLast24Hours()),
                    "MEDIUM",
                    1.0,
                    String.format("Seller ID: %s | New buyers: %d | Failures: %d",
                            features.primarySellerId(), features.sellerNewBuyersLast24Hours(), features.sellerPaymentFailuresLast24Hours())
            ));
        }
    }

    private void evaluateSellerPaymentFailureSurge(FraudFeatures features, List<RiskFactor> factors) {
        if (features.sellerPaymentFailuresLast24Hours() >= 4) {
            factors.add(new RiskFactor(
                    "SELLER_PAYMENT_FAILURE_SURGE",
                    30,
                    "Seller Payment Failure Surge",
                    String.format("Seller #%s experienced %d failed payment attempts across orders in 24h.",
                            features.primarySellerId(), features.sellerPaymentFailuresLast24Hours()),
                    "HIGH",
                    1.0,
                    String.format("Seller ID: %s | Failed payments 24h: %d", features.primarySellerId(), features.sellerPaymentFailuresLast24Hours())
            ));
        }
    }
}
