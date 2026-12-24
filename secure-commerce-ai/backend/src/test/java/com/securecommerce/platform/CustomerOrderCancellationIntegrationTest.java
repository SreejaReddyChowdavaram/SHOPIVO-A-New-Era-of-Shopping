package com.securecommerce.platform;

import com.securecommerce.platform.address.entity.Address;
import com.securecommerce.platform.address.repository.AddressRepository;
import com.securecommerce.platform.cart.dto.CartItemRequest;
import com.securecommerce.platform.cart.service.CartService;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.order.dto.OrderRequest;
import com.securecommerce.platform.order.dto.OrderResponse;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.order.service.OrderService;
import com.securecommerce.platform.payment.dto.CreateGatewayOrderRequest;
import com.securecommerce.platform.payment.dto.GatewayOrderDto;
import com.securecommerce.platform.payment.dto.VerifyPaymentRequest;
import com.securecommerce.platform.payment.entity.Payment;
import com.securecommerce.platform.payment.entity.PaymentStatus;
import com.securecommerce.platform.payment.gateway.MockPaymentGatewayService;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.payment.service.PaymentService;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.returns.dto.RejectReturnRequest;
import com.securecommerce.platform.returns.dto.ReturnResponse;
import com.securecommerce.platform.returns.entity.ReturnRequest;
import com.securecommerce.platform.returns.entity.ReturnStatus;
import com.securecommerce.platform.returns.repository.ReturnRequestRepository;
import com.securecommerce.platform.returns.service.ReturnService;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.HttpStatus;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.*;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * CustomerOrderCancellationIntegrationTest — Production-grade Verification of Customer Order Cancellation & Razorpay Refund.
 *
 * Verifies all 14 required scenarios:
 * 1. Customer successfully cancelling an eligible unpaid/COD order.
 * 2. Customer cancellation of a confirmed paid Razorpay order (enters CANCELLATION_REQUESTED; refund deferred until seller approval).
 * 2b. Seller approval of cancellation initiates refund and restores inventory.
 * 2c. Seller rejection of cancellation reverts order to CONFIRMED without refund or stock release.
 * 3. Unauthorized customer attempting to cancel another customer's order (403 Forbidden).
 * 4. Cancellation of a shipped order rejected (400 Bad Request).
 * 5. Cancellation of a delivered order rejected (400 Bad Request).
 * 6. Repeated cancellation requests rejected (idempotency guard).
 * 7. Concurrent cancellation requests serialized (concurrency lock).
 * 8. Inventory restoration exactly once.
 * 9. Refund initiation with authoritative amount and idempotency receipt after seller approval.
 * 10. Refund webhook success handling.
 * 11. Refund webhook failure handling.
 * 12. Razorpay timeout or network failure handled gracefully.
 * 13. Seller approval isolation (sellers cannot cancel entire customer orders).
 * 14. Correct customer order tracking status, timestamps, and reason.
 */
@SpringBootTest
@ActiveProfiles("test")
public class CustomerOrderCancellationIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private AddressRepository addressRepository;
    @Autowired private CartService cartService;
    @Autowired private OrderService orderService;
    @Autowired private PaymentService paymentService;
    @Autowired private ReturnService returnService;
    @Autowired private ReturnRequestRepository returnRequestRepository;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private MockPaymentGatewayService mockPaymentGatewayService;

    private User seller;
    private User customerA;
    private User customerB;
    private Category category;
    private Address customerAddress;

    @BeforeEach
    void setUp() {
        mockPaymentGatewayService.clearMockData();
        long nano = System.nanoTime();

        seller = userRepository.save(User.builder()
                .email("seller_canc_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .firstName("Smart")
                .lastName("Seller")
                .role(User.Role.SELLER)
                .enabled(true)
                .build());

        customerA = userRepository.save(User.builder()
                .email("cust_a_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .firstName("Customer")
                .lastName("Alpha")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        customerB = userRepository.save(User.builder()
                .email("cust_b_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .firstName("Customer")
                .lastName("Beta")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        category = categoryRepository.save(Category.builder()
                .name("Hobbies " + nano)
                .slug("hobbies-" + nano)
                .build());

        customerAddress = addressRepository.save(Address.builder()
                .user(customerA)
                .label("Home")
                .fullName("Customer Alpha")
                .phone("9876543210")
                .line1("100 Innovation Road")
                .city("Hyderabad")
                .state("Telangana")
                .postalCode("500081")
                .country("India")
                .isDefault(true)
                .build());
    }

    private record TestOrderFixture(Order order, Product product, int initialStock, int orderQuantity) {}

    private TestOrderFixture createTestOrder(boolean payWithRazorpay, String paymentId, int initialStock, int orderQuantity) {
        long nano = System.nanoTime();
        Product product = productRepository.save(Product.builder()
                .seller(seller)
                .category(category)
                .name("Craft Kit " + nano)
                .slug("craft-kit-" + nano)
                .description("Craft items")
                .price(new BigDecimal("1.00"))
                .stockQuantity(initialStock)
                .status(Product.Status.APPROVED)
                .build());

        cartService.addItem(customerA.getId(), new CartItemRequest(product.getId(), orderQuantity));
        OrderResponse orderResp = orderService.placeOrder(customerA.getId(), new OrderRequest(customerAddress.getId(), null));

        if (payWithRazorpay) {
            GatewayOrderDto gwDto = paymentService.createGatewayOrder(customerA.getId(), new CreateGatewayOrderRequest(orderResp.id()));
            paymentService.verifyGatewayPayment(customerA.getId(), new VerifyPaymentRequest(
                    orderResp.id(),
                    gwDto.gatewayOrderId(),
                    paymentId != null ? paymentId : "pay_test_" + nano,
                    "valid_test_signature"
            ));
        }

        Order order = orderRepository.findByIdWithItems(orderResp.id()).orElseThrow();
        return new TestOrderFixture(order, product, initialStock, orderQuantity);
    }

    @Test
    @DisplayName("1. Customer successfully cancelling an eligible unpaid/PENDING order")
    void customerCancellingUnpaidPendingOrder() {
        TestOrderFixture fixture = createTestOrder(false, null, 15, 2);
        assertThat(fixture.order.getStatus()).isEqualTo(OrderStatus.PENDING);

        OrderResponse cancelled = orderService.cancelOrder(fixture.order.getId(), "Ordered by mistake", customerA);
        assertThat(cancelled.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(cancelled.cancellationReason()).isEqualTo("Ordered by mistake");
        assertThat(cancelled.cancelledAt()).isNotNull();

        // Product stock restored
        Product restoredProduct = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(restoredProduct.getStockQuantity()).isEqualTo(15);
    }

    @Test
    @DisplayName("2. Customer cancellation of a confirmed paid Razorpay order creates request awaiting seller approval (zero refund dispatched)")
    void customerCancellingPaidRazorpayOrderRequiresSellerApproval() {
        TestOrderFixture fixture = createTestOrder(true, "pay_rzp_order_test", 10, 1);
        assertThat(fixture.order.getStatus()).isEqualTo(OrderStatus.CONFIRMED);

        Payment paymentBefore = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(paymentBefore.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCESS);

        OrderResponse cancelResp = orderService.cancelOrder(fixture.order.getId(), "Found better price elsewhere", customerA);
        assertThat(cancelResp.status()).isEqualTo(OrderStatus.CANCELLATION_REQUESTED);

        // Payment status updated to REFUND_REQUESTED
        Payment paymentAfter = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(paymentAfter.getPaymentStatus()).isEqualTo(PaymentStatus.REFUND_REQUESTED);

        // CRITICAL: Zero Razorpay refund calls before seller approval
        assertThat(mockPaymentGatewayService.getRefundCallCount()).isEqualTo(0);

        // Stock NOT restored yet (remains 9 out of 10)
        Product productDuringReview = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(productDuringReview.getStockQuantity()).isEqualTo(9);

        // ReturnRequest created in PENDING_SELLER_APPROVAL state
        List<ReturnRequest> returnRequests = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId());
        assertThat(returnRequests).hasSize(1);
        ReturnRequest req = returnRequests.get(0);
        assertThat(req.getStatus()).isEqualTo(ReturnStatus.PENDING_SELLER_APPROVAL);
        assertThat(req.getSellerApprovalStatus()).isEqualTo("PENDING_SELLER_APPROVAL");
    }

    @Test
    @DisplayName("2b. Seller approval of customer cancellation initiates Razorpay refund and restores inventory")
    void sellerApprovalOfCustomerCancellationWorkflow() {
        TestOrderFixture fixture = createTestOrder(true, "pay_approval_test", 10, 1);
        orderService.cancelOrder(fixture.order.getId(), "Changed mind", customerA);

        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        ReturnResponse approved = returnService.approveRefundAsSeller(returnReq.getId(), seller);

        assertThat(approved.sellerApprovalStatus()).isEqualTo("SELLER_APPROVED");

        // Order status transitions to CANCELLED
        Order orderAfter = orderRepository.findById(fixture.order.getId()).orElseThrow();
        assertThat(orderAfter.getStatus()).isEqualTo(OrderStatus.CANCELLED);

        // Payment status transitions to REFUNDED
        Payment paymentAfter = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(paymentAfter.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(paymentAfter.getRefundProviderId()).isNotNull();

        // Exactly one gateway refund call
        assertThat(mockPaymentGatewayService.getRefundCallCount()).isEqualTo(1);

        // Inventory restored to initial 10
        Product productAfter = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(productAfter.getStockQuantity()).isEqualTo(10);
    }

    @Test
    @DisplayName("2c. Seller rejection of customer cancellation reverts order to CONFIRMED without refund or stock release")
    void sellerRejectionOfCustomerCancellationWorkflow() {
        TestOrderFixture fixture = createTestOrder(true, "pay_rejection_test", 10, 1);
        orderService.cancelOrder(fixture.order.getId(), "Need cancel", customerA);

        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        ReturnResponse rejected = returnService.rejectRefundAsSeller(returnReq.getId(), new RejectReturnRequest("Items already packed and dispatched to logistics"), seller);

        assertThat(rejected.sellerApprovalStatus()).isEqualTo("SELLER_REJECTED");

        // Order reverted to CONFIRMED
        Order orderAfter = orderRepository.findById(fixture.order.getId()).orElseThrow();
        assertThat(orderAfter.getStatus()).isEqualTo(OrderStatus.CONFIRMED);

        // Payment reverted to SUCCESS
        Payment paymentAfter = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(paymentAfter.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCESS);

        // No refund dispatched
        assertThat(mockPaymentGatewayService.getRefundCallCount()).isEqualTo(0);

        // Stock remains committed (9)
        Product productAfter = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(productAfter.getStockQuantity()).isEqualTo(9);
    }

    @Test
    @DisplayName("3. Unauthorized customer attempting to cancel another customer's order is rejected with 403 Forbidden")
    void unauthorizedCustomerCannotCancelOtherCustomerOrder() {
        TestOrderFixture fixture = createTestOrder(false, null, 10, 1);

        assertThatThrownBy(() -> orderService.cancelOrder(fixture.order.getId(), "Malicious cancel", customerB))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> assertThat(((ResponseStatusException) ex).getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN));
    }

    @Test
    @DisplayName("4. Cancellation of a shipped order is rejected with 400 Bad Request")
    void cancellationOfShippedOrderRejected() {
        TestOrderFixture fixture = createTestOrder(true, "pay_shipped_test", 10, 1);
        Order order = fixture.order;
        order.setStatus(OrderStatus.SHIPPED);
        orderRepository.save(order);

        assertThatThrownBy(() -> orderService.cancelOrder(order.getId(), "Too late", customerA))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("shipped");
                });
    }

    @Test
    @DisplayName("5. Cancellation of a delivered order is rejected with 400 Bad Request (return workflow required)")
    void cancellationOfDeliveredOrderRejected() {
        TestOrderFixture fixture = createTestOrder(true, "pay_deliv_test", 10, 1);
        Order order = fixture.order;
        order.setStatus(OrderStatus.DELIVERED);
        orderRepository.save(order);

        assertThatThrownBy(() -> orderService.cancelOrder(order.getId(), "Want return instead", customerA))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).contains("return");
                });
    }

    @Test
    @DisplayName("6. Repeated cancellation requests on an already cancelled or requested order are rejected")
    void repeatedCancellationRequestsRejected() {
        TestOrderFixture fixture = createTestOrder(true, "pay_repeat_test", 10, 1);
        orderService.cancelOrder(fixture.order.getId(), "First cancel", customerA);

        assertThatThrownBy(() -> orderService.cancelOrder(fixture.order.getId(), "Second cancel", customerA))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.BAD_REQUEST);
                    assertThat(rse.getReason()).containsAnyOf("already cancelled", "already pending seller approval");
                });
    }

    @Test
    @DisplayName("7. Concurrent cancellation requests serialize safely; exactly one succeeds")
    void concurrentCancellationRequestsSerialized() throws Exception {
        TestOrderFixture fixture = createTestOrder(true, "pay_concurrent_test", 10, 1);
        Long orderId = fixture.order.getId();

        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch startLatch = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            futures.add(executor.submit(() -> {
                startLatch.await();
                try {
                    orderService.cancelOrder(orderId, "Concurrent cancel", customerA);
                    return true;
                } catch (ResponseStatusException e) {
                    return false;
                }
            }));
        }

        startLatch.countDown();
        executor.shutdown();
        assertThat(executor.awaitTermination(10, TimeUnit.SECONDS)).isTrue();

        int successes = 0;
        int failures = 0;
        for (Future<Boolean> f : futures) {
            if (f.get()) successes++;
            else failures++;
        }

        assertThat(successes).isEqualTo(1);
        assertThat(failures).isEqualTo(1);
        // Cancellation request does not dispatch refund until seller approves
        assertThat(mockPaymentGatewayService.getRefundCallCount()).isEqualTo(0);
    }

    @Test
    @DisplayName("8. Inventory restoration happens exactly once even across retries")
    void inventoryRestorationExactlyOnce() {
        TestOrderFixture fixture = createTestOrder(false, null, 25, 5);
        Product productAfterPurchase = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(productAfterPurchase.getStockQuantity()).isEqualTo(20);

        orderService.cancelOrder(fixture.order.getId(), "Mistake", customerA);

        Product productAfterCancel = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(productAfterCancel.getStockQuantity()).isEqualTo(25);

        // Attempting repeated cancel fails without corrupting stock
        assertThatThrownBy(() -> orderService.cancelOrder(fixture.order.getId(), "Mistake retry", customerA))
                .isInstanceOf(ResponseStatusException.class);

        Product productAfterFailedRetry = productRepository.findById(fixture.product.getId()).orElseThrow();
        assertThat(productAfterFailedRetry.getStockQuantity()).isEqualTo(25);
    }

    @Test
    @DisplayName("9. Refund initiation uses authoritative captured payment amount and idempotency receipt after seller approval")
    void refundInitiationUsesAuthoritativeDetails() {
        TestOrderFixture fixture = createTestOrder(true, "pay_authoritative_test", 10, 1);
        Payment payment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();

        orderService.cancelOrder(fixture.order.getId(), "Cancellation policy", customerA);

        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        returnService.approveRefundAsSeller(returnReq.getId(), seller);

        Payment updatedPayment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(updatedPayment.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
        assertThat(updatedPayment.getAmount()).isEqualByComparingTo(payment.getAmount());
        assertThat(updatedPayment.getRefundProviderId()).isNotNull();
    }

    @Test
    @DisplayName("10. Refund webhook success updates in-flight payment to REFUNDED")
    void refundWebhookSuccessUpdatesPayment() {
        String paymentId = "pay_processing_refund_10_" + System.nanoTime();
        TestOrderFixture fixture = createTestOrder(true, paymentId, 10, 1);
        orderService.cancelOrder(fixture.order.getId(), "Refund processing test", customerA);

        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        returnService.approveRefundAsSeller(returnReq.getId(), seller);

        Payment payment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        payment.setPaymentStatus(PaymentStatus.REFUND_PROCESSING);
        paymentRepository.save(payment);

        // Simulate Razorpay refund.processed webhook event
        String refundId = payment.getRefundProviderId() != null ? payment.getRefundProviderId() : "rfnd_webhook_10";
        String webhookPayload = """
        {
          "event": "refund.processed",
          "payload": {
            "refund": {
              "entity": {
                "id": "%s",
                "payment_id": "%s",
                "amount": 100,
                "status": "processed"
              }
            }
          }
        }
        """.formatted(refundId, payment.getProviderPaymentId());

        paymentService.processWebhook(webhookPayload, "valid_test_webhook_sig", "evt_ref_succ_" + System.nanoTime());

        Payment finalPayment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(finalPayment.getPaymentStatus()).isEqualTo(PaymentStatus.REFUNDED);
    }

    @Test
    @DisplayName("11. Refund webhook failure records gateway failure reason")
    void refundWebhookFailureRecordsReason() {
        String paymentId = "pay_processing_refund_11_" + System.nanoTime();
        TestOrderFixture fixture = createTestOrder(true, paymentId, 10, 1);
        orderService.cancelOrder(fixture.order.getId(), "Refund fail test", customerA);

        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        returnService.approveRefundAsSeller(returnReq.getId(), seller);

        Payment payment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        String refundPaymentId = payment.getProviderPaymentId();

        // Simulate Razorpay refund.failed webhook event
        String webhookPayload = """
        {
          "event": "refund.failed",
          "payload": {
            "refund": {
              "entity": {
                "id": "rfnd_failed_123",
                "payment_id": "%s",
                "error_description": "Card account closed"
              }
            }
          }
        }
        """.formatted(refundPaymentId);

        paymentService.processWebhook(webhookPayload, "valid_test_webhook_sig", "evt_ref_fail_" + System.nanoTime());

        Payment finalPayment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(finalPayment.getFailureReason()).contains("Card account closed");
    }

    @Test
    @DisplayName("12. Razorpay timeout during seller approval handled gracefully without blocking order cancellation")
    void razorpayTimeoutHandledGracefully() {
        String paymentId = "pay_timeout_refund_cust_" + System.nanoTime();
        TestOrderFixture fixture = createTestOrder(true, paymentId, 10, 1);

        OrderResponse cancelResp = orderService.cancelOrder(fixture.order.getId(), "Timeout test", customerA);
        assertThat(cancelResp.status()).isEqualTo(OrderStatus.CANCELLATION_REQUESTED);

        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        returnService.approveRefundAsSeller(returnReq.getId(), seller);

        Payment payment = paymentRepository.findByOrderId(fixture.order.getId()).orElseThrow();
        assertThat(payment.getPaymentStatus()).isIn(PaymentStatus.REFUND_PROCESSING, PaymentStatus.REFUNDED);
    }

    @Test
    @DisplayName("13. Sellers cannot cancel customer orders (403 Forbidden)")
    void sellersCannotCancelCustomerOrders() {
        TestOrderFixture fixture = createTestOrder(false, null, 10, 1);

        assertThatThrownBy(() -> orderService.cancelOrder(fixture.order.getId(), "Seller cancel", seller))
                .isInstanceOf(ResponseStatusException.class)
                .satisfies(ex -> {
                    ResponseStatusException rse = (ResponseStatusException) ex;
                    assertThat(rse.getStatusCode()).isEqualTo(HttpStatus.FORBIDDEN);
                    assertThat(rse.getReason()).contains("Sellers cannot cancel entire customer orders");
                });
    }

    @Test
    @DisplayName("14. Correct customer order tracking status, cancellation reason, and timestamps")
    void correctOrderTrackingStatusAndDetails() {
        TestOrderFixture fixture = createTestOrder(true, "pay_tracking_test", 10, 1);
        OrderResponse resp = orderService.cancelOrder(fixture.order.getId(), "Delivery too slow", customerA);

        assertThat(resp.status()).isEqualTo(OrderStatus.CANCELLATION_REQUESTED);
        assertThat(resp.cancellationReason()).isEqualTo("Delivery too slow");

        // Customer fetching order details sees the requested state
        OrderResponse fetched = orderService.getOrderById(fixture.order.getId(), customerA);
        assertThat(fetched.status()).isEqualTo(OrderStatus.CANCELLATION_REQUESTED);
        assertThat(fetched.cancellationReason()).isEqualTo("Delivery too slow");

        // When seller approves, transitions to CANCELLED and populates cancelledAt
        ReturnRequest returnReq = returnRequestRepository.findByOrderIdWithDetails(fixture.order.getId()).get(0);
        returnService.approveRefundAsSeller(returnReq.getId(), seller);

        OrderResponse afterApproved = orderService.getOrderById(fixture.order.getId(), customerA);
        assertThat(afterApproved.status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(afterApproved.cancellationReason()).isEqualTo("Delivery too slow");
        assertThat(afterApproved.cancelledAt()).isNotNull();
    }
}
