package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.cart.repository.CartRepository;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserEventRepository;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Behind a hosting proxy every login can carry the proxy's own address, which links nobody. */
class InternalAddressFraudEvidenceTest {

    private final UserLoginEventRepository logins = mock(UserLoginEventRepository.class);
    private final FraudFeatureExtractor extractor = new FraudFeatureExtractor(
            mock(OrderRepository.class), mock(PaymentRepository.class), mock(UserEventRepository.class),
            logins, mock(CartRepository.class), mock(UserRepository.class));

    @ParameterizedTest
    @ValueSource(strings = {"10.201.4.7", "172.16.0.9", "172.31.255.1", "192.168.1.20", "169.254.3.4",
            "100.64.0.1", "127.0.0.1", "::1", "fd12:3456::1", "fe80::1",
            "172.68.10.20", "104.23.1.1", "2606:4700::1"})
    void internalAddressLinksNobody(String ip) {
        FraudFeatures f = featuresForLoginFrom(ip);
        assertThat(f.sharedIpAccountsCount()).isZero();
        assertThat(f.buyerSellerSharedIp()).isFalse();
        assertThat(f.distinctIpsLast2Hours()).isZero();
    }

    @ParameterizedTest
    @ValueSource(strings = {"49.37.10.5", "172.32.0.1", "104.28.0.1", "100.128.0.1", "2401:4900::1"})
    void publicAddressStillLinksAccounts(String ip) {
        FraudFeatures f = featuresForLoginFrom(ip);
        assertThat(f.sharedIpAccountsCount()).isEqualTo(3);
        assertThat(f.buyerSellerSharedIp()).isTrue();
        assertThat(f.distinctIpsLast2Hours()).isEqualTo(1);
    }

    private FraudFeatures featuresForLoginFrom(String ip) {
        User buyer = User.builder().id(1L).email("buyer@gmail.com").build();
        User seller = User.builder().id(2L).email("seller@shop.in").build();
        Order order = Order.builder().id(10L).totalAmount(new BigDecimal("900")).build();
        order.getItems().add(OrderItem.builder().seller(seller).quantity(1).build());
        when(logins.findRecentByEmailAndResult(eq("buyer@gmail.com"), anyString(), any()))
                .thenReturn(List.of(UserLoginEvent.builder().ipAddress(ip).loginTimestamp(Instant.now()).build()));
        when(logins.findRecentDistinctEmailsByIpSince(eq(ip), any()))
                .thenReturn(List.of("buyer@gmail.com", "seller@shop.in", "other@gmail.com"));
        return extractor.extractFeatures(order, buyer);
    }
}
