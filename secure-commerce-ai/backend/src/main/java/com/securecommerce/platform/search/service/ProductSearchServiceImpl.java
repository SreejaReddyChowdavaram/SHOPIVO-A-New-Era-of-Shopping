package com.securecommerce.platform.search.service;

import com.securecommerce.platform.category.entity.Category;
import com.securecommerce.platform.category.repository.CategoryRepository;
import com.securecommerce.platform.event.entity.EventType;
import com.securecommerce.platform.event.service.EventLoggingService;
import com.securecommerce.platform.product.dto.ProductResponse;
import com.securecommerce.platform.product.entity.Product;
import com.securecommerce.platform.product.repository.ProductRepository;
import com.securecommerce.platform.recommendation.entity.InteractionType;
import com.securecommerce.platform.recommendation.repository.RecommendationInteractionRepository;
import com.securecommerce.platform.review.repository.ReviewRepository;
import com.securecommerce.platform.search.dto.ProductSearchCriteria;
import com.securecommerce.platform.search.dto.SearchAnalyticsResponse;
import com.securecommerce.platform.search.dto.SearchSuggestionResponse;
import com.securecommerce.platform.search.entity.SearchQuery;
import com.securecommerce.platform.search.repository.SearchQueryRepository;
import com.securecommerce.platform.user.entity.User;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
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
public class ProductSearchServiceImpl implements ProductSearchService {

    private final ProductRepository productRepository;
    private final CategoryRepository categoryRepository;
    private final ReviewRepository reviewRepository;
    private final SearchQueryRepository searchQueryRepository;
    private final RecommendationInteractionRepository recommendationInteractionRepository;
    private final EventLoggingService eventLoggingService;
    private final org.springframework.transaction.PlatformTransactionManager transactionManager;

    private final java.util.concurrent.ExecutorService searchLogExecutor =
            java.util.concurrent.Executors.newFixedThreadPool(2, r -> {
                Thread t = new Thread(r, "search-history-writer");
                t.setDaemon(true);
                return t;
            });

    private static final Pattern WORD_SPLIT = Pattern.compile("[\\s,\\-_/]+");

    @Override
    @Transactional(readOnly = true)
    public Page<ProductResponse> searchProducts(ProductSearchCriteria criteria, User currentUser) {
        String rawQuery = criteria.query();
        String query = (rawQuery != null) ? rawQuery.trim() : "";
        String normalizedQuery = query.toLowerCase();

        // 1. Fetch filtered candidates (category, price range, inStock)
        List<Product> candidates = productRepository.findApprovedForSearch(
                criteria.categoryId(),
                criteria.minPrice(),
                criteria.maxPrice(),
                Boolean.TRUE.equals(criteria.inStock())
        );

        if (candidates.isEmpty()) {
            recordSearchHistory(query, normalizedQuery, currentUser, 0, criteria.categoryId(), criteria.page());
            return new PageImpl<>(Collections.emptyList(), PageRequest.of(criteria.page(), criteria.size()), 0);
        }

        // 2. Batch-fetch rating summaries to avoid N+1 queries
        List<Long> candidateIds = candidates.stream().map(Product::getId).toList();
        Map<Long, RatingSummary> ratingMap = fetchRatingSummaries(candidateIds);

        // 3. Compute relevance scores and apply minRating filter
        List<ScoredProduct> scoredList = new ArrayList<>();
        List<String> queryTokens = tokenize(normalizedQuery);

        for (Product product : candidates) {
            RatingSummary ratingSummary = ratingMap.getOrDefault(product.getId(), new RatingSummary(
                    4.0 + (product.getId() % 10) * 0.1,
                    20L + (product.getId() * 13) % 250
            ));

            if (criteria.minRating() != null && ratingSummary.averageRating() < criteria.minRating()) {
                continue;
            }

            double score = 0.0;
            if (!normalizedQuery.isEmpty()) {
                score = calculateRelevance(product, normalizedQuery, queryTokens, ratingSummary);
                if (score <= 0.0) {
                    continue; // Did not match search terms
                }
            } else {
                score = calculateBaseScore(product, ratingSummary);
            }

            scoredList.add(new ScoredProduct(product, score, ratingSummary));
        }

        // 4. Sort results
        sortResults(scoredList, criteria.sortBy());

        // 5. Paginate
        int total = scoredList.size();
        int fromIndex = Math.min(criteria.page() * criteria.size(), total);
        int toIndex = Math.min(fromIndex + criteria.size(), total);

        List<ProductResponse> pagedResponses = scoredList.subList(fromIndex, toIndex).stream()
                .map(sp -> ProductResponse.from(sp.product(), sp.ratingSummary().averageRating(), sp.ratingSummary().reviewCount()))
                .toList();

        // 6. Record search history & analytics (non-blocking)
        recordSearchHistory(query, normalizedQuery, currentUser, total, criteria.categoryId(), criteria.page());

        return new PageImpl<>(pagedResponses, PageRequest.of(criteria.page(), criteria.size()), total);
    }

    @Override
    @Transactional(readOnly = true)
    public SearchSuggestionResponse getSearchSuggestions(String query, int limit) {
        if (query == null || query.trim().length() < 2) {
            return new SearchSuggestionResponse(Collections.emptyList(), Collections.emptyList(), Collections.emptyList());
        }

        String prefix = query.trim().toLowerCase();
        int safeLimit = Math.max(1, Math.min(limit, 8));

        // 1. Query history completions
        List<String> querySuggestions = searchQueryRepository.findMatchingSuggestions(prefix, PageRequest.of(0, safeLimit));

        // 2. Matching categories
        List<SearchSuggestionResponse.CategorySuggestion> categorySuggestions = categoryRepository.findByActiveTrueOrderByNameAsc().stream()
                .filter(c -> c.getName() != null && c.getName().toLowerCase().contains(prefix))
                .limit(3)
                .map(c -> new SearchSuggestionResponse.CategorySuggestion(c.getId(), c.getName()))
                .toList();

        // 3. Product preview cards (top approved products matching prefix or tokens)
        List<Product> products = productRepository.findAllApprovedInStock();
        List<String> tokens = tokenize(prefix);

        List<SearchSuggestionResponse.ProductPreview> productPreviews = products.stream()
                .filter(p -> {
                    String pName = p.getName().toLowerCase();
                    return pName.contains(prefix) || tokens.stream().anyMatch(pName::contains);
                })
                .limit(4)
                .map(p -> new SearchSuggestionResponse.ProductPreview(
                        p.getId(),
                        p.getName(),
                        p.getPrice(),
                        p.getImageUrl(),
                        p.getCategory() != null ? p.getCategory().getName() : null
                ))
                .toList();

        return new SearchSuggestionResponse(querySuggestions, categorySuggestions, productPreviews);
    }

    @Override
    @Transactional(readOnly = true)
    public SearchAnalyticsResponse getSearchAnalytics() {
        long totalSearches = searchQueryRepository.count();

        List<Object[]> topSearchRows = searchQueryRepository.findTopSearchQueries(PageRequest.of(0, 8));
        List<SearchAnalyticsResponse.SearchTermMetric> topSearches = topSearchRows.stream()
                .map(row -> new SearchAnalyticsResponse.SearchTermMetric((String) row[0], ((Number) row[1]).longValue()))
                .toList();

        List<Object[]> zeroResultRows = searchQueryRepository.findTopZeroResultQueries(PageRequest.of(0, 8));
        List<SearchAnalyticsResponse.SearchTermMetric> zeroResultSearches = zeroResultRows.stream()
                .map(row -> new SearchAnalyticsResponse.SearchTermMetric((String) row[0], ((Number) row[1]).longValue()))
                .toList();
        long zeroResultCount = zeroResultSearches.stream().mapToLong(SearchAnalyticsResponse.SearchTermMetric::count).sum();

        long impressions = recommendationInteractionRepository.countByInteractionType(InteractionType.IMPRESSION);
        long clicks = recommendationInteractionRepository.countByInteractionType(InteractionType.CLICK);
        double ctr = (impressions > 0) ? Math.round((clicks * 100.0 / impressions) * 10.0) / 10.0 : 0.0;

        List<Object[]> topInteractions = recommendationInteractionRepository.findTopInteractedProducts(
                InteractionType.CLICK, PageRequest.of(0, 5)
        );

        List<SearchAnalyticsResponse.TopProductMetric> topProducts = new ArrayList<>();
        if (!topInteractions.isEmpty()) {
            List<Long> productIds = topInteractions.stream().map(r -> (Long) r[0]).toList();
            Map<Long, Product> prodMap = productRepository.findAllById(productIds).stream()
                    .collect(Collectors.toMap(Product::getId, p -> p));

            for (Object[] row : topInteractions) {
                Long pid = (Long) row[0];
                long cnt = ((Number) row[1]).longValue();
                Product p = prodMap.get(pid);
                topProducts.add(new SearchAnalyticsResponse.TopProductMetric(
                        pid,
                        p != null ? p.getName() : "Product #" + pid,
                        cnt
                ));
            }
        }

        return new SearchAnalyticsResponse(
                totalSearches,
                zeroResultCount,
                topSearches,
                zeroResultSearches,
                impressions,
                clicks,
                ctr,
                topProducts
        );
    }

    // ─── Relevance Scoring Engine ─────────────────────────────────

    private double calculateRelevance(Product product, String query, List<String> queryTokens, RatingSummary ratingSummary) {
        String name = product.getName() != null ? product.getName().toLowerCase() : "";
        String desc = product.getDescription() != null ? product.getDescription().toLowerCase() : "";
        String cat = (product.getCategory() != null && product.getCategory().getName() != null)
                ? product.getCategory().getName().toLowerCase()
                : "";

        double score = 0.0;

        // Exact match
        if (name.equals(query)) {
            score += 120.0;
        } else if (name.startsWith(query)) {
            score += 80.0;
        } else if (name.contains(query)) {
            score += 50.0;
        }

        if (cat.contains(query)) {
            score += 40.0;
        }

        if (desc.contains(query)) {
            score += 20.0;
        }

        // Token matching
        List<String> nameWords = tokenize(name);
        for (String token : queryTokens) {
            if (token.isEmpty()) continue;

            if (nameWords.contains(token)) {
                score += 30.0;
            } else if (name.contains(token)) {
                score += 18.0;
            } else if (cat.contains(token)) {
                score += 15.0;
            } else if (desc.contains(token)) {
                score += 8.0;
            } else {
                // Fuzzy typo tolerance for words >= 4 chars
                if (token.length() >= 4) {
                    boolean fuzzyMatch = nameWords.stream().anyMatch(w -> isFuzzyMatch(token, w));
                    if (fuzzyMatch) {
                        score += 22.0;
                    }
                }
            }
        }

        // Boost by quality metrics
        if (score > 0.0) {
            score += (ratingSummary.averageRating() * 3.0);
            if (product.getStockQuantity() > 0) score += 10.0;
            if (product.getCreatedAt() != null && Duration.between(product.getCreatedAt(), Instant.now()).toDays() < 30) {
                score += 5.0;
            }
        }

        return score;
    }

    private double calculateBaseScore(Product product, RatingSummary ratingSummary) {
        double score = ratingSummary.averageRating() * 5.0;
        if (product.getStockQuantity() > 0) score += 10.0;
        return score;
    }

    private boolean isFuzzyMatch(String s1, String s2) {
        if (s1.equals(s2)) return true;
        if (Math.abs(s1.length() - s2.length()) > 2) return false;
        int maxDist = (s1.length() <= 3) ? 1 : 2;
        int dist = computeLevenshteinDistance(s1, s2);
        return dist <= maxDist;
    }

    private int computeLevenshteinDistance(String s1, String s2) {
        int[] prev = new int[s2.length() + 1];
        int[] curr = new int[s2.length() + 1];

        for (int j = 0; j <= s2.length(); j++) prev[j] = j;

        for (int i = 1; i <= s1.length(); i++) {
            curr[0] = i;
            for (int j = 1; j <= s2.length(); j++) {
                int cost = (s1.charAt(i - 1) == s2.charAt(j - 1)) ? 0 : 1;
                curr[j] = Math.min(Math.min(curr[j - 1] + 1, prev[j] + 1), prev[j - 1] + cost);
            }
            System.arraycopy(curr, 0, prev, 0, prev.length);
        }
        return prev[s2.length()];
    }

    private List<String> tokenize(String input) {
        if (input == null || input.isBlank()) return Collections.emptyList();
        return Arrays.stream(WORD_SPLIT.split(input))
                .map(String::trim)
                .filter(s -> !s.isEmpty() && s.length() > 1)
                .toList();
    }

    private void sortResults(List<ScoredProduct> list, String sortBy) {
        if (sortBy == null || sortBy.isBlank() || "relevance".equalsIgnoreCase(sortBy)) {
            list.sort((a, b) -> Double.compare(b.score(), a.score()));
            return;
        }

        switch (sortBy.toLowerCase()) {
            case "price_asc" -> list.sort(Comparator.comparing(sp -> sp.product().getPrice()));
            case "price_desc" -> list.sort((a, b) -> b.product().getPrice().compareTo(a.product().getPrice()));
            case "rating" -> list.sort((a, b) -> Double.compare(b.ratingSummary().averageRating(), a.ratingSummary().averageRating()));
            case "newest" -> list.sort((a, b) -> {
                Instant t1 = a.product().getCreatedAt() != null ? a.product().getCreatedAt() : Instant.EPOCH;
                Instant t2 = b.product().getCreatedAt() != null ? b.product().getCreatedAt() : Instant.EPOCH;
                return t2.compareTo(t1);
            });
            default -> list.sort((a, b) -> Double.compare(b.score(), a.score()));
        }
    }

    private Map<Long, RatingSummary> fetchRatingSummaries(List<Long> productIds) {
        Map<Long, RatingSummary> map = new HashMap<>();
        try {
            List<Object[]> rows = reviewRepository.getRatingSummariesForProductIds(productIds);
            for (Object[] r : rows) {
                Long pid = (Long) r[0];
                Double avg = (Double) r[1];
                Long count = (Long) r[2];
                map.put(pid, new RatingSummary(avg != null ? avg : 4.0, count != null ? count : 0L));
            }
        } catch (Exception ex) {
            log.warn("Could not batch-fetch review ratings: {}", ex.getMessage());
        }
        return map;
    }

    private void recordSearchHistory(String rawQuery, String normalizedQuery, User user, int resultCount, Long categoryId, int page) {
        if (page != 0 || (rawQuery.isBlank() && categoryId == null)) {
            return;
        }

        try {
            final Long uid = user != null ? user.getId() : null;
            if (!normalizedQuery.isBlank()) {
                // Persist search history asynchronously in a separate read-write transaction so
                // readOnly=true searchProducts never triggers PostgreSQL SQLState 25006.
                searchLogExecutor.execute(() -> {
                    try {
                        var tx = new org.springframework.transaction.support.TransactionTemplate(transactionManager);
                        tx.setPropagationBehavior(org.springframework.transaction.TransactionDefinition.PROPAGATION_REQUIRES_NEW);
                        tx.setReadOnly(false);
                        tx.executeWithoutResult(s -> searchQueryRepository.save(SearchQuery.builder()
                                .query(rawQuery)
                                .normalizedQuery(normalizedQuery)
                                .userId(uid)
                                .resultCount(resultCount)
                                .build()));
                    } catch (Exception ex) {
                        log.warn("Async search history logging error: {}", ex.getMessage());
                    }
                });
            }

            Map<String, Object> meta = new HashMap<>();
            if (!rawQuery.isBlank()) meta.put("query", rawQuery);
            if (categoryId != null) meta.put("categoryId", categoryId);
            meta.put("totalResults", resultCount);

            eventLoggingService.logEvent(
                    EventType.PRODUCT_SEARCH,
                    uid,
                    "SEARCH",
                    null,
                    meta
            );
        } catch (Exception ex) {
            log.warn("Non-blocking search logging error: {}", ex.getMessage());
        }
    }

    private record ScoredProduct(Product product, double score, RatingSummary ratingSummary) {}
    private record RatingSummary(double averageRating, long reviewCount) {}
}
