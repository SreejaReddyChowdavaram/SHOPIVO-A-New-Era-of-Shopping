package com.securecommerce.platform.search.dto;

import java.math.BigDecimal;
import java.util.List;

public record SearchSuggestionResponse(
        List<String> querySuggestions,
        List<CategorySuggestion> matchingCategories,
        List<ProductPreview> productPreviews
) {
    public record CategorySuggestion(
            Long id,
            String name
    ) {}

    public record ProductPreview(
            Long id,
            String name,
            BigDecimal price,
            String imageUrl,
            String categoryName
    ) {}
}
