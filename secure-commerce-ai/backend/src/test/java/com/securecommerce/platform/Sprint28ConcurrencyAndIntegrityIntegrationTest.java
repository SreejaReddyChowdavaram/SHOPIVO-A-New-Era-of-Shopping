package com.securecommerce.platform;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.address.entity.Address;
import com.securecommerce.platform.address.repository.AddressRepository;
import com.securecommerce.platform.cart.dto.CartItemRequest;
import com.securecommerce.platform.cart.repository.CartItemRepository;
import com.securecommerce.platform.cart.repository.CartRepository;
import com.securecommerce.platform.cart.service.CartService;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.inventory.entity.InventoryEventType;
import com.securecommerce.platform.inventory.entity.InventoryReferenceType;
import com.securecommerce.platform.inventory.repository.InventoryEventRepository;
import com.securecommerce.platform.inventory.service.InventoryService;
import com.securecommerce.platform.order.dto.OrderRequest;
import com.securecommerce.platform.order.dto.OrderResponse;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderItemRepository;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.order.service.OrderService;
import com.securecommerce.platform.payment.dto.CreateGatewayOrderRequest;
import com.securecommerce.platform.payment.dto.GatewayOrderDto;
import com.securecommerce.platform.payment.entity.PaymentStatus;
import com.securecommerce.platform.payment.gateway.MockPaymentGatewayService;
import com.securecommerce.platform.payment.gateway.RazorpayPaymentGatewayService;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.payment.repository.PaymentWebhookEventRepository;
import com.securecommerce.platform.payment.service.PaymentService;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.security.util.JwtUtil;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.client.TestRestTemplate;
import org.springframework.core.env.Environment;
import org.springframework.http.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.support.TransactionTemplate;

import javax.sql.DataSource;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Sprint 28 — Comprehensive Concurrency, Regression & Transaction Integrity Tests.
 *
 * Strictly guarded by DatabaseIsolationGuard against touching 'securecommerce' or production DBs.
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT)
@ActiveProfiles("test")
class Sprint28ConcurrencyAndIntegrityIntegrationTest {

    @Autowired private DataSource dataSource;
    @Autowired private Environment environment;
    @Autowired private TestRestTemplate restTemplate;
    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private AddressRepository addressRepository;
    @Autowired private CartRepository cartRepository;
    @Autowired private CartItemRepository cartItemRepository;
    @Autowired private CartService cartService;
    @Autowired private OrderRepository orderRepository;
    @Autowired private OrderItemRepository orderItemRepository;
    @Autowired private OrderService orderService;
    @Autowired private InventoryService inventoryService;
    @Autowired private InventoryEventRepository inventoryEventRepository;
    @Autowired private PaymentService paymentService;
    @Autowired private PaymentRepository paymentRepository;
    @Autowired private PaymentWebhookEventRepository webhookEventRepository;
    @Autowired private PasswordEncoder passwordEncoder;
    @Autowired private JwtUtil jwtUtil;
    @Autowired private TransactionTemplate transactionTemplate;
    @Autowired private ObjectMapper objectMapper;

    private String uniq;

    @BeforeEach
    void verifyDatabaseIsolation() {
        String url = DatabaseIsolationGuard.assertIsolatedTestDatabase(dataSource, environment);
        assertThat(url.toLowerCase()).doesNotContain("securecommerce");
        uniq = UUID.randomUUID().toString().substring(0, 8);
    }

    private User createUser(String prefix, User.Role role) {
        return userRepository.save(User.builder()
                .email(prefix + "_" + uniq + "_" + UUID.randomUUID().toString().substring(0, 4) + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Sprint28!Pass123"))
                .firstName("S28")
                .lastName(role.name())
                .role(role)
                .enabled(true)
                .build());
    }

    private Category createCategory() {
        return categoryRepository.save(Category.builder()
                .name("S28 Cat " + uniq)
                .slug("s28-cat-" + uniq + "-" + UUID.randomUUID().toString().substring(0, 4))
                .build());
    }

    private Product createApprovedProduct(User seller, Category category, int stock, BigDecimal price) {
        return productRepository.save(Product.builder()
                .seller(seller)
                .category(category)
                .name("S28 Product " + uniq)
                .slug("s28-prod-" + uniq + "-" + UUID.randomUUID().toString().substring(0, 4))
                .description("Sprint 28 concurrency test product")
                .price(price)
                .stockQuantity(stock)
                .status(Product.Status.APPROVED)
                .build());
    }

    private Address createAddress(User customer) {
        return addressRepository.save(Address.builder()
                .user(customer)
                .label("Home")
                .fullName("S28 Buyer")
                .phone("9876543210")
                .line1("100 Test St")
                .city("Hyderabad")
                .state("Telangana")
                .postalCode("500001")
                .country("India")
                .isDefault(true)
                .build());
    }

    @Test
    void concurrentCartAddUpdateAndRemoveMaintainConsistency() throws Exception {
        User seller = createUser("s28_cart_seller", User.Role.SELLER);
        User customer = createUser("s28_cart_cust", User.Role.CUSTOMER);
        Category cat = createCategory();
        Product product = createApprovedProduct(seller, cat, 20, new BigDecimal("199.00"));

        // 1. Concurrent addItem calls for the same product
        int threads = 5;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch ready = new CountDownLatch(threads);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<Boolean>> futures = new ArrayList<>();

        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    cartService.addItem(customer.getId(), new CartItemRequest(product.getId(), 1));
                    return true;
                } catch (Exception e) {
                    return false;
                }
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();

        int added = 0;
        for (Future<Boolean> f : futures) {
            if (f.get(10, TimeUnit.SECONDS)) added++;
        }
        pool.shutdown();

        var cartAfterAdd = cartService.getCart(customer.getId());
        assertThat(added).isGreaterThanOrEqualTo(1);
        assertThat(cartAfterAdd.items()).hasSize(1);
        Long itemId = cartAfterAdd.items().get(0).itemId();
        assertThat(cartAfterAdd.items().get(0).quantity()).isBetween(1, 20);

        // 2. Concurrent updateQuantity + removeItem
        ExecutorService pool2 = Executors.newFixedThreadPool(2);
        CountDownLatch ready2 = new CountDownLatch(2);
        CountDownLatch start2 = new CountDownLatch(1);

        Future<Void> updateFut = pool2.submit(() -> {
            ready2.countDown();
            start2.await(5, TimeUnit.SECONDS);
            try {
                cartService.updateQuantity(customer.getId(), itemId, 3);
            } catch (Exception ignored) {}
            return null;
        });
        Future<Void> removeFut = pool2.submit(() -> {
            ready2.countDown();
            start2.await(5, TimeUnit.SECONDS);
            try {
                cartService.removeItem(customer.getId(), itemId);
            } catch (Exception ignored) {}
            return null;
        });
        ready2.await(5, TimeUnit.SECONDS);
        start2.countDown();
        updateFut.get(10, TimeUnit.SECONDS);
        removeFut.get(10, TimeUnit.SECONDS);
        pool2.shutdown();

        var cartFinal = cartService.getCart(customer.getId());
        assertThat(cartFinal.items().size()).isIn(0, 1);
        if (cartFinal.items().size() == 1) {
            assertThat(cartFinal.items().get(0).quantity()).isGreaterThan(0);
        }
    }

    @Test
    void concurrentDuplicateOrderRequestsForSameCustomerProduceAtMostOneOrder() throws Exception {
        User seller = createUser("s28_dup_seller", User.Role.SELLER);
        User customer = createUser("s28_dup_cust", User.Role.CUSTOMER);
        Category cat = createCategory();
        Product product = createApprovedProduct(seller, cat, 10, new BigDecimal("500.00"));
        Address address = createAddress(customer);

        cartService.addItem(customer.getId(), new CartItemRequest(product.getId(), 1));

        int attempts = 2;
        ExecutorService pool = Executors.newFixedThreadPool(attempts);
        CountDownLatch ready = new CountDownLatch(attempts);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < attempts; i++) {
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    orderService.placeOrder(customer.getId(), new OrderRequest(address.getId(), null));
                    successes.incrementAndGet();
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
                return null;
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        for (Future<?> f : futures) f.get(10, TimeUnit.SECONDS);
        pool.shutdown();

        List<OrderResponse> customerOrders = orderService.getMyOrders(customer.getId());
        assertThat(successes.get()).isEqualTo(1);
        assertThat(failures.get()).isEqualTo(1);
        assertThat(customerOrders).hasSize(1);
        assertThat(productRepository.findById(product.getId()).orElseThrow().getStockQuantity()).isEqualTo(9);
    }

    @Test
    void concurrentInventoryPurchasesNeverOversellOrGoNegative() throws Exception {
        User seller = createUser("s28_inv_seller", User.Role.SELLER);
        Category cat = createCategory();
        int initialStock = 3;
        int buyersCount = 5;
        Product product = createApprovedProduct(seller, cat, initialStock, new BigDecimal("250.00"));

        List<User> buyers = new ArrayList<>();
        List<Address> addresses = new ArrayList<>();
        for (int i = 0; i < buyersCount; i++) {
            User buyer = createUser("s28_buyer_" + i, User.Role.CUSTOMER);
            buyers.add(buyer);
            addresses.add(createAddress(buyer));
            cartService.addItem(buyer.getId(), new CartItemRequest(product.getId(), 1));
        }

        ExecutorService pool = Executors.newFixedThreadPool(buyersCount);
        CountDownLatch ready = new CountDownLatch(buyersCount);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger successes = new AtomicInteger();
        AtomicInteger failures = new AtomicInteger();

        List<Future<?>> futures = new ArrayList<>();
        for (int i = 0; i < buyersCount; i++) {
            final int idx = i;
            futures.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                try {
                    orderService.placeOrder(buyers.get(idx).getId(), new OrderRequest(addresses.get(idx).getId(), null));
                    successes.incrementAndGet();
                } catch (Exception e) {
                    failures.incrementAndGet();
                }
                return null;
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();
        for (Future<?> f : futures) f.get(15, TimeUnit.SECONDS);
        pool.shutdown();

        Product updatedProduct = productRepository.findById(product.getId()).orElseThrow();
        assertThat(successes.get()).isEqualTo(initialStock);
        assertThat(failures.get()).isEqualTo(buyersCount - initialStock);
        assertThat(updatedProduct.getStockQuantity()).isEqualTo(0);
    }

    @Test
    void transactionRollbackRestoresStockAndLeavesNoPartialOrder() {
        User seller = createUser("s28_rb_seller", User.Role.SELLER);
        User customer = createUser("s28_rb_cust", User.Role.CUSTOMER);
        Category cat = createCategory();
        Product p1 = createApprovedProduct(seller, cat, 5, new BigDecimal("100.00"));
        Address addr = createAddress(customer);

        cartService.addItem(customer.getId(), new CartItemRequest(p1.getId(), 2));

        long orderCountBefore = orderRepository.count();

        // Simulate failure inside transactional order + inventory reservation
        assertThatThrownBy(() -> transactionTemplate.executeWithoutResult(status -> {
            Order order = orderRepository.save(Order.builder()
                    .customer(customer)
                    .orderReference("SHV-RB-" + uniq)
                    .shippingFullName(addr.getFullName())
                    .shippingPhone(addr.getPhone())
                    .shippingLine1(addr.getLine1())
                    .shippingCity(addr.getCity())
                    .shippingState(addr.getState())
                    .shippingPostalCode(addr.getPostalCode())
                    .shippingCountry(addr.getCountry())
                    .status(OrderStatus.PENDING)
                    .subtotalAmount(new BigDecimal("200.00"))
                    .discountAmount(BigDecimal.ZERO)
                    .totalAmount(new BigDecimal("200.00"))
                    .items(new ArrayList<>())
                    .build());
            p1.setStockQuantity(3);
            productRepository.save(p1);
            throw new IllegalStateException("Injected Sprint 28 rollback test failure");
        })).isInstanceOf(IllegalStateException.class);

        assertThat(orderRepository.count()).isEqualTo(orderCountBefore);
        assertThat(productRepository.findById(p1.getId()).orElseThrow().getStockQuantity()).isEqualTo(5);

        // Subsequent valid order still works cleanly
        OrderResponse validOrder = orderService.placeOrder(customer.getId(), new OrderRequest(addr.getId(), null));
        assertThat(validOrder.id()).isNotNull();
        assertThat(productRepository.findById(p1.getId()).orElseThrow().getStockQuantity()).isEqualTo(3);
    }

    @Test
    void concurrentSellerIsolationPreventsCrossSellerAccess() throws Exception {
        User sellerA = createUser("s28_iso_a", User.Role.SELLER);
        User sellerB = createUser("s28_iso_b", User.Role.SELLER);
        Category cat = createCategory();
        Product prodA = createApprovedProduct(sellerA, cat, 10, new BigDecimal("300.00"));

        String tokenA = jwtUtil.generateToken(sellerA.getId(), sellerA.getRole().name());
        String tokenB = jwtUtil.generateToken(sellerB.getId(), sellerB.getRole().name());

        int calls = 4;
        ExecutorService pool = Executors.newFixedThreadPool(calls);
        CountDownLatch ready = new CountDownLatch(calls);
        CountDownLatch start = new CountDownLatch(1);
        List<Future<HttpStatusCode>> bResults = new ArrayList<>();
        List<Future<HttpStatusCode>> aResults = new ArrayList<>();

        for (int i = 0; i < 2; i++) {
            bResults.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                HttpHeaders h = new HttpHeaders();
                h.setBearerAuth(tokenB);
                return restTemplate.exchange("/seller/products/" + prodA.getId(), HttpMethod.GET, new HttpEntity<>(h), String.class).getStatusCode();
            }));
            aResults.add(pool.submit(() -> {
                ready.countDown();
                start.await(5, TimeUnit.SECONDS);
                HttpHeaders h = new HttpHeaders();
                h.setBearerAuth(tokenA);
                return restTemplate.exchange("/seller/products/" + prodA.getId(), HttpMethod.GET, new HttpEntity<>(h), String.class).getStatusCode();
            }));
        }
        ready.await(5, TimeUnit.SECONDS);
        start.countDown();

        for (Future<HttpStatusCode> f : bResults) {
            assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(HttpStatus.FORBIDDEN);
        }
        for (Future<HttpStatusCode> f : aResults) {
            assertThat(f.get(10, TimeUnit.SECONDS)).isEqualTo(HttpStatus.OK);
        }
        pool.shutdown();
    }

    @Test
    void duplicatePaymentWebhookEventsAreIdempotentlyDeduplicated() throws Exception {
        User seller = createUser("s28_wh_seller", User.Role.SELLER);
        User customer = createUser("s28_wh_cust", User.Role.CUSTOMER);
        Category cat = createCategory();
        Product prod = createApprovedProduct(seller, cat, 5, new BigDecimal("450.00"));
        Address addr = createAddress(customer);

        cartService.addItem(customer.getId(), new CartItemRequest(prod.getId(), 1));
        OrderResponse order = orderService.placeOrder(customer.getId(), new OrderRequest(addr.getId(), null));
        GatewayOrderDto gw = paymentService.createGatewayOrder(customer.getId(), new CreateGatewayOrderRequest(order.id()));

        String eventId = "evt_s28_" + uniq;
        String payload = objectMapper.writeValueAsString(java.util.Map.of(
                "id", eventId,
                "event", "payment.captured",
                "payload", java.util.Map.of(
                        "payment", java.util.Map.of(
                                "entity", java.util.Map.of(
                                        "id", "pay_s28_" + uniq,
                                        "order_id", gw.gatewayOrderId(),
                                        "amount", 45000,
                                        "currency", "INR",
                                        "method", "upi"
                                )
                        )
                )
        ));
        String signature = RazorpayPaymentGatewayService.calculateHmacSha256(
                payload, MockPaymentGatewayService.TEST_WEBHOOK_SECRET);

        // Process identical webhook twice
        paymentService.processWebhook(payload, signature, eventId);
        paymentService.processWebhook(payload, signature, eventId);

        assertThat(webhookEventRepository.existsByEventId(eventId)).isTrue();
        var payment = paymentRepository.findByProviderOrderId(gw.gatewayOrderId()).orElseThrow();
        assertThat(payment.getPaymentStatus()).isEqualTo(PaymentStatus.SUCCESS);
        assertThat(orderRepository.findById(order.id()).orElseThrow().getStatus()).isEqualTo(OrderStatus.CONFIRMED);
    }
}
