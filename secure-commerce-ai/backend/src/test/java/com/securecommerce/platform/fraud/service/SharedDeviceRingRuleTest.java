package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.RiskFactor;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A login records only device type, operating system and browser, so unrelated shoppers share a
 * signature. Matching signatures are evidence of a ring only together with a second signal.
 */
class SharedDeviceRingRuleTest {

    private final FraudRuleEngine engine = new FraudRuleEngine(null);

    @Test
    @DisplayName("New customer using a common browser is not a device ring")
    void commonBrowserAloneIsNotARing() {
        assertThat(codes(features(1, 0))).doesNotContain("SHARED_DEVICE_RING");
    }

    @Test
    @DisplayName("Same signature from the same IP address is a device ring")
    void sharedIpCorroboratesRing() {
        assertThat(codes(features(2, 0))).contains("SHARED_DEVICE_RING");
    }

    @Test
    @DisplayName("Same signature with a recent failed payment is a device ring")
    void failedPaymentCorroboratesRing() {
        assertThat(codes(features(1, 1))).contains("SHARED_DEVICE_RING");
    }

    @Test
    @DisplayName("Several new buyers on a common browser are not a coordinated attack on the seller")
    void commonBrowserDoesNotMakeNewBuyersCoordinated() {
        assertThat(sellerSurgePoints(features(1, 0, 4))).isEqualTo(20);
    }

    @Test
    @DisplayName("Several new buyers from the same IP address are a coordinated attack on the seller")
    void sharedIpMakesNewBuyersCoordinated() {
        assertThat(sellerSurgePoints(features(2, 0, 4))).isEqualTo(50);
    }

    private int sellerSurgePoints(FraudFeatures features) {
        return engine.evaluateRules(features).stream()
                .filter(f -> f.code().equals("SELLER_COORDINATED_NEW_BUYERS"))
                .mapToInt(RiskFactor::points).sum();
    }

    private List<String> codes(FraudFeatures features) {
        return engine.evaluateRules(features).stream().map(RiskFactor::code).toList();
    }

    /** One-day-old customer ordering for 2,500 while 5 other new accounts use the same kind of browser. */
    private FraudFeatures features(long accountsOnSameIp, long paymentFailures24h) {
        return features(accountsOnSameIp, paymentFailures24h, 1);
    }

    private FraudFeatures features(long accountsOnSameIp, long paymentFailures24h, int sellerNewBuyers24h) {
        return new FraudFeatures(
                1L, "new.customer@gmail.com", 24L, 1, BigDecimal.ZERO, null, 0, 0, null, 1, 1, 1, 0, 0,
                10L, new BigDecimal("2500.00"), 1, 1, null, null, false,
                1, 1, 0, false, null, null, null, false,
                0, paymentFailures24h, paymentFailures24h, paymentFailures24h, null,
                accountsOnSameIp, 1, 6, 6, 2L, sellerNewBuyers24h, 0, false);
    }
}
