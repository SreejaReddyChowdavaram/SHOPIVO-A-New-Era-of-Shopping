package com.securecommerce.platform;

import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.inventory.dto.BatchStockUpdateRequest;
import com.securecommerce.platform.inventory.dto.BatchStockUpdateResult;
import com.securecommerce.platform.inventory.dto.InventoryEventResponse;
import com.securecommerce.platform.inventory.entity.InventoryEventType;
import com.securecommerce.platform.inventory.repository.InventoryEventRepository;
import com.securecommerce.platform.inventory.service.InventoryService;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.returns.entity.ReturnRequest;
import com.securecommerce.platform.returns.entity.ReturnStatus;
import com.securecommerce.platform.returns.repository.ReturnRequestRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@SpringBootTest
@ActiveProfiles("test")
public class InventoryIntegrationTest {

    @Autowired
    private InventoryService inventoryService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private ReturnRequestRepository returnRequestRepository;

    @Autowired
    private InventoryEventRepository inventoryEventRepository;

    private User seller;
    private User customer;
    private Category category;

    @BeforeEach
    void setUp() {
        String uid = UUID.randomUUID().toString().substring(0, 8);

        seller = userRepository.save(User.builder()
                .email("seller_inv_" + uid + "@shopivo.test")
                .passwordHash("hashed")
                .firstName("Inventory")
                .lastName("Seller")
                .role(User.Role.SELLER)
                .enabled(true)
                .build());

        customer = userRepository.save(User.builder()
                .email("cust_inv_" + uid + "@shopivo.test")
                .passwordHash("hashed")
                .firstName("Inventory")
                .lastName("Customer")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        category = categoryRepository.save(Category.builder()
                .name("Cat Inv " + uid)
                .slug("cat-inv-" + uid)
                .active(true)
                .build());
    }

    private Product createProduct(String name, int stock, BigDecimal price) {
        String slug = name.toLowerCase().replaceAll("[^a-z0-9]", "-") + "-" + UUID.randomUUID().toString().substring(0, 6);
        return productRepository.save(Product.builder()
                .seller(seller)
                .category(category)
                .name(name)
                .slug(slug)
                .description("Test description")
                .price(price)
                .stockQuantity(stock)
                .status(Product.Status.APPROVED)
                .build());
    }

    private Order createMockOrder(String orderRef, BigDecimal subtotal, BigDecimal total, OrderStatus status) {
        return orderRepository.save(Order.builder()
                .orderReference(orderRef)
                .customer(customer)
                .shippingFullName("Test Customer")
                .shippingPhone("9876543210")
                .shippingLine1("123 Test Street")
                .shippingCity("Bengaluru")
                .shippingState("Karnataka")
                .shippingPostalCode("560001")
                .shippingCountry("India")
                .status(status)
                .subtotalAmount(subtotal)
                .totalAmount(total)
                .build());
    }

    @Test
    @DisplayName("Reserve stock for order successfully records sale deduction and movement event")
    void testReserveStockForOrder_SuccessAndAuditRecorded() {
        Product product = createProduct("Laptop Pro", 20, BigDecimal.valueOf(50000));
        String orderRef = "SHV-INV-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Order order = createMockOrder(orderRef, BigDecimal.valueOf(100000), BigDecimal.valueOf(100000), OrderStatus.PENDING);

        OrderItem item = OrderItem.builder()
                .order(order)
                .product(product)
                .seller(seller)
                .productNameSnapshot(product.getName())
                .priceSnapshot(product.getPrice())
                .quantity(3)
                .lineTotal(BigDecimal.valueOf(150000))
                .build();
        order.setItems(new ArrayList<>(List.of(item)));
        orderRepository.save(order);

        inventoryService.reserveStockForOrder(order, customer);

        Product updatedProduct = productRepository.findById(product.getId()).orElseThrow();
        assertThat(updatedProduct.getStockQuantity()).isEqualTo(17);

        Page<InventoryEventResponse> events = inventoryService.getProductEvents(product.getId(), PageRequest.of(0, 10));
        assertThat(events.getContent()).isNotEmpty();
        InventoryEventResponse latest = events.getContent().get(0);
        assertThat(latest.getEventType()).isEqualTo(InventoryEventType.SALE_DEDUCTION);
        assertThat(latest.getQuantityChange()).isEqualTo(-3);
        assertThat(latest.getPreviousStock()).isEqualTo(20);
        assertThat(latest.getNewStock()).isEqualTo(17);
        assertThat(latest.getReferenceId()).isEqualTo(orderRef);
    }

    @Test
    @DisplayName("Reserve stock rejects when requested quantity exceeds available stock")
    void testReserveStockForOrder_InsufficientStock_ThrowsBadRequest() {
        Product product = createProduct("Rare Watch", 2, BigDecimal.valueOf(15000));
        String orderRef = "SHV-INV-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Order order = createMockOrder(orderRef, BigDecimal.valueOf(45000), BigDecimal.valueOf(45000), OrderStatus.PENDING);

        OrderItem item = OrderItem.builder()
                .order(order)
                .product(product)
                .seller(seller)
                .productNameSnapshot(product.getName())
                .priceSnapshot(product.getPrice())
                .quantity(5) // exceeds 2
                .lineTotal(BigDecimal.valueOf(75000))
                .build();
        order.setItems(new ArrayList<>(List.of(item)));
        orderRepository.save(order);

        assertThatThrownBy(() -> inventoryService.reserveStockForOrder(order, customer))
                .isInstanceOf(ResponseStatusException.class)
                .hasMessageContaining("Insufficient stock");

        Product unchanged = productRepository.findById(product.getId()).orElseThrow();
        assertThat(unchanged.getStockQuantity()).isEqualTo(2);
    }

    @Test
    @DisplayName("Stock restoration is idempotent and strictly prevents double-restoration")
    void testRestoreStockForOrder_Idempotent_NoDoubleRestoration() {
        Product product = createProduct("Camera Kit", 10, BigDecimal.valueOf(30000));
        String orderRef = "SHV-INV-DBL-" + UUID.randomUUID().toString().substring(0, 6).toUpperCase();

        Order order = createMockOrder(orderRef, BigDecimal.valueOf(60000), BigDecimal.valueOf(60000), OrderStatus.CANCELLED);

        OrderItem item = OrderItem.builder()
                .order(order)
                .product(product)
                .seller(seller)
                .productNameSnapshot(product.getName())
                .priceSnapshot(product.getPrice())
                .quantity(2)
                .lineTotal(BigDecimal.valueOf(60000))
                .build();
        order.setItems(new ArrayList<>(List.of(item)));
        orderRepository.save(order);

        // First restoration call
        inventoryService.restoreStockForOrder(order, seller, "Customer requested cancellation");
        Product restoredOnce = productRepository.findById(product.getId()).orElseThrow();
        assertThat(restoredOnce.getStockQuantity()).isEqualTo(12); // 10 + 2

        // Second restoration call (duplicate retry or accidental trigger)
        inventoryService.restoreStockForOrder(order, seller, "Duplicate retry attempt");
        Product restoredTwice = productRepository.findById(product.getId()).orElseThrow();

        // Must still be 12, NEVER 14!
        assertThat(restoredTwice.getStockQuantity()).isEqualTo(12);
    }

    @Test
    @DisplayName("Manual stock adjustment updates quantity and audits author")
    void testManualStockAdjustment() {
        Product product = createProduct("Gaming Mouse", 50, BigDecimal.valueOf(2500));

        InventoryEventResponse result = inventoryService.adjustStockManually(
                product.getId(), 75, seller, "Received fresh stock shipment");

        assertThat(result.getPreviousStock()).isEqualTo(50);
        assertThat(result.getNewStock()).isEqualTo(75);
        assertThat(result.getQuantityChange()).isEqualTo(25);
        assertThat(result.getEventType()).isEqualTo(InventoryEventType.MANUAL_ADJUSTMENT);
        assertThat(result.getNotes()).isEqualTo("Received fresh stock shipment");

        Product updated = productRepository.findById(product.getId()).orElseThrow();
        assertThat(updated.getStockQuantity()).isEqualTo(75);
    }

    @Test
    @DisplayName("Batch stock update updates multiple products atomically and returns detailed summary")
    void testBatchStockUpdate_AtomicAndAuditTrail() {
        Product p1 = createProduct("Batch Item 1", 10, BigDecimal.valueOf(100));
        Product p2 = createProduct("Batch Item 2", 20, BigDecimal.valueOf(200));

        BatchStockUpdateRequest request = BatchStockUpdateRequest.builder()
                .items(List.of(
                        BatchStockUpdateRequest.BatchStockItem.builder()
                                .productId(p1.getId())
                                .newQuantity(15)
                                .reason("Cycle count correction")
                                .build(),
                        BatchStockUpdateRequest.BatchStockItem.builder()
                                .productId(p2.getId())
                                .newQuantity(30)
                                .reason("Supplier restocking")
                                .build()
                ))
                .build();

        BatchStockUpdateResult result = inventoryService.batchUpdateStock(request, seller);

        assertThat(result.getTotalRequested()).isEqualTo(2);
        assertThat(result.getUpdatedCount()).isEqualTo(2);
        assertThat(result.getResults()).allMatch(BatchStockUpdateResult.BatchItemResult::isSuccess);

        assertThat(productRepository.findById(p1.getId()).orElseThrow().getStockQuantity()).isEqualTo(15);
        assertThat(productRepository.findById(p2.getId()).orElseThrow().getStockQuantity()).isEqualTo(30);
    }

    @Test
    @DisplayName("Concurrent reservations against limited stock serialize safely without overselling")
    void testConcurrency_MultipleSimultaneousReservations() throws Exception {
        // Initial stock = 5.
        // We will launch 10 concurrent threads each trying to reserve 1 item.
        // Exactly 5 should succeed, and exactly 5 should fail with Insufficient stock.
        Product product = createProduct("Flash Deal Item", 5, BigDecimal.valueOf(999));
        Long productId = product.getId();

        int threadCount = 10;
        ExecutorService executor = Executors.newFixedThreadPool(threadCount);
        CountDownLatch readyLatch = new CountDownLatch(threadCount);
        CountDownLatch startLatch = new CountDownLatch(1);
        AtomicInteger successCount = new AtomicInteger(0);
        AtomicInteger failureCount = new AtomicInteger(0);

        for (int i = 0; i < threadCount; i++) {
            final int index = i;
            executor.submit(() -> {
                readyLatch.countDown();
                try {
                    startLatch.await(); // Synchronized starting gun

                    String ref = "SHV-CONCUR-" + index + "-" + UUID.randomUUID().toString().substring(0, 4);
                    Order order = createMockOrder(ref, BigDecimal.valueOf(999), BigDecimal.valueOf(999), OrderStatus.PENDING);

                    OrderItem item = OrderItem.builder()
                            .order(order)
                            .product(productRepository.findById(productId).get())
                            .seller(seller)
                            .productNameSnapshot("Flash Deal Item")
                            .priceSnapshot(BigDecimal.valueOf(999))
                            .quantity(1)
                            .lineTotal(BigDecimal.valueOf(999))
                            .build();
                    order.setItems(new ArrayList<>(List.of(item)));
                    orderRepository.save(order);

                    inventoryService.reserveStockForOrder(order, customer);
                    successCount.incrementAndGet();
                } catch (ResponseStatusException ex) {
                    if (ex.getStatusCode().value() == 400) {
                        failureCount.incrementAndGet();
                    }
                } catch (Exception ex) {
                    // unexpected error
                }
            });
        }

        readyLatch.await(5, TimeUnit.SECONDS);
        startLatch.countDown(); // Launch all threads simultaneously
        executor.shutdown();
        boolean completed = executor.awaitTermination(30, TimeUnit.SECONDS);

        assertThat(completed).isTrue();
        assertThat(successCount.get()).isEqualTo(5);
        assertThat(failureCount.get()).isEqualTo(5);

        Product finalProduct = productRepository.findById(productId).orElseThrow();
        assertThat(finalProduct.getStockQuantity()).isEqualTo(0);
    }
}
