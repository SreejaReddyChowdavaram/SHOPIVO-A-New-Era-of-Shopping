package com.securecommerce.platform;

import com.securecommerce.platform.address.entity.Address;
import com.securecommerce.platform.address.repository.AddressRepository;
import com.securecommerce.platform.cart.dto.CartItemRequest;
import com.securecommerce.platform.cart.service.CartService;
import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.order.dto.OrderRequest;
import com.securecommerce.platform.order.dto.OrderResponse;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.service.OrderService;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.review.controller.ReviewController;
import com.securecommerce.platform.review.dto.CreateReviewRequest;
import com.securecommerce.platform.review.dto.ReviewResponse;
import com.securecommerce.platform.review.dto.UpdateReviewRequest;
import com.securecommerce.platform.review.service.ReviewService;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class CustomerReviewsIntegrationTest {

    @Autowired private UserRepository userRepository;
    @Autowired private CategoryRepository categoryRepository;
    @Autowired private ProductRepository productRepository;
    @Autowired private AddressRepository addressRepository;
    @Autowired private CartService cartService;
    @Autowired private OrderService orderService;
    @Autowired private ReviewService reviewService;
    @Autowired private ReviewController reviewController;
    @Autowired private PasswordEncoder passwordEncoder;

    private User admin;
    private User seller;
    private User customer1;
    private User customer2;
    private Category category;
    private Product product1;
    private Product product2;
    private Address address1;
    private Address address2;

    @BeforeEach
    void setUp() {
        long nano = System.nanoTime();

        admin = userRepository.save(User.builder()
                .firstName("Admin")
                .lastName("Reviewer")
                .email("admin_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .role(User.Role.ADMIN)
                .enabled(true)
                .build());

        seller = userRepository.save(User.builder()
                .firstName("Seller")
                .lastName("Pro")
                .email("seller_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .role(User.Role.SELLER)
                .enabled(true)
                .build());

        customer1 = userRepository.save(User.builder()
                .firstName("Alice")
                .lastName("Customer")
                .email("alice_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        customer2 = userRepository.save(User.builder()
                .firstName("Bob")
                .lastName("Customer")
                .email("bob_" + nano + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Test@123"))
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        category = categoryRepository.save(Category.builder()
                .name("Books " + nano)
                .slug("books-" + nano)
                .build());

        product1 = productRepository.save(Product.builder()
                .seller(seller)
                .category(category)
                .name("Science Novel")
                .slug("science-novel-" + nano)
                .description("A great sci-fi book")
                .price(new BigDecimal("150.00"))
                .stockQuantity(50)
                .imageUrl("/uploads/products/sci-fi.webp")
                .status(Product.Status.APPROVED)
                .build());

        product2 = productRepository.save(Product.builder()
                .seller(seller)
                .category(category)
                .name("History Encyclopedia")
                .slug("history-encyclopedia-" + nano)
                .description("Comprehensive history")
                .price(new BigDecimal("300.00"))
                .stockQuantity(30)
                .imageUrl("/uploads/products/history.webp")
                .status(Product.Status.APPROVED)
                .build());

        address1 = addressRepository.save(Address.builder()
                .user(customer1)
                .label("Home")
                .fullName("Alice Customer")
                .phone("9876543210")
                .line1("100 Innovation Park")
                .city("Bengaluru")
                .state("Karnataka")
                .postalCode("560001")
                .country("India")
                .isDefault(true)
                .build());

        address2 = addressRepository.save(Address.builder()
                .user(customer2)
                .label("Office")
                .fullName("Bob Customer")
                .phone("9123456780")
                .line1("200 Tech Valley")
                .city("Hyderabad")
                .state("Telangana")
                .postalCode("500081")
                .country("India")
                .isDefault(true)
                .build());
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private void authenticate(User user) {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(user, null, List.of(new SimpleGrantedAuthority("ROLE_" + user.getRole().name())))
        );
    }

    private void deliverOrderAndCreateReview(User customer, Address address, Product product, int rating, String text) {
        authenticate(customer);
        cartService.addItem(customer.getId(), new CartItemRequest(product.getId(), 1));
        OrderResponse orderResponse = orderService.placeOrder(customer.getId(), new OrderRequest(address.getId(), null));

        authenticate(admin);
        orderService.updateStatus(orderResponse.id(), OrderStatus.CONFIRMED, admin);
        orderService.updateStatus(orderResponse.id(), OrderStatus.PROCESSING, admin);
        orderService.updateStatus(orderResponse.id(), OrderStatus.SHIPPED, admin);
        orderService.updateStatus(orderResponse.id(), OrderStatus.DELIVERED, admin);

        authenticate(customer);
        reviewService.createReview(new CreateReviewRequest(product.getId(), rating, text), customer);
    }

    @Test
    @DisplayName("Customer can retrieve all their submitted reviews with product details and thumbnail")
    void customerCanRetrieveTheirReviews() {
        // Customer 1 reviews product1
        deliverOrderAndCreateReview(customer1, address1, product1, 5, "Amazing storyline and print quality!");

        // Customer 2 reviews product2
        deliverOrderAndCreateReview(customer2, address2, product2, 4, "Very informative, great hardback.");

        // Query Customer 1's reviews via service and controller
        authenticate(customer1);
        List<ReviewResponse> aliceReviews = reviewService.getCustomerReviews(customer1);
        assertThat(aliceReviews).hasSize(1);

        ReviewResponse rev = aliceReviews.get(0);
        assertThat(rev.productId()).isEqualTo(product1.getId());
        assertThat(rev.productName()).isEqualTo("Science Novel");
        assertThat(rev.productImageUrl()).isEqualTo("/uploads/products/sci-fi.webp");
        assertThat(rev.rating()).isEqualTo(5);
        assertThat(rev.reviewText()).isEqualTo("Amazing storyline and print quality!");
        assertThat(rev.verifiedPurchase()).isTrue();

        // Controller endpoint check
        var response = reviewController.getMyReviews(customer1);
        assertThat(response.getStatusCode().is2xxSuccessful()).isTrue();
        assertThat(response.getBody().getData()).hasSize(1);
        assertThat(response.getBody().getData().get(0).productName()).isEqualTo("Science Novel");
    }

    @Test
    @DisplayName("Customer can edit their review and changes reflect in their review list")
    void customerCanEditTheirReview() {
        deliverOrderAndCreateReview(customer1, address1, product1, 5, "Initial review text");

        authenticate(customer1);
        List<ReviewResponse> listBefore = reviewService.getCustomerReviews(customer1);
        Long reviewId = listBefore.get(0).id();

        // Update review
        ReviewResponse updated = reviewService.updateReview(reviewId, new UpdateReviewRequest(4, "Updated: Good read but ending felt rushed"), customer1);
        assertThat(updated.rating()).isEqualTo(4);
        assertThat(updated.reviewText()).isEqualTo("Updated: Good read but ending felt rushed");

        List<ReviewResponse> listAfter = reviewService.getCustomerReviews(customer1);
        assertThat(listAfter.get(0).rating()).isEqualTo(4);
        assertThat(listAfter.get(0).reviewText()).isEqualTo("Updated: Good read but ending felt rushed");
    }

    @Test
    @DisplayName("Customer can delete their review and it is removed from their list")
    void customerCanDeleteTheirReview() {
        deliverOrderAndCreateReview(customer1, address1, product1, 5, "I will delete this");

        authenticate(customer1);
        List<ReviewResponse> listBefore = reviewService.getCustomerReviews(customer1);
        assertThat(listBefore).hasSize(1);

        reviewService.deleteReview(listBefore.get(0).id(), customer1);

        List<ReviewResponse> listAfter = reviewService.getCustomerReviews(customer1);
        assertThat(listAfter).isEmpty();
    }
}
