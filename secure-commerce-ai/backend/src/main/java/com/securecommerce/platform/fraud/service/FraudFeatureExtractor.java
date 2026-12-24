package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.cart.repository.CartRepository;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserEventRepository;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.payment.entity.PaymentStatus;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * FraudFeatureExtractor — Extracts multi-dimensional signals across customer history,
 * transaction structure, device/network footprints, and payment attempts.
 *
 * Missing telemetry is marked as unavailable, never penalized.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FraudFeatureExtractor {

    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final UserEventRepository userEventRepository;
    private final UserLoginEventRepository userLoginEventRepository;
    private final CartRepository cartRepository;
    private final UserRepository userRepository;

    public FraudFeatures extractFeatures(Order order, User customer) {
        if (customer == null) {
            return emptyFeatures(order != null ? order.getId() : null);
        }

        Instant now = Instant.now();

        // -------------------------------------------------------------
        // A. Customer Behavior & Order History Baseline
        // -------------------------------------------------------------
        Long customerId = customer.getId();
        Long accountAgeHours = customer.getCreatedAt() != null
                ? Duration.between(customer.getCreatedAt(), now).toHours()
                : null;

        List<Order> priorOrders = orderRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
        List<Order> validPriorOrders = priorOrders.stream()
                .filter(o -> !o.getId().equals(order != null ? order.getId() : null))
                .filter(o -> o.getStatus() != OrderStatus.CANCELLED)
                .toList();

        int historicalSampleSize = validPriorOrders.size();
        long totalOrdersCount = priorOrders.size();

        BigDecimal historicalTotalSpend = BigDecimal.ZERO;
        for (Order o : validPriorOrders) {
            if (o.getTotalAmount() != null) {
                historicalTotalSpend = historicalTotalSpend.add(o.getTotalAmount());
            }
        }

        BigDecimal averageOrderValue = null;
        Double historicalStdDev = null;
        boolean hasSufficientBaseline = false;

        if (historicalSampleSize > 0) {
            averageOrderValue = historicalTotalSpend.divide(BigDecimal.valueOf(historicalSampleSize), 2, RoundingMode.HALF_UP);

            if (historicalSampleSize >= 3) {
                double meanDouble = averageOrderValue.doubleValue();
                double sumSquaredDiff = 0.0;
                for (Order o : validPriorOrders) {
                    if (o.getTotalAmount() != null) {
                        double diff = o.getTotalAmount().doubleValue() - meanDouble;
                        sumSquaredDiff += (diff * diff);
                    }
                }
                double variance = sumSquaredDiff / (historicalSampleSize - 1);
                historicalStdDev = Math.sqrt(variance);
                hasSufficientBaseline = historicalStdDev > 0.001;
            }
        }

        // Recent Order Counts
        Instant tenMinutesAgo = now.minus(10, ChronoUnit.MINUTES);
        Instant sixtyMinutesAgo = now.minus(60, ChronoUnit.MINUTES);
        Instant twentyFourHoursAgo = now.minus(24, ChronoUnit.HOURS);

        long ordersInLast10Minutes = orderRepository.countByCustomerIdAndCreatedAtAfter(customerId, tenMinutesAgo);
        long ordersInLast60Minutes = orderRepository.countByCustomerIdAndCreatedAtAfter(customerId, sixtyMinutesAgo);
        long ordersInLast24Hours = orderRepository.countByCustomerIdAndCreatedAtAfter(customerId, twentyFourHoursAgo);

        // Cart & Browsing Activity
        long cartItemCount = 0;
        try {
            cartItemCount = cartRepository.findByUserId(customerId)
                    .map(c -> c.getItems() != null ? (long) c.getItems().size() : 0L)
                    .orElse(0L);
        } catch (Exception e) {
            log.debug("Cart count lookup skipped: {}", e.getMessage());
        }

        long recentProductViewsCount = 0;
        try {
            List<String> views = userEventRepository.findRecentProductViewIdsByUserId(customerId, PageRequest.of(0, 20));
            recentProductViewsCount = views != null ? views.size() : 0;
        } catch (Exception e) {
            log.debug("User views lookup skipped: {}", e.getMessage());
        }

        // -------------------------------------------------------------
        // B. Current Transaction Behavior
        // -------------------------------------------------------------
        Long orderId = order != null ? order.getId() : null;
        BigDecimal currentOrderAmount = order != null ? order.getTotalAmount() : BigDecimal.ZERO;

        int totalItemCount = 0;
        int maxSingleItemQuantity = 0;
        if (order != null && order.getItems() != null) {
            for (OrderItem item : order.getItems()) {
                int q = item.getQuantity();
                totalItemCount += q;
                if (q > maxSingleItemQuantity) {
                    maxSingleItemQuantity = q;
                }
            }
        }

        Double amountDeviationRatio = null;
        Double amountZScore = null;

        if (currentOrderAmount != null && averageOrderValue != null && averageOrderValue.compareTo(BigDecimal.ZERO) > 0) {
            amountDeviationRatio = currentOrderAmount.divide(averageOrderValue, 2, RoundingMode.HALF_UP).doubleValue();

            if (hasSufficientBaseline && historicalStdDev != null && historicalStdDev > 0.001) {
                double diff = currentOrderAmount.doubleValue() - averageOrderValue.doubleValue();
                amountZScore = Math.round((diff / historicalStdDev) * 100.0) / 100.0;
            }
        }

        // -------------------------------------------------------------
        // C. Device and Network Telemetry
        // -------------------------------------------------------------
        List<UserLoginEvent> recentLogins = Collections.emptyList();
        try {
            recentLogins = userLoginEventRepository.findRecentByEmailAndResult(
                    customer.getEmail(), "SUCCESS", PageRequest.of(0, 5)
            );
        } catch (Exception e) {
            log.debug("Login events lookup skipped: {}", e.getMessage());
        }

        long distinctIpsLast30Days = 0;
        long distinctIpsLast2Hours = 0;
        Set<String> uniqueIps = new HashSet<>();
        Set<String> uniqueIps2h = new HashSet<>();
        Instant twoHoursAgo = now.minus(2, ChronoUnit.HOURS);

        for (UserLoginEvent evt : recentLogins) {
            if (evt.getIpAddress() != null && !evt.getIpAddress().isBlank()) {
                String ip = evt.getIpAddress().trim();
                uniqueIps.add(ip);
                if (evt.getLoginTimestamp() != null && evt.getLoginTimestamp().isAfter(twoHoursAgo)) {
                    if (isPublicAddress(ip)) {
                        uniqueIps2h.add(ip);
                    }
                }
            }
        }
        distinctIpsLast30Days = uniqueIps.size();
        distinctIpsLast2Hours = uniqueIps2h.size();

        long failedLoginsLast24Hours = 0;
        try {
            failedLoginsLast24Hours = userLoginEventRepository.countFailedAttemptsSince(customer.getEmail(), twentyFourHoursAgo);
        } catch (Exception e) {
            log.debug("Failed login count skipped: {}", e.getMessage());
        }

        boolean hasImpossibleTravel = false;
        String lastLoginCountry = null;
        String previousLoginCountry = null;
        Long minutesBetweenCountryChange = null;
        boolean isGeoDataReliable = false;

        if (recentLogins.size() >= 2) {
            UserLoginEvent latest = recentLogins.get(0);
            UserLoginEvent previous = recentLogins.get(1);

            String c1 = latest.getCountry();
            String c2 = previous.getCountry();

            if (isValidCountry(c1) && isValidCountry(c2)) {
                isGeoDataReliable = true;
                lastLoginCountry = c1;
                previousLoginCountry = c2;
                if (!c1.equalsIgnoreCase(c2)) {
                    if (previous.getLoginTimestamp() != null && latest.getLoginTimestamp() != null) {
                        minutesBetweenCountryChange = Duration.between(previous.getLoginTimestamp(), latest.getLoginTimestamp()).abs().toMinutes();
                        if (minutesBetweenCountryChange <= 120) {
                            hasImpossibleTravel = true;
                        }
                    }
                }
            }
        }

        // -------------------------------------------------------------
        // D. Payment Behavior
        // -------------------------------------------------------------
        long paymentFailuresLast15Minutes = 0;
        long paymentFailuresLast24Hours = 0;
        long lifetimePaymentsCount = 0;
        long lifetimePaymentFailuresCount = 0;
        Double paymentFailureRate = null;

        try {
            Instant fifteenMinutesAgo = now.minus(15, ChronoUnit.MINUTES);
            paymentFailuresLast15Minutes = paymentRepository.countByCustomerIdAndPaymentStatusAndCreatedAtAfter(
                    customerId, PaymentStatus.FAILED, fifteenMinutesAgo
            );
            paymentFailuresLast24Hours = paymentRepository.countByCustomerIdAndPaymentStatusAndCreatedAtAfter(
                    customerId, PaymentStatus.FAILED, twentyFourHoursAgo
            );

            List<com.securecommerce.platform.payment.entity.Payment> allPayments = paymentRepository.findByCustomerIdOrderByCreatedAtDesc(customerId);
            lifetimePaymentsCount = allPayments.size();
            lifetimePaymentFailuresCount = allPayments.stream()
                    .filter(p -> p.getPaymentStatus() == PaymentStatus.FAILED)
                    .count();

            if (lifetimePaymentsCount > 0) {
                paymentFailureRate = Math.round(((double) lifetimePaymentFailuresCount / lifetimePaymentsCount) * 100.0) / 100.0;
            }
        } catch (Exception e) {
            log.debug("Payment metrics lookup skipped: {}", e.getMessage());
        }

        // -------------------------------------------------------------
        // E. Cross-Account Network & Seller Risk Telemetry
        // -------------------------------------------------------------
        long sharedIpAccountsCount = 0;
        long sharedIpNewAccountsCount = 0;
        long sharedDeviceAccountsCount = 0;
        long sharedDeviceNewAccountsCount = 0;
        Long primarySellerId = null;
        String primarySellerEmail = null;
        long sellerNewBuyersLast24Hours = 0;
        long sellerPaymentFailuresLast24Hours = 0;
        boolean buyerSellerSharedIp = false;

        if (order != null) {
            try {
                if (order.getItems() != null && !order.getItems().isEmpty()) {
                    User seller = order.getItems().get(0).getSeller();
                    if (seller != null) {
                        primarySellerId = seller.getId();
                        primarySellerEmail = seller.getEmail();
                    }
                }
            } catch (Exception e) {
                log.debug("Primary seller lookup skipped on detached order: {}", e.getMessage());
            }
        }

        Instant sevenDaysAgo = now.minus(7, ChronoUnit.DAYS);
        Instant newAccountCutoff = now.minus(72, ChronoUnit.HOURS);

        if (!recentLogins.isEmpty()) {
            UserLoginEvent latestLogin = recentLogins.get(0);
            String latestIp = latestLogin.getIpAddress();
            if (latestIp != null && !latestIp.isBlank() && isPublicAddress(latestIp.trim())) {
                try {
                    List<String> ipEmails = userLoginEventRepository.findRecentDistinctEmailsByIpSince(latestIp.trim(), sevenDaysAgo);
                    sharedIpAccountsCount = ipEmails.size();
                    for (String email : ipEmails) {
                        if (primarySellerEmail != null && email.equalsIgnoreCase(primarySellerEmail)) {
                            buyerSellerSharedIp = true;
                        }
                        if (isRecentlyCreatedUser(email, newAccountCutoff)) {
                            sharedIpNewAccountsCount++;
                        }
                    }
                } catch (Exception e) {
                    log.debug("Shared IP lookup skipped: {}", e.getMessage());
                }
            }

            if (isNonBlank(latestLogin.getDeviceType()) && isNonBlank(latestLogin.getOperatingSystem()) && isNonBlank(latestLogin.getBrowser())) {
                try {
                    List<String> deviceEmails = userLoginEventRepository.findRecentDistinctEmailsByDeviceSignatureSince(
                            latestLogin.getDeviceType().trim(),
                            latestLogin.getOperatingSystem().trim(),
                            latestLogin.getBrowser().trim(),
                            sevenDaysAgo
                    );
                    sharedDeviceAccountsCount = deviceEmails.size();
                    for (String email : deviceEmails) {
                        if (isRecentlyCreatedUser(email, newAccountCutoff)) {
                            sharedDeviceNewAccountsCount++;
                        }
                    }
                } catch (Exception e) {
                    log.debug("Shared device lookup skipped: {}", e.getMessage());
                }
            }
        }

        if (primarySellerId != null) {
            try {
                List<Order> sellerOrders = orderRepository.findOrdersForSeller(primarySellerId);
                Set<Long> newBuyerIds = new HashSet<>();
                for (Order so : sellerOrders) {
                    if (so.getCreatedAt() != null && so.getCreatedAt().isAfter(twentyFourHoursAgo) && so.getCustomer() != null) {
                        User buyer = so.getCustomer();
                        if (buyer.getCreatedAt() != null && buyer.getCreatedAt().isAfter(newAccountCutoff)) {
                            newBuyerIds.add(buyer.getId());
                        }
                    }
                }
                sellerNewBuyersLast24Hours = newBuyerIds.size();
                sellerPaymentFailuresLast24Hours = paymentRepository.countSellerFailedPaymentsSince(primarySellerId, twentyFourHoursAgo);
            } catch (Exception e) {
                log.debug("Seller risk telemetry lookup skipped: {}", e.getMessage());
            }
        }

        return new FraudFeatures(
                customerId,
                customer.getEmail(),
                accountAgeHours,
                totalOrdersCount,
                historicalTotalSpend,
                averageOrderValue,
                historicalSampleSize,
                historicalStdDev,
                ordersInLast60Minutes,
                ordersInLast10Minutes,
                ordersInLast24Hours,
                cartItemCount,
                recentProductViewsCount,

                orderId,
                currentOrderAmount,
                totalItemCount,
                maxSingleItemQuantity,
                amountDeviationRatio,
                amountZScore,
                hasSufficientBaseline,

                distinctIpsLast30Days,
                distinctIpsLast2Hours,
                failedLoginsLast24Hours,
                hasImpossibleTravel,
                lastLoginCountry,
                previousLoginCountry,
                minutesBetweenCountryChange,
                isGeoDataReliable,

                paymentFailuresLast15Minutes,
                paymentFailuresLast24Hours,
                lifetimePaymentsCount,
                lifetimePaymentFailuresCount,
                paymentFailureRate,

                sharedIpAccountsCount,
                sharedIpNewAccountsCount,
                sharedDeviceAccountsCount,
                sharedDeviceNewAccountsCount,
                primarySellerId,
                sellerNewBuyersLast24Hours,
                sellerPaymentFailuresLast24Hours,
                buyerSellerSharedIp
        );
    }

    private static final Pattern INTERNAL_ADDRESS = Pattern.compile(
            "localhost|::1|0:0:0:0:0:0:0:1|f[cd][0-9a-f]{2}:.*|fe[89ab][0-9a-f]:.*"
                    + "|(127|10)\\..*|192\\.168\\..*|169\\.254\\..*|172\\.(1[6-9]|2\\d|3[01])\\..*"
                    + "|100\\.(6[4-9]|[7-9]\\d|1[01]\\d|12[0-7])\\..*",
            Pattern.CASE_INSENSITIVE);

    /**
     * Behind a hosting proxy whose forwarded headers are not trusted, every login carries the proxy's
     * internal address. Such an address links no accounts, so it is never fraud evidence.
     */
    private static boolean isPublicAddress(String ip) {
        return !INTERNAL_ADDRESS.matcher(ip).matches();
    }

    private boolean isRecentlyCreatedUser(String email, Instant cutoff) {
        if (email == null || email.isBlank()) return false;
        return userRepository.findByEmail(email)
                .map(u -> u.getCreatedAt() != null && u.getCreatedAt().isAfter(cutoff))
                .orElse(false);
    }

    private boolean isNonBlank(String value) {
        return value != null && !value.isBlank();
    }

    private boolean isValidCountry(String country) {
        if (country == null || country.isBlank()) return false;
        String normalized = country.trim().toUpperCase();
        return !normalized.equals("UNKNOWN") &&
               !normalized.equals("LOCALHOST") &&
               !normalized.equals("N/A") &&
               !normalized.equals("127.0.0.1");
    }

    private FraudFeatures emptyFeatures(Long orderId) {
        return new FraudFeatures(
                null, null, null, 0, BigDecimal.ZERO, null, 0, null,
                0, 0, 0, 0, 0,
                orderId, BigDecimal.ZERO, 0, 0, null, null, false,
                0, 0, 0, false, null, null, null, false,
                0, 0, 0, 0, null
        );
    }
}
