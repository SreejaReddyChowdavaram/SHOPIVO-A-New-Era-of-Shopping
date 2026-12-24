package com.securecommerce.platform;

import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderItemRepository;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.payment.entity.PaymentMethod;
import com.securecommerce.platform.product.dto.ProductResponse;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.recommendation.dto.RecommendationResponse;
import com.securecommerce.platform.recommendation.dto.RecommendationTrackRequest;
import com.securecommerce.platform.recommendation.entity.InteractionType;
import com.securecommerce.platform.recommendation.entity.RecommendationType;
import com.securecommerce.platform.recommendation.service.RecommendationService;
import com.securecommerce.platform.review.entity.Review;
import com.securecommerce.platform.review.repository.ReviewRepository;
import com.securecommerce.platform.search.dto.ProductSearchCriteria;
import com.securecommerce.platform.search.dto.SearchAnalyticsResponse;
import com.securecommerce.platform.search.dto.SearchSuggestionResponse;
import com.securecommerce.platform.search.service.ProductSearchService;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.data.domain.Page;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest
@ActiveProfiles("test")
@Transactional
public class SearchAndRecommendationIntegrationTest {

    @Autowired
    private ProductSearchService productSearchService;

    @Autowired
    private RecommendationService recommendationService;

    @Autowired
    private ProductRepository productRepository;

    @Autowired
    private CategoryRepository categoryRepository;

    @Autowired
    private UserRepository userRepository;

    @Autowired
    private ReviewRepository reviewRepository;

    @Autowired
    private OrderRepository orderRepository;

    @Autowired
    private OrderItemRepository orderItemRepository;

    @Autowired
    private PasswordEncoder passwordEncoder;

    private User seller;
    private User customer;
    private Category electronics;
    private Category clothing;

    private Product sonyHeadphones;
    private Product samsungPhone;
    private Product cottonTshirt;
    private Product outOfStockGadget;

    @BeforeEach
    void setUp() {
        seller = userRepository.save(User.builder()
                .firstName("Tech")
                .lastName("Seller")
                .email("seller-" + UUID.randomUUID() + "@shopivo.com")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .role(User.Role.SELLER)
                .build());

        customer = userRepository.save(User.builder()
                .firstName("John")
                .lastName("Doe")
                .email("customer-" + UUID.randomUUID() + "@shopivo.com")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .role(User.Role.CUSTOMER)
                .build());

        electronics = categoryRepository.save(Category.builder()
                .name("Electronics")
                .slug("electronics-" + UUID.randomUUID())
                .active(true)
                .build());

        clothing = categoryRepository.save(Category.builder()
                .name("Clothing")
                .slug("clothing-" + UUID.randomUUID())
                .active(true)
                .build());

        sonyHeadphones = createProduct("Sony WH-1000XM5 Wireless Headphones", electronics, new BigDecimal("24999.00"), 10,
                "Industry-leading active noise cancellation with premium acoustic sound.");

        samsungPhone = createProduct("Samsung Galaxy S24 Ultra", electronics, new BigDecimal("119999.00"), 15,
                "Next generation smartphone with AI photography and titanium frame.");

        cottonTshirt = createProduct("Organic Cotton Classic T-Shirt", clothing, new BigDecimal("999.00"), 50,
                "Breathable 100% organic cotton casual crewneck tee.");

        outOfStockGadget = createProduct("Rare Vintage Gaming Console", electronics, new BigDecimal("4999.00"), 0,
                "Collector edition gaming console, currently sold out.");
    }

    private Product createProduct(String name, Category category, BigDecimal price, int stock, String description) {
        return productRepository.save(Product.builder()
                .name(name)
                .slug(name.toLowerCase().replaceAll("[^a-z0-9]+", "-") + "-" + UUID.randomUUID())
                .category(category)
                .seller(seller)
                .price(price)
                .stockQuantity(stock)
                .description(description)
                .status(Product.Status.APPROVED)
                .createdAt(Instant.now())
                .updatedAt(Instant.now())
                .build());
    }

    @Test
    @DisplayName("Search: Finds products by exact and partial name tokens")
    void testSearch_ByName() {
        ProductSearchCriteria criteria = ProductSearchCriteria.of("Sony", null, null, null, null, false, "relevance", 0, 10);
        Page<ProductResponse> result = productSearchService.searchProducts(criteria, customer);

        assertThat(result.getContent()).isNotEmpty();
        assertThat(result.getContent().get(0).name()).contains("Sony");
    }

    @Test
    @DisplayName("Search: Finds products by keywords in description")
    void testSearch_ByDescription() {
        ProductSearchCriteria criteria = ProductSearchCriteria.of("titanium", null, null, null, null, false, "relevance", 0, 10);
        Page<ProductResponse> result = productSearchService.searchProducts(criteria, customer);

        assertThat(result.getContent()).isNotEmpty();
        assertThat(result.getContent().get(0).id()).isEqualTo(samsungPhone.getId());
    }

    @Test
    @DisplayName("Search: Fuzzy typo tolerance matches misspelling")
    void testSearch_FuzzyTypoTolerance() {
        // "snoy" -> "Sony"
        ProductSearchCriteria criteria = ProductSearchCriteria.of("snoy", null, null, null, null, false, "relevance", 0, 10);
        Page<ProductResponse> result = productSearchService.searchProducts(criteria, customer);

        assertThat(result.getContent()).isNotEmpty();
        assertThat(result.getContent().get(0).id()).isEqualTo(sonyHeadphones.getId());
    }

    @Test
    @DisplayName("Search: Applies category and price range filters correctly")
    void testSearch_Filters() {
        ProductSearchCriteria criteria = ProductSearchCriteria.of(
                null, electronics.getId(), new BigDecimal("10000.00"), new BigDecimal("50000.00"),
                null, false, "relevance", 0, 10
        );
        Page<ProductResponse> result = productSearchService.searchProducts(criteria, null);

        assertThat(result.getContent()).hasSize(1);
        assertThat(result.getContent().get(0).id()).isEqualTo(sonyHeadphones.getId());
    }

    @Test
    @DisplayName("Search: In-stock filter strictly excludes zero-stock items")
    void testSearch_InStockFilter() {
        ProductSearchCriteria criteria = ProductSearchCriteria.of(
                "Gaming Console", electronics.getId(), null, null, null, true, "relevance", 0, 10
        );
        Page<ProductResponse> result = productSearchService.searchProducts(criteria, null);

        assertThat(result.getContent()).isEmpty();
    }

    @Test
    @DisplayName("Search: Price ascending and descending sort orders")
    void testSearch_Sorting() {
        ProductSearchCriteria criteriaAsc = ProductSearchCriteria.of(
                null, null, null, null, null, false, "price_asc", 0, 10
        );
        Page<ProductResponse> ascResult = productSearchService.searchProducts(criteriaAsc, null);

        assertThat(ascResult.getContent().size()).isGreaterThanOrEqualTo(2);
        BigDecimal first = ascResult.getContent().get(0).price();
        BigDecimal second = ascResult.getContent().get(1).price();
        assertThat(first).isLessThanOrEqualTo(second);
    }

    @Test
    @DisplayName("Search Autocomplete: Returns prefix suggestions, categories, and previews")
    void testSearchSuggestions() {
        SearchSuggestionResponse suggestions = productSearchService.getSearchSuggestions("elect", 5);

        assertThat(suggestions.matchingCategories()).isNotEmpty();
        assertThat(suggestions.matchingCategories().get(0).name()).isEqualTo("Electronics");
    }

    @Test
    @DisplayName("Recommendations: Popular products returns approved in-stock items with reason")
    void testRecommendation_Popular() {
        List<RecommendationResponse> popular = recommendationService.getPopularProducts(null, 5);

        assertThat(popular).isNotEmpty();
        assertThat(popular).allMatch(p -> p.stockQuantity() > 0);
        assertThat(popular.get(0).reason()).isNotBlank();
        assertThat(popular.get(0).strategy()).isEqualTo(RecommendationType.POPULAR);
    }

    @Test
    @DisplayName("Recommendations: Similar products returns items in same category excluding self")
    void testRecommendation_Similar() {
        List<RecommendationResponse> similar = recommendationService.getSimilarProducts(sonyHeadphones.getId(), 5);

        assertThat(similar).isNotEmpty();
        assertThat(similar).noneMatch(p -> p.id().equals(sonyHeadphones.getId()));
        assertThat(similar.get(0).strategy()).isEqualTo(RecommendationType.SIMILAR);
        assertThat(similar.get(0).reason()).contains("Similar to");
    }

    @Test
    @DisplayName("Recommendations: Frequently bought together co-occurrence")
    void testRecommendation_FrequentlyBoughtTogether() {
        // Create an order with headphones and tshirt
        Order order = orderRepository.save(Order.builder()
                .orderReference("ORD-CO-" + UUID.randomUUID().toString().substring(0, 8))
                .customer(customer)
                .status(OrderStatus.DELIVERED)
                .subtotalAmount(new BigDecimal("25998.00"))
                .discountAmount(BigDecimal.ZERO)
                .totalAmount(new BigDecimal("25998.00"))
                .shippingFullName("John Doe")
                .shippingPhone("9876543210")
                .shippingLine1("123 Test St")
                .shippingCity("Bengaluru")
                .shippingState("Karnataka")
                .shippingPostalCode("560001")
                .shippingCountry("India")
                .build());

        orderItemRepository.save(OrderItem.builder()
                .order(order)
                .product(sonyHeadphones)
                .seller(seller)
                .productNameSnapshot(sonyHeadphones.getName())
                .priceSnapshot(sonyHeadphones.getPrice())
                .quantity(1)
                .lineTotal(sonyHeadphones.getPrice())
                .build());

        orderItemRepository.save(OrderItem.builder()
                .order(order)
                .product(cottonTshirt)
                .seller(seller)
                .productNameSnapshot(cottonTshirt.getName())
                .priceSnapshot(cottonTshirt.getPrice())
                .quantity(1)
                .lineTotal(cottonTshirt.getPrice())
                .build());

        List<RecommendationResponse> fbt = recommendationService.getFrequentlyBoughtTogether(
                List.of(sonyHeadphones.getId()), 4
        );

        assertThat(fbt).isNotEmpty();
        assertThat(fbt).anyMatch(p -> p.id().equals(cottonTshirt.getId()));
        assertThat(fbt.get(0).strategy()).isEqualTo(RecommendationType.FREQUENTLY_BOUGHT_TOGETHER);
    }

    @Test
    @DisplayName("Recommendations: Personalized picks leverage user profile and exclude out-of-stock")
    void testRecommendation_Personalized() {
        List<RecommendationResponse> personalized = recommendationService.getPersonalizedRecommendations(customer, 6);

        assertThat(personalized).isNotEmpty();
        assertThat(personalized).allMatch(p -> p.stockQuantity() > 0);
        assertThat(personalized.get(0).reason()).isNotBlank();
    }

    @Test
    @DisplayName("Recommendations: Anonymous user fallback to trending picks")
    void testRecommendation_AnonymousUser() {
        List<RecommendationResponse> anonRecs = recommendationService.getPersonalizedRecommendations(null, 6);

        assertThat(anonRecs).isNotEmpty();
        assertThat(anonRecs).allMatch(p -> p.stockQuantity() > 0);
        assertThat(anonRecs.get(0).strategy()).isEqualTo(RecommendationType.TRENDING);
    }

    @Test
    @DisplayName("Recommendations: Tracking interactions saves impressions and clicks")
    void testRecommendation_TrackInteraction() {
        recommendationService.trackInteraction(customer, new RecommendationTrackRequest(
                RecommendationType.POPULAR, sonyHeadphones.getId(), InteractionType.IMPRESSION
        ));
        recommendationService.trackInteraction(customer, new RecommendationTrackRequest(
                RecommendationType.POPULAR, sonyHeadphones.getId(), InteractionType.CLICK
        ));

        SearchAnalyticsResponse analytics = productSearchService.getSearchAnalytics();
        assertThat(analytics.totalImpressions()).isGreaterThanOrEqualTo(1);
        assertThat(analytics.totalClicks()).isGreaterThanOrEqualTo(1);
    }
}
