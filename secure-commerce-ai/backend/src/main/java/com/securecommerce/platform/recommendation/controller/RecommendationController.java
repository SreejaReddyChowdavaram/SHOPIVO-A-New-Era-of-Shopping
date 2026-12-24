package com.securecommerce.platform.recommendation.controller;

import com.securecommerce.platform.common.ApiResponse;
import com.securecommerce.platform.recommendation.dto.RecommendationResponse;
import com.securecommerce.platform.recommendation.dto.RecommendationTrackRequest;
import com.securecommerce.platform.recommendation.service.RecommendationService;
import com.securecommerce.platform.user.entity.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping("/recommendations")
@RequiredArgsConstructor
public class RecommendationController {

    private final RecommendationService recommendationService;

    @GetMapping("/personalized")
    public ResponseEntity<ApiResponse<List<RecommendationResponse>>> getPersonalized(
            @AuthenticationPrincipal User currentUser,
            @RequestParam(defaultValue = "8") int limit) {
        List<RecommendationResponse> list = recommendationService.getPersonalizedRecommendations(currentUser, limit);
        return ResponseEntity.ok(ApiResponse.success("Personalized recommendations retrieved", list));
    }

    @GetMapping("/trending")
    public ResponseEntity<ApiResponse<List<RecommendationResponse>>> getTrending(
            @RequestParam(defaultValue = "8") int limit) {
        List<RecommendationResponse> list = recommendationService.getTrendingProducts(limit);
        return ResponseEntity.ok(ApiResponse.success("Trending products retrieved", list));
    }

    @GetMapping("/popular")
    public ResponseEntity<ApiResponse<List<RecommendationResponse>>> getPopular(
            @RequestParam(required = false) Long categoryId,
            @RequestParam(defaultValue = "8") int limit) {
        List<RecommendationResponse> list = recommendationService.getPopularProducts(categoryId, limit);
        return ResponseEntity.ok(ApiResponse.success("Popular products retrieved", list));
    }

    @GetMapping("/similar/{productId}")
    public ResponseEntity<ApiResponse<List<RecommendationResponse>>> getSimilar(
            @PathVariable Long productId,
            @RequestParam(defaultValue = "6") int limit) {
        List<RecommendationResponse> list = recommendationService.getSimilarProducts(productId, limit);
        return ResponseEntity.ok(ApiResponse.success("Similar products retrieved", list));
    }

    @GetMapping("/frequently-bought-together")
    public ResponseEntity<ApiResponse<List<RecommendationResponse>>> getFrequentlyBoughtTogether(
            @RequestParam List<Long> productIds,
            @RequestParam(defaultValue = "4") int limit) {
        List<RecommendationResponse> list = recommendationService.getFrequentlyBoughtTogether(productIds, limit);
        return ResponseEntity.ok(ApiResponse.success("Frequently bought together recommendations retrieved", list));
    }

    @GetMapping("/recently-viewed")
    public ResponseEntity<ApiResponse<List<RecommendationResponse>>> getRecentlyViewed(
            @AuthenticationPrincipal User currentUser,
            @RequestParam(required = false) List<Long> clientProductIds,
            @RequestParam(defaultValue = "8") int limit) {
        List<RecommendationResponse> list = recommendationService.getRecentlyViewed(currentUser, clientProductIds, limit);
        return ResponseEntity.ok(ApiResponse.success("Recently viewed products retrieved", list));
    }

    @PostMapping("/track")
    public ResponseEntity<ApiResponse<Void>> trackInteraction(
            @AuthenticationPrincipal User currentUser,
            @Valid @RequestBody RecommendationTrackRequest request) {
        recommendationService.trackInteraction(currentUser, request);
        return ResponseEntity.ok(ApiResponse.success("Interaction tracked", null));
    }
}
