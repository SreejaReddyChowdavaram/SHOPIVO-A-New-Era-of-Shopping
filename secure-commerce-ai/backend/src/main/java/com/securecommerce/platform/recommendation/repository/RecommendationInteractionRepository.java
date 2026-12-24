package com.securecommerce.platform.recommendation.repository;

import com.securecommerce.platform.recommendation.entity.InteractionType;
import com.securecommerce.platform.recommendation.entity.RecommendationInteraction;
import com.securecommerce.platform.recommendation.entity.RecommendationType;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface RecommendationInteractionRepository extends JpaRepository<RecommendationInteraction, Long> {

    long countByInteractionType(InteractionType interactionType);

    long countByRecommendationTypeAndInteractionType(RecommendationType recommendationType, InteractionType interactionType);

    @Query("SELECT ri.productId, COUNT(ri) " +
           "FROM RecommendationInteraction ri " +
           "WHERE ri.interactionType = :interactionType " +
           "GROUP BY ri.productId " +
           "ORDER BY COUNT(ri) DESC")
    List<Object[]> findTopInteractedProducts(@Param("interactionType") InteractionType interactionType, Pageable pageable);
}
