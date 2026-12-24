package com.securecommerce.platform.search.service;

import com.securecommerce.platform.product.dto.ProductResponse;
import com.securecommerce.platform.search.dto.ProductSearchCriteria;
import com.securecommerce.platform.search.dto.SearchAnalyticsResponse;
import com.securecommerce.platform.search.dto.SearchSuggestionResponse;
import com.securecommerce.platform.user.entity.User;
import org.springframework.data.domain.Page;

public interface ProductSearchService {

    Page<ProductResponse> searchProducts(ProductSearchCriteria criteria, User currentUser);

    SearchSuggestionResponse getSearchSuggestions(String query, int limit);

    SearchAnalyticsResponse getSearchAnalytics();
}
