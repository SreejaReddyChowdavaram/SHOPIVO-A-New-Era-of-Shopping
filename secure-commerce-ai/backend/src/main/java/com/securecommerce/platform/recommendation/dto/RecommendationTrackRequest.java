package com.securecommerce.platform.recommendation.dto;

import com.securecommerce.platform.recommendation.entity.InteractionType;
import com.securecommerce.platform.recommendation.entity.RecommendationType;
import jakarta.validation.constraints.NotNull;

public record RecommendationTrackRequest(
        @NotNull RecommendationType recommendationType,
        @NotNull Long productId,
        @NotNull InteractionType interactionType
) {}
