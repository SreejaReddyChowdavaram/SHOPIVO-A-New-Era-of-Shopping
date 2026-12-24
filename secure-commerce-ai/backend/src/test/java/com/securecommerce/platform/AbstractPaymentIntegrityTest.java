package com.securecommerce.platform;

import com.securecommerce.platform.address.entity.Address;
import com.securecommerce.platform.address.repository.AddressRepository;
import com.securecommerce.platform.cart.dto.CartItemRequest;
import com.securecommerce.platform.cart.service.CartService;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.notification.service.NotificationService;
import com.securecommerce.platform.order.dto.OrderRequest;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.order.service.OrderService;
import com.securecommerce.platform.payment.dto.CreateGatewayOrderRequest;
import com.securecommerce.platform.payment.dto.VerifyPaymentRequest;
import com.securecommerce.platform.payment.entity.Payment;
import com.securecommerce.platform.payment.entity.PaymentStatus;
import com.securecommerce.platform.payment.gateway.GatewayPaymentDetails;
import com.securecommerce.platform.payment.gateway.MockPaymentGatewayService;
import com.securecommerce.platform.payment.gateway.RazorpayPaymentGatewayService;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.payment.scheduler.PaymentExpiryScheduler;
import com.securecommerce.platform.payment.service.PaymentService;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.server.ResponseStatusException;

import java.lang.reflect.Proxy;
import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.securecommerce.platform.AbstractPasswordResetSecurityTest.inParallel;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Payment-to-order integrity with the mock gateway only. Not @Transactional: every assertion reads
 * committed rows, and the concurrency cases need independent transactions.
 */
abstract class AbstractPaymentIntegrityTest {

    private static final long PAISE = 299900L;

    @Autowired private MockPaymentGatewayService gateway;
    @Autowired private PaymentService payments;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private OrderService orders;
    @Autowired private CartService carts;
    @Autowired private UserRepository users;
    @Autowired private CategoryRepository categories;
    @Autowired private ProductRepository products;
    @Autowired private AddressRepository addresses;
    @Autowired private JdbcTemplate jdbc;
    @Autowired private PlatformTransactionManager transactions;
    @Autowired private OrderRepository orderRepository;
    @Autowired private NotificationService notifications;

    private Product product;

    @BeforeEach
    void catalogue() {
        gateway.clearMockData();
        String id = UUID.randomUUID().toString();
        Category category = categories.save(Category.builder().name("Cat " + id).slug("cat-" + id).build());
        product = products.save(Product.builder().seller(user(User.Role.SELLER)).category(category)
                .name("Synthetic").slug("prod-" + id).description("Synthetic").price(new BigDecimal("2999.00"))
                .stockQuantity(100).status(Product.Status.APPROVED).build());
    }

    // ── one payment, one order ──────────────────────────────────────────────

    @Test
    void validPaymentConfirmsItsOwnOrder() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);

        verify(a, pay);

        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
        assertThat(paymentRows(a)).singleElement().satisfies(row -> {
            assertThat(row.get("payment_status")).isEqualTo("SUCCESS");
            assertThat(row.get("provider_payment_id")).isEqualTo(pay);
        });
    }

    @Test
    void paymentForOneOrderCannotConfirmAnother() {
        User customer = user(User.Role.CUSTOMER);
        Checkout first = checkout(customer);
        Checkout second = checkout(customer);
        String pay = captured(first);
        verify(first, pay);

        // Genuine signature for the first gateway order, replayed against the second order.
        assertRejected(() -> verify(customer, second.orderId, first.gatewayOrderId, pay));

        assertUnconfirmed(second);
        assertThat(paymentRows(first)).singleElement()
                .satisfies(row -> assertThat(row.get("payment_status")).isEqualTo("SUCCESS"));
    }

    @Test
    void unusedPaymentForOneOrderCannotConfirmAnother() {
        User customer = user(User.Role.CUSTOMER);
        Checkout first = checkout(customer);
        Checkout second = checkout(customer);
        String pay = captured(first);

        assertRejected(() -> verify(customer, second.orderId, first.gatewayOrderId, pay));

        assertUnconfirmed(first);
        assertUnconfirmed(second);
        verify(first, pay);
        assertThat(orderStatus(first)).isEqualTo("CONFIRMED");
    }

    @Test
    void consumedPaymentIdIsRejectedEvenWithASignatureForTheSecondGatewayOrder() {
        User customer = user(User.Role.CUSTOMER);
        Checkout first = checkout(customer);
        Checkout second = checkout(customer);
        String pay = captured(first);
        verify(first, pay);
        report(pay, null, null, "INR", "captured"); // a gateway that does not state the order

        assertRejected(() -> verify(second, pay));

        assertUnconfirmed(second);
    }

    @Test
    void anotherCustomersPaymentCannotBeUsed() {
        Checkout victim = checkout(user(User.Role.CUSTOMER));
        Checkout attacker = checkout(user(User.Role.CUSTOMER));
        String pay = captured(victim);

        assertRejected(() -> verify(attacker.customer, attacker.orderId, victim.gatewayOrderId, pay));
        assertRejected(() -> verify(attacker.customer, victim.orderId, victim.gatewayOrderId, pay));

        assertUnconfirmed(attacker);
        assertUnconfirmed(victim);
    }

    @Test
    void unknownGatewayOrderIsRejectedAndCreatesNoPayment() {
        Checkout a = checkout(user(User.Role.CUSTOMER));

        assertRejected(() -> verify(a.customer, a.orderId, "order_never_issued", "pay_" + UUID.randomUUID()));

        assertUnconfirmed(a);
        assertThat(paymentRows(a)).hasSize(1);
    }

    // ── amount, currency, gateway order, status ─────────────────────────────

    @Test
    void differentAmountIsRejected() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = report(newPaymentId(), a.gatewayOrderId, 100L, "INR", "captured");
        assertRejected(() -> verify(a, pay));
        assertUnconfirmed(a);
    }

    @Test
    void differentCurrencyIsRejected() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = report(newPaymentId(), a.gatewayOrderId, PAISE, "USD", "captured");
        assertRejected(() -> verify(a, pay));
        assertUnconfirmed(a);
    }

    @Test
    void paymentTheGatewayAttributesToAnotherOrderIsRejected() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = report(newPaymentId(), "order_someone_elses", PAISE, "INR", "captured");
        assertRejected(() -> verify(a, pay));
        assertUnconfirmed(a);
    }

    @Test
    void badSignatureLeavesTheOrderUnconfirmedAndPayable() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);
        assertRejected(() -> payments.verifyGatewayPayment(a.customer.getId(),
                new VerifyPaymentRequest(a.orderId, a.gatewayOrderId, pay, "invalid_signature")));
        assertUnconfirmed(a);
        verify(a, pay);
        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
    }

    // ── failed payments ─────────────────────────────────────────────────────

    @Test
    void failedPaymentCannotBeConfirmedAfterwards() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);
        webhook("payment.failed", newEventId(), a.gatewayOrderId, pay, PAISE, "INR");
        assertThat(paymentRows(a).get(0).get("payment_status")).isEqualTo("FAILED");

        assertRejected(() -> verify(a, pay));

        assertUnconfirmed(a);
        assertThat(paymentRows(a).get(0).get("payment_status")).isEqualTo("FAILED");
    }

    @Test
    void secondAttemptOnTheSameGatewayOrderStillWorksWhenTheGatewayAttestsIt() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        webhook("payment.failed", newEventId(), a.gatewayOrderId, newPaymentId(), PAISE, "INR");

        String unattested = report(newPaymentId(), null, null, "INR", "captured");
        assertRejected(() -> verify(a, unattested));
        assertUnconfirmed(a);

        verify(a, captured(a));
        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
    }

    @Test
    void refundedPaymentCannotBeConfirmedAgainByReplayingItsCallback() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);
        verify(a, pay);
        jdbc.update("UPDATE payments SET payment_status = 'REFUNDED' WHERE order_id = ?", a.orderId);

        assertRejected(() -> verify(a, pay));

        assertThat(paymentRows(a).get(0).get("payment_status")).isEqualTo("REFUNDED");
    }

    // ── duplicates and concurrency ──────────────────────────────────────────

    @Test
    void duplicateCallbackIsIdempotent() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);

        Long first = verify(a, pay);
        Long second = verify(a, pay);

        assertThat(second).isEqualTo(first);
        assertConfirmedExactlyOnce(a);
    }

    @Test
    void concurrentCallbacksConfirmOnce() throws Exception {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);

        List<Long> ids = inParallel(6, i -> () -> verify(a, pay));

        assertThat(ids).containsOnly(ids.get(0));
        assertConfirmedExactlyOnce(a);
    }

    @Test
    void concurrentUseOfOnePaymentIdForTwoOrdersConfirmsOnlyOne() throws Exception {
        User customer = user(User.Role.CUSTOMER);
        Checkout[] both = {checkout(customer), checkout(customer)};
        String pay = report(newPaymentId(), null, null, "INR", "captured");

        List<Boolean> accepted = inParallel(2, i -> () -> {
            try {
                verify(both[i], pay);
                return true;
            } catch (ResponseStatusException e) {
                return false;
            }
        });

        assertThat(accepted).containsExactlyInAnyOrder(true, false);
        assertThat(List.of(orderStatus(both[0]), orderStatus(both[1])))
                .containsExactlyInAnyOrder("CONFIRMED", "PENDING");
    }

    @Test
    void concurrentCallbackAndWebhookConfirmOnce() throws Exception {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);

        inParallel(2, i -> () -> {
            if (i == 0) verify(a, pay);
            else webhook("payment.captured", newEventId(), a.gatewayOrderId, pay, PAISE, "INR");
            return true;
        });

        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
        assertThat(paymentRows(a)).singleElement().satisfies(row -> {
            assertThat(row.get("payment_status")).isEqualTo("SUCCESS");
            assertThat(row.get("provider_payment_id")).isEqualTo(pay);
        });
    }

    @Test
    void staleReaderCannotOverwriteAConfirmedPayment() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);
        TransactionTemplate outer = new TransactionTemplate(transactions);
        TransactionTemplate inner = new TransactionTemplate(transactions);
        inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);

        assertThatThrownBy(() -> outer.executeWithoutResult(s -> {
            Payment stale = paymentRepository.findByProviderOrderId(a.gatewayOrderId).orElseThrow();
            inner.executeWithoutResult(t -> verify(a, pay));
            stale.setPaymentStatus(PaymentStatus.FAILED);
            paymentRepository.saveAndFlush(stale);
        })).isInstanceOf(OptimisticLockingFailureException.class);

        assertConfirmedExactlyOnce(a);
    }

    @Test
    void expirySweepCannotCancelAnOrderConfirmedMeanwhile() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        jdbc.update("UPDATE orders SET payment_expires_at = CURRENT_TIMESTAMP - INTERVAL '1' MINUTE WHERE id = ?", a.orderId);
        TransactionTemplate inner = new TransactionTemplate(transactions);
        inner.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        // The payment is captured after the sweep has read the order as PENDING and before it acts on it.
        OrderRepository captureAfterRead = (OrderRepository) Proxy.newProxyInstance(getClass().getClassLoader(),
                new Class<?>[]{OrderRepository.class}, (proxy, method, args) -> {
                    Object result = method.invoke(orderRepository, args);
                    if (method.getName().equals("findExpiredOrdersWithItems")) {
                        inner.executeWithoutResult(t ->
                                webhook("payment.captured", newEventId(), a.gatewayOrderId, captured(a), PAISE, "INR"));
                    }
                    return result;
                });
        PaymentExpiryScheduler sweep = new PaymentExpiryScheduler(
                captureAfterRead, products, paymentRepository, notifications);

        new TransactionTemplate(transactions).executeWithoutResult(t -> sweep.processExpiredOrders());

        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
        assertThat(paymentRows(a).get(0).get("payment_status")).isEqualTo("SUCCESS");
    }

    @Test
    void databaseFailureDuringConfirmationRollsEverythingBack() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);
        jdbc.execute("ALTER TABLE orders ADD CONSTRAINT synthetic_failure CHECK (id <> " + a.orderId + " OR status <> 'CONFIRMED')");
        try {
            assertThatThrownBy(() -> verify(a, pay)).isInstanceOf(DataIntegrityViolationException.class);
        } finally {
            jdbc.execute("ALTER TABLE orders DROP CONSTRAINT synthetic_failure");
        }

        assertUnconfirmed(a);
        assertThat(paymentRows(a).get(0).get("payment_status")).isEqualTo("INITIATED");
        assertThat(paymentRows(a).get(0).get("provider_payment_id")).isNull();
        verify(a, pay);
        assertConfirmedExactlyOnce(a);
    }

    // ── webhook events ──────────────────────────────────────────────────────

    @Test
    void replayedEventsDoNotConfirmAgain() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        String pay = captured(a);
        String event = newEventId();

        webhook("payment.captured", event, a.gatewayOrderId, pay, PAISE, "INR");
        webhook("payment.captured", event, a.gatewayOrderId, pay, PAISE, "INR");
        webhook("payment.captured", newEventId(), a.gatewayOrderId, pay, PAISE, "INR");

        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
        assertThat(paymentRows(a)).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM payment_webhook_events WHERE event_id = ?",
                Integer.class, event)).isEqualTo(1);
    }

    @Test
    void webhookWithWrongAmountOrCurrencyDoesNotConfirm() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        webhook("payment.captured", newEventId(), a.gatewayOrderId, newPaymentId(), 100L, "INR");
        assertUnconfirmed(a);
        String event = newEventId();
        webhook("payment.captured", event, a.gatewayOrderId, newPaymentId(), PAISE, "USD");
        assertUnconfirmed(a);
        assertThat(jdbc.queryForObject("SELECT processing_status FROM payment_webhook_events WHERE event_id = ?",
                String.class, event)).isEqualTo("FAILED");
    }

    @Test
    void webhookCannotReuseAPaymentIdForAnotherOrder() {
        User customer = user(User.Role.CUSTOMER);
        Checkout first = checkout(customer);
        Checkout second = checkout(customer);
        String pay = captured(first);
        verify(first, pay);

        webhook("payment.captured", newEventId(), second.gatewayOrderId, pay, PAISE, "INR");

        assertUnconfirmed(second);
    }

    @Test
    void qrCreditIsAcceptedOnlyWithAnUnusedPaymentId() {
        User customer = user(User.Role.CUSTOMER);
        Checkout paid = checkout(customer);
        String used = captured(paid);
        verify(paid, used);
        Checkout a = checkout(customer);
        payments.createQrPayment(customer.getId(), a.orderId);
        String qrId = jdbc.queryForObject("SELECT provider_order_id FROM payments WHERE order_id = ? AND gateway_method = 'upi_qr'",
                String.class, a.orderId);

        qrCredit(qrId, "");
        qrCredit(qrId, "\"id\":\"" + used + "\",");
        assertUnconfirmed(a);

        qrCredit(qrId, "\"id\":\"" + newPaymentId() + "\",");
        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
    }

    // ── schema ──────────────────────────────────────────────────────────────

    @Test
    void databaseRefusesASecondRowForAProviderIdentifier() {
        User customer = user(User.Role.CUSTOMER);
        Checkout first = checkout(customer);
        Checkout second = checkout(customer);
        String pay = captured(first);
        verify(first, pay);

        assertThatThrownBy(() -> jdbc.update("UPDATE payments SET provider_payment_id = ? WHERE order_id = ?",
                pay, second.orderId)).isInstanceOf(DataIntegrityViolationException.class);
        assertThatThrownBy(() -> jdbc.update("UPDATE payments SET provider_order_id = ? WHERE order_id = ?",
                first.gatewayOrderId, second.orderId)).isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void startingAQrSessionKeepsTheEarlierGatewayOrderPayable() {
        Checkout a = checkout(user(User.Role.CUSTOMER));
        payments.createQrPayment(a.customer.getId(), a.orderId);

        verify(a, captured(a));

        assertThat(orderStatus(a)).isEqualTo("CONFIRMED");
    }

    // ── helpers ─────────────────────────────────────────────────────────────

    private record Checkout(User customer, Long orderId, String gatewayOrderId) {}

    private User user(User.Role role) {
        return users.save(User.builder().email("pay-" + UUID.randomUUID() + "@payment.test").passwordHash("unusable")
                .firstName("Synthetic").lastName("User").role(role)
                .authProvider(User.AuthProvider.LOCAL).enabled(true).build());
    }

    private Checkout checkout(User customer) {
        Address address = addresses.save(Address.builder().user(customer).label("Home").fullName("Synthetic User")
                .phone("9876543210").line1("1 Test Street").city("Hyderabad").state("TS").postalCode("500034")
                .country("India").isDefault(true).build());
        carts.addItem(customer.getId(), new CartItemRequest(product.getId(), 1));
        Long orderId = orders.placeOrder(customer.getId(), new OrderRequest(address.getId(), null)).id();
        String gatewayOrder = payments.createGatewayOrder(customer.getId(), new CreateGatewayOrderRequest(orderId)).gatewayOrderId();
        return new Checkout(customer, orderId, gatewayOrder);
    }

    private static String newPaymentId() {
        return "pay_" + UUID.randomUUID();
    }

    private static String newEventId() {
        return "evt_" + UUID.randomUUID();
    }

    private String captured(Checkout c) {
        return report(newPaymentId(), c.gatewayOrderId, PAISE, "INR", "captured");
    }

    private String report(String paymentId, String gatewayOrder, Long paise, String currency, String status) {
        gateway.registerPaymentDetails(paymentId, GatewayPaymentDetails.builder().paymentId(paymentId)
                .orderId(gatewayOrder).amountInPaise(paise).currency(currency).status(status).method("upi").build());
        return paymentId;
    }

    private Long verify(Checkout c, String paymentId) {
        return verify(c.customer, c.orderId, c.gatewayOrderId, paymentId);
    }

    private Long verify(User customer, Long orderId, String gatewayOrder, String paymentId) {
        String signature = hmac(gatewayOrder + "|" + paymentId, MockPaymentGatewayService.TEST_SECRET);
        return payments.verifyGatewayPayment(customer.getId(),
                new VerifyPaymentRequest(orderId, gatewayOrder, paymentId, signature)).id();
    }

    private void webhook(String type, String eventId, String gatewayOrder, String paymentId, long paise, String currency) {
        String body = """
                {"event":"%s","payload":{"payment":{"entity":{"id":"%s","order_id":"%s","amount":%d,"currency":"%s","method":"upi"}}}}"""
                .formatted(type, paymentId, gatewayOrder, paise, currency);
        payments.processWebhook(body, hmac(body, MockPaymentGatewayService.TEST_WEBHOOK_SECRET), eventId);
    }

    private void qrCredit(String qrId, String paymentIdField) {
        String body = """
                {"event":"qr_code.credited","payload":{"qr_code":{"entity":{"id":"%s"}},"payment":{"entity":{%s"amount":%d,"currency":"INR"}}}}"""
                .formatted(qrId, paymentIdField, PAISE);
        payments.processWebhook(body, hmac(body, MockPaymentGatewayService.TEST_WEBHOOK_SECRET), newEventId());
    }

    private static String hmac(String content, String secret) {
        try {
            return RazorpayPaymentGatewayService.calculateHmacSha256(content, secret);
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    private static void assertRejected(org.assertj.core.api.ThrowableAssert.ThrowingCallable call) {
        assertThatThrownBy(call).isInstanceOfSatisfying(ResponseStatusException.class,
                e -> assertThat(e.getStatusCode().is4xxClientError()).isTrue());
    }

    private String orderStatus(Checkout c) {
        return jdbc.queryForObject("SELECT status FROM orders WHERE id = ?", String.class, c.orderId);
    }

    private List<Map<String, Object>> paymentRows(Checkout c) {
        return jdbc.queryForList("SELECT payment_status, provider_payment_id FROM payments WHERE order_id = ? ORDER BY id", c.orderId);
    }

    private void assertUnconfirmed(Checkout c) {
        assertThat(orderStatus(c)).isEqualTo("PENDING");
        assertThat(paymentRows(c)).noneMatch(row -> "SUCCESS".equals(row.get("payment_status")));
    }

    private void assertConfirmedExactlyOnce(Checkout c) {
        assertThat(orderStatus(c)).isEqualTo("CONFIRMED");
        assertThat(paymentRows(c)).singleElement()
                .satisfies(row -> assertThat(row.get("payment_status")).isEqualTo("SUCCESS"));
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM notifications WHERE customer_id = ? AND type = 'ORDER_CONFIRMED'",
                Integer.class, c.customer.getId())).isEqualTo(1);
    }
}
