package com.securecommerce.platform.search.dto;

import java.math.BigDecimal;

public record ProductSearchCriteria(
        String query,
        Long categoryId,
        BigDecimal minPrice,
        BigDecimal maxPrice,
        Double minRating,
        Boolean inStock,
        String sortBy,
        int page,
        int size
) {
    public static ProductSearchCriteria of(
            String query,
            Long categoryId,
            BigDecimal minPrice,
            BigDecimal maxPrice,
            Double minRating,
            Boolean inStock,
            String sortBy,
            int page,
            int size
    ) {
        return new ProductSearchCriteria(
                query,
                categoryId,
                minPrice,
                maxPrice,
                minRating,
                inStock != null ? inStock : false,
                sortBy != null && !sortBy.isBlank() ? sortBy : "relevance",
                Math.max(0, page),
                size > 0 ? Math.min(size, 100) : 16
        );
    }
}
