package com.securecommerce.platform.recommendation.dto;

import com.securecommerce.platform.product.dto.ProductResponse;
import com.securecommerce.platform.recommendation.entity.RecommendationType;

import java.math.BigDecimal;

public record RecommendationResponse(
        Long id,
        String name,
        String slug,
        String description,
        BigDecimal price,
        int stockQuantity,
        String imageUrl,
        Long categoryId,
        String categoryName,
        Long sellerId,
        String sellerName,
        Double rating,
        Long reviewCount,
        String reason,
        RecommendationType strategy
) {
    public static RecommendationResponse from(ProductResponse p, String reason, RecommendationType strategy) {
        return new RecommendationResponse(
                p.id(),
                p.name(),
                p.slug(),
                p.description(),
                p.price(),
                p.stockQuantity(),
                p.imageUrl(),
                p.categoryId(),
                p.categoryName(),
                p.sellerId(),
                p.sellerName(),
                p.rating() != null ? p.rating() : 4.5,
                p.reviewCount() != null ? p.reviewCount() : 12L,
                reason,
                strategy
        );
    }
}
