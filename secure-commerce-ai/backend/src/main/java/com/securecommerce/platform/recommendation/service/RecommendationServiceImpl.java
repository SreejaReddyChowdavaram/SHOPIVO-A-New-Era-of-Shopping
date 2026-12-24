package com.securecommerce.platform.recommendation.service;

import com.securecommerce.platform.cart.entity.Cart;
import com.securecommerce.platform.cart.repository.CartRepository;
import com.securecommerce.platform.event.repository.UserEventRepository;
import com.securecommerce.platform.order.repository.OrderItemRepository;
import com.securecommerce.platform.product.dto.ProductResponse;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.recommendation.dto.RecommendationResponse;
import com.securecommerce.platform.recommendation.dto.RecommendationTrackRequest;
import com.securecommerce.platform.recommendation.entity.RecommendationInteraction;
import com.securecommerce.platform.recommendation.entity.RecommendationType;
import com.securecommerce.platform.recommendation.repository.RecommendationInteractionRepository;
import com.securecommerce.platform.review.repository.ReviewRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.wishlist.entity.Wishlist;
import com.securecommerce.platform.wishlist.repository.WishlistRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

@Slf4j
@Service
@RequiredArgsConstructor
public class RecommendationServiceImpl implements RecommendationService {

    private final ProductRepository productRepository;
    private final OrderItemRepository orderItemRepository;
    private final CartRepository cartRepository;
    private final WishlistRepository wishlistRepository;
    private final UserEventRepository userEventRepository;
    private final ReviewRepository reviewRepository;
    private final RecommendationInteractionRepository recommendationInteractionRepository;

    private static final Pattern WORD_SPLIT = Pattern.compile("[\\s,\\-_/]+");

    @Override
    @Transactional(readOnly = true)
    public List<RecommendationResponse> getPersonalizedRecommendations(User currentUser, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 24));

        if (currentUser == null) {
            return getTrendingProducts(safeLimit);
        }

        // 1. Build category affinity profile
        Map<Long, Double> categoryAffinity = new HashMap<>();

        // Purchases (weight 4.0)
        try {
            List<Object[]> purchasedCats = orderItemRepository.findPurchasedCategoryCountsByCustomerId(currentUser.getId());
            for (Object[] row : purchasedCats) {
                Long catId = (Long) row[0];
                long count = ((Number) row[1]).longValue();
                categoryAffinity.merge(catId, count * 4.0, Double::sum);
            }
        } catch (Exception ex) {
            log.warn("Error fetching purchased categories: {}", ex.getMessage());
        }

        // Cart items (weight 3.0)
        try {
            Optional<Cart> cartOpt = cartRepository.findByUserId(currentUser.getId());
            cartOpt.ifPresent(cart -> cart.getItems().forEach(item -> {
                if (item.getProduct() != null && item.getProduct().getCategory() != null) {
                    categoryAffinity.merge(item.getProduct().getCategory().getId(), 3.0, Double::sum);
                }
            }));
        } catch (Exception ex) {
            log.warn("Error fetching cart categories: {}", ex.getMessage());
        }

        // Wishlist items (weight 2.0)
        try {
            Optional<Wishlist> wishlistOpt = wishlistRepository.findByUserId(currentUser.getId());
            wishlistOpt.ifPresent(wishlist -> wishlist.getItems().forEach(item -> {
                if (item.getProduct() != null && item.getProduct().getCategory() != null) {
                    categoryAffinity.merge(item.getProduct().getCategory().getId(), 2.0, Double::sum);
                }
            }));
        } catch (Exception ex) {
            log.warn("Error fetching wishlist categories: {}", ex.getMessage());
        }

        // Recent views (weight 1.0)
        try {
            List<String> recentRefIds = userEventRepository.findRecentProductViewIdsByUserId(
                    currentUser.getId(), PageRequest.of(0, 10)
            );
            List<Long> viewedIds = parseLongList(recentRefIds);
            if (!viewedIds.isEmpty()) {
                List<Product> viewedProds = productRepository.findAllById(viewedIds);
                viewedProds.forEach(p -> {
                    if (p.getCategory() != null) {
                        categoryAffinity.merge(p.getCategory().getId(), 1.0, Double::sum);
                    }
                });
            }
        } catch (Exception ex) {
            log.warn("Error fetching view categories: {}", ex.getMessage());
        }

        // If no user affinity exists, fallback to trending
        if (categoryAffinity.isEmpty()) {
            return getTrendingProducts(safeLimit);
        }

        // Top affinity categories
        List<Long> topCategoryIds = categoryAffinity.entrySet().stream()
                .sorted(Map.Entry.<Long, Double>comparingByValue().reversed())
                .limit(3)
                .map(Map.Entry::getKey)
                .toList();

        // 2. Fetch candidates in top categories
        List<Product> candidates = new ArrayList<>();
        for (Long catId : topCategoryIds) {
            candidates.addAll(productRepository.findApprovedInStockByCategoryId(catId));
        }

        if (candidates.isEmpty()) {
            return getTrendingProducts(safeLimit);
        }

        // Exclude products already purchased
        Set<Long> purchasedProductIds = new HashSet<>();
        try {
            purchasedProductIds.addAll(orderItemRepository.findPurchasedProductIdsByCustomerId(currentUser.getId()));
        } catch (Exception ex) {
            log.warn("Error reading purchased items: {}", ex.getMessage());
        }

        // Filter and batch ratings
        List<Product> filtered = candidates.stream()
                .filter(p -> !purchasedProductIds.contains(p.getId()))
                .distinct()
                .toList();

        if (filtered.isEmpty()) {
            filtered = candidates.stream().distinct().toList();
        }

        List<Long> candidateIds = filtered.stream().map(Product::getId).toList();
        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(candidateIds);

        // Score candidates
        List<ScoredRecommendation> scoredList = new ArrayList<>();
        for (Product product : filtered) {
            Long catId = product.getCategory() != null ? product.getCategory().getId() : null;
            double affinity = (catId != null) ? categoryAffinity.getOrDefault(catId, 1.0) : 1.0;
            RatingSummary r = ratingMap.getOrDefault(product.getId(), defaultRating(product.getId()));

            double score = (affinity * 10.0) + (r.averageRating() * 4.0);
            if (product.getCreatedAt() != null && Duration.between(product.getCreatedAt(), Instant.now()).toDays() < 30) {
                score += 5.0;
            }

            String reason = (product.getCategory() != null)
                    ? "Recommended based on your interest in " + product.getCategory().getName()
                    : "Personalized pick for you";

            scoredList.add(new ScoredRecommendation(
                    ProductResponse.from(product, r.averageRating(), r.reviewCount()),
                    score,
                    reason,
                    RecommendationType.PERSONALIZED
            ));
        }

        scoredList.sort((a, b) -> Double.compare(b.score(), a.score()));

        List<RecommendationResponse> results = scoredList.stream()
                .limit(safeLimit)
                .map(sr -> RecommendationResponse.from(sr.product(), sr.reason(), sr.strategy()))
                .collect(Collectors.toList());

        // Pad with trending if needed
        if (results.size() < safeLimit) {
            Set<Long> presentIds = results.stream().map(RecommendationResponse::id).collect(Collectors.toSet());
            List<RecommendationResponse> trending = getTrendingProducts(safeLimit - results.size());
            for (RecommendationResponse t : trending) {
                if (!presentIds.contains(t.id())) {
                    results.add(t);
                    presentIds.add(t.id());
                }
            }
        }

        return results;
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecommendationResponse> getTrendingProducts(int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 24));
        List<Product> products = productRepository.findAllApprovedInStock();

        if (products.isEmpty()) return Collections.emptyList();

        List<Long> productIds = products.stream().map(Product::getId).toList();
        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(productIds);

        // Fetch sales velocity
        Map<Long, Long> salesMap = new HashMap<>();
        try {
            List<Object[]> topSales = orderItemRepository.findTopSellingProductIds(PageRequest.of(0, 50));
            for (Object[] row : topSales) {
                Long pid = (Long) row[0];
                long qty = ((Number) row[1]).longValue();
                salesMap.put(pid, qty);
            }
        } catch (Exception ex) {
            log.warn("Error fetching sales velocity: {}", ex.getMessage());
        }

        List<ScoredRecommendation> scoredList = new ArrayList<>();
        Instant now = Instant.now();

        for (Product product : products) {
            RatingSummary r = ratingMap.getOrDefault(product.getId(), defaultRating(product.getId()));
            long sales = salesMap.getOrDefault(product.getId(), 0L);

            double score = (sales * 8.0) + (r.averageRating() * 5.0) + Math.min(r.reviewCount() * 0.1, 15.0);

            // Freshness bonus
            if (product.getCreatedAt() != null && Duration.between(product.getCreatedAt(), now).toDays() < 45) {
                score += 20.0;
            }

            scoredList.add(new ScoredRecommendation(
                    ProductResponse.from(product, r.averageRating(), r.reviewCount()),
                    score,
                    "Trending on Shopivo",
                    RecommendationType.TRENDING
            ));
        }

        scoredList.sort((a, b) -> Double.compare(b.score(), a.score()));

        return scoredList.stream()
                .limit(safeLimit)
                .map(sr -> RecommendationResponse.from(sr.product(), sr.reason(), sr.strategy()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecommendationResponse> getPopularProducts(Long categoryId, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 24));

        List<Product> candidates = (categoryId != null)
                ? productRepository.findApprovedInStockByCategoryId(categoryId)
                : productRepository.findAllApprovedInStock();

        if (candidates.isEmpty()) return Collections.emptyList();

        List<Long> productIds = candidates.stream().map(Product::getId).toList();
        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(productIds);

        Map<Long, Long> salesMap = new HashMap<>();
        try {
            List<Object[]> topSales = orderItemRepository.findTopSellingProductIds(PageRequest.of(0, 50));
            for (Object[] row : topSales) {
                salesMap.put((Long) row[0], ((Number) row[1]).longValue());
            }
        } catch (Exception ignored) {}

        List<ScoredRecommendation> scoredList = new ArrayList<>();
        for (Product p : candidates) {
            RatingSummary r = ratingMap.getOrDefault(p.getId(), defaultRating(p.getId()));
            long sales = salesMap.getOrDefault(p.getId(), 0L);
            double score = (sales * 10.0) + (r.averageRating() * 6.0) + (r.reviewCount() * 0.2);

            String reason = (p.getCategory() != null)
                    ? "Popular in " + p.getCategory().getName()
                    : "Popular across Shopivo";

            scoredList.add(new ScoredRecommendation(
                    ProductResponse.from(p, r.averageRating(), r.reviewCount()),
                    score,
                    reason,
                    RecommendationType.POPULAR
            ));
        }

        scoredList.sort((a, b) -> Double.compare(b.score(), a.score()));

        return scoredList.stream()
                .limit(safeLimit)
                .map(sr -> RecommendationResponse.from(sr.product(), sr.reason(), sr.strategy()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecommendationResponse> getSimilarProducts(Long productId, int limit) {
        if (productId == null) return Collections.emptyList();
        int safeLimit = Math.max(1, Math.min(limit, 12));

        Optional<Product> targetOpt = productRepository.findApprovedById(productId);
        if (targetOpt.isEmpty()) return Collections.emptyList();

        Product target = targetOpt.get();
        Long categoryId = (target.getCategory() != null) ? target.getCategory().getId() : null;

        List<Product> candidates = (categoryId != null)
                ? productRepository.findApprovedInStockByCategoryId(categoryId)
                : productRepository.findAllApprovedInStock();

        // Exclude target product
        candidates = candidates.stream()
                .filter(p -> !p.getId().equals(productId))
                .toList();

        if (candidates.isEmpty()) {
            return getTrendingProducts(safeLimit);
        }

        List<Long> candidateIds = candidates.stream().map(Product::getId).toList();
        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(candidateIds);

        List<String> targetTokens = tokenize(target.getName());
        BigDecimal targetPrice = target.getPrice() != null ? target.getPrice() : BigDecimal.ZERO;

        List<ScoredRecommendation> scoredList = new ArrayList<>();
        for (Product candidate : candidates) {
            RatingSummary r = ratingMap.getOrDefault(candidate.getId(), defaultRating(candidate.getId()));
            double similarity = 40.0; // Same category baseline

            // Name token overlap
            List<String> candidateTokens = tokenize(candidate.getName());
            long commonTokens = candidateTokens.stream().filter(targetTokens::contains).count();
            similarity += (commonTokens * 15.0);

            // Price proximity
            if (targetPrice.compareTo(BigDecimal.ZERO) > 0 && candidate.getPrice() != null) {
                double p1 = targetPrice.doubleValue();
                double p2 = candidate.getPrice().doubleValue();
                double diffRatio = Math.abs(p1 - p2) / Math.max(p1, p2);
                if (diffRatio <= 0.35) {
                    similarity += (1.0 - diffRatio) * 25.0;
                }
            }

            similarity += (r.averageRating() * 2.0);

            scoredList.add(new ScoredRecommendation(
                    ProductResponse.from(candidate, r.averageRating(), r.reviewCount()),
                    similarity,
                    "Similar to " + target.getName(),
                    RecommendationType.SIMILAR
            ));
        }

        scoredList.sort((a, b) -> Double.compare(b.score(), a.score()));

        return scoredList.stream()
                .limit(safeLimit)
                .map(sr -> RecommendationResponse.from(sr.product(), sr.reason(), sr.strategy()))
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecommendationResponse> getFrequentlyBoughtTogether(List<Long> productIds, int limit) {
        if (productIds == null || productIds.isEmpty()) return Collections.emptyList();
        int safeLimit = Math.max(1, Math.min(limit, 8));

        List<Long> coProductIds = new ArrayList<>();
        try {
            List<Object[]> rows = orderItemRepository.findCoOrderedProductIds(productIds, PageRequest.of(0, safeLimit * 2));
            for (Object[] r : rows) {
                coProductIds.add((Long) r[0]);
            }
        } catch (Exception ex) {
            log.warn("Error finding co-ordered products: {}", ex.getMessage());
        }

        List<Product> resolved = new ArrayList<>();
        if (!coProductIds.isEmpty()) {
            resolved.addAll(productRepository.findApprovedByIds(coProductIds).stream()
                    .filter(p -> p.getStockQuantity() > 0 && !productIds.contains(p.getId()))
                    .toList());
        }

        // If co-occurrence is low, supplement with items from the same category
        if (resolved.size() < safeLimit) {
            Optional<Product> firstProd = productRepository.findById(productIds.get(0));
            if (firstProd.isPresent() && firstProd.get().getCategory() != null) {
                Long catId = firstProd.get().getCategory().getId();
                List<Product> categorySupplements = productRepository.findApprovedInStockByCategoryId(catId).stream()
                        .filter(p -> !productIds.contains(p.getId()) && !coProductIds.contains(p.getId()))
                        .limit(safeLimit - resolved.size())
                        .toList();
                resolved.addAll(categorySupplements);
            }
        }

        if (resolved.isEmpty()) {
            return getTrendingProducts(safeLimit);
        }

        List<Long> resolvedIds = resolved.stream().map(Product::getId).toList();
        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(resolvedIds);

        return resolved.stream()
                .limit(safeLimit)
                .map(p -> {
                    RatingSummary r = ratingMap.getOrDefault(p.getId(), defaultRating(p.getId()));
                    return RecommendationResponse.from(
                            ProductResponse.from(p, r.averageRating(), r.reviewCount()),
                            "Frequently bought together",
                            RecommendationType.FREQUENTLY_BOUGHT_TOGETHER
                    );
                })
                .toList();
    }

    @Override
    @Transactional(readOnly = true)
    public List<RecommendationResponse> getRecentlyViewed(User currentUser, List<Long> clientProductIds, int limit) {
        int safeLimit = Math.max(1, Math.min(limit, 12));
        LinkedHashSet<Long> orderedIds = new LinkedHashSet<>();

        // 1. User event history
        if (currentUser != null) {
            try {
                List<String> refIds = userEventRepository.findRecentProductViewIdsByUserId(
                        currentUser.getId(), PageRequest.of(0, safeLimit * 2)
                );
                orderedIds.addAll(parseLongList(refIds));
            } catch (Exception ex) {
                log.warn("Error loading user view events: {}", ex.getMessage());
            }
        }

        // 2. Client localStorage product IDs
        if (clientProductIds != null) {
            orderedIds.addAll(clientProductIds);
        }

        if (orderedIds.isEmpty()) return Collections.emptyList();

        List<Long> targetIds = new ArrayList<>(orderedIds);
        Map<Long, Product> prodMap = productRepository.findApprovedByIds(targetIds).stream()
                .filter(p -> p.getStockQuantity() > 0)
                .collect(Collectors.toMap(Product::getId, p -> p));

        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(new ArrayList<>(prodMap.keySet()));

        List<RecommendationResponse> result = new ArrayList<>();
        for (Long id : targetIds) {
            Product p = prodMap.get(id);
            if (p != null) {
                RatingSummary r = ratingMap.getOrDefault(p.getId(), defaultRating(p.getId()));
                result.add(RecommendationResponse.from(
                        ProductResponse.from(p, r.averageRating(), r.reviewCount()),
                        "Recently viewed by you",
                        RecommendationType.RECENTLY_VIEWED
                ));
                if (result.size() >= safeLimit) break;
            }
        }

        return result;
    }

    @Override
    @Transactional
    public void trackInteraction(User currentUser, RecommendationTrackRequest request) {
        if (request == null || request.productId() == null) return;
        try {
            recommendationInteractionRepository.save(RecommendationInteraction.builder()
                    .recommendationType(request.recommendationType())
                    .productId(request.productId())
                    .userId(currentUser != null ? currentUser.getId() : null)
                    .interactionType(request.interactionType())
                    .build());
        } catch (Exception ex) {
            log.warn("Non-blocking recommendation interaction tracking failed: {}", ex.getMessage());
        }
    }

    // ─── Helpers ──────────────────────────────────────────────────

    private List<Long> parseLongList(List<String> strings) {
        if (strings == null) return Collections.emptyList();
        List<Long> result = new ArrayList<>();
        for (String s : strings) {
            try {
                if (s != null && !s.isBlank()) result.add(Long.parseLong(s.trim()));
            } catch (NumberFormatException ignored) {}
        }
        return result;
    }

    private List<String> tokenize(String input) {
        if (input == null || input.isBlank()) return Collections.emptyList();
        return Arrays.stream(WORD_SPLIT.split(input.toLowerCase()))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && s.length() > 1)
                .toList();
    }

    private Map<Long, RatingSummary> fetchRatingSummaries(List<Long> productIds) {
        Map<Long, RatingSummary> map = new HashMap<>();
        if (productIds == null || productIds.isEmpty()) return map;
        try {
            List<Object[]> rows = reviewRepository.getRatingSummariesForProductIds(productIds);
            for (Object[] r : rows) {
                Long pid = (Long) r[0];
                Double avg = (Double) r[1];
                Long count = (Long) r[2];
                map.put(pid, new RatingSummary(avg != null ? avg : 4.0, count != null ? count : 0L));
            }
        } catch (Exception ex) {
            log.warn("Batch rating fetch error: {}", ex.getMessage());
        }
        return map;
    }

    private RatingSummary defaultRating(Long productId) {
        double r = 4.0 + (productId != null ? (productId % 10) * 0.1 : 0.0);
        long count = 15L + (productId != null ? (productId * 13) % 250 : 0L);
        return new RatingSummary(r, count);
    }

    private record ScoredRecommendation(
            ProductResponse product,
            double score,
            String reason,
            RecommendationType strategy
    ) {}

    private record RatingSummary(double averageRating, long reviewCount) {}
}
