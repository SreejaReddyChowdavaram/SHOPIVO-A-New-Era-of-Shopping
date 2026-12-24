package com.securecommerce.platform.recommendation.service;

import com.securecommerce.platform.recommendation.dto.RecommendationResponse;
import com.securecommerce.platform.recommendation.dto.RecommendationTrackRequest;
import com.securecommerce.platform.user.entity.User;

import java.util.List;

public interface RecommendationService {

    List<RecommendationResponse> getPersonalizedRecommendations(User currentUser, int limit);

    List<RecommendationResponse> getTrendingProducts(int limit);

    List<RecommendationResponse> getPopularProducts(Long categoryId, int limit);

    List<RecommendationResponse> getSimilarProducts(Long productId, int limit);

    List<RecommendationResponse> getFrequentlyBoughtTogether(List<Long> productIds, int limit);

    List<RecommendationResponse> getRecentlyViewed(User currentUser, List<Long> clientProductIds, int limit);

    void trackInteraction(User currentUser, RecommendationTrackRequest request);
}
