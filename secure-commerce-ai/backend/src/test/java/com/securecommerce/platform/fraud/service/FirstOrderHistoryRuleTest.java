package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.cart.repository.CartRepository;
import com.securecommerce.platform.event.repository.UserEventRepository;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.RiskFactor;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** A tiny order that was never delivered must not hide a first high-value purchase. */
class FirstOrderHistoryRuleTest {

    private final OrderRepository orders = mock(OrderRepository.class);
    private final FraudFeatureExtractor extractor = new FraudFeatureExtractor(
            orders, mock(PaymentRepository.class), mock(UserEventRepository.class),
            mock(UserLoginEventRepository.class), mock(CartRepository.class), mock(UserRepository.class));
    private final FraudRuleEngine rules = new FraudRuleEngine(extractor);

    @ParameterizedTest
    @EnumSource(value = OrderStatus.class, names = "DELIVERED", mode = EnumSource.Mode.EXCLUDE)
    void undeliveredOrderIsNotCompletedHistory(OrderStatus status) {
        assertThat(codesAfterPriorOrder(status)).contains("FIRST_TIME_HIGH_VALUE", "DISPOSABLE_EMAIL_HIGH_VALUE_COMBO");
    }

    @Test
    void deliveredOrderIsCompletedHistory() {
        assertThat(codesAfterPriorOrder(OrderStatus.DELIVERED))
                .doesNotContain("FIRST_TIME_HIGH_VALUE", "DISPOSABLE_EMAIL_HIGH_VALUE_COMBO");
    }

    private List<String> codesAfterPriorOrder(OrderStatus status) {
        User buyer = User.builder().id(1L).email("buyer@mailinator.com").build();
        Order prior = Order.builder().id(9L).status(status).totalAmount(BigDecimal.ONE).build();
        Order current = Order.builder().id(10L).status(OrderStatus.CONFIRMED).totalAmount(new BigDecimal("64995")).build();
        when(orders.findByCustomerIdOrderByCreatedAtDesc(1L)).thenReturn(List.of(current, prior));
        return rules.evaluateRules(current, buyer).stream().map(RiskFactor::code).toList();
    }
}
