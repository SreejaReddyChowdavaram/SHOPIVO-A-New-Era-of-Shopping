package com.securecommerce.platform.search.dto;

import java.util.List;

public record SearchAnalyticsResponse(
        long totalSearches,
        long zeroResultCount,
        List<SearchTermMetric> topSearches,
        List<SearchTermMetric> zeroResultSearches,
        long totalImpressions,
        long totalClicks,
        double clickThroughRate,
        List<TopProductMetric> topRecommendedProducts
) {
    public record SearchTermMetric(
            String query,
            long count
    ) {}

    public record TopProductMetric(
            Long productId,
            String productName,
            long interactions
    ) {}
}
