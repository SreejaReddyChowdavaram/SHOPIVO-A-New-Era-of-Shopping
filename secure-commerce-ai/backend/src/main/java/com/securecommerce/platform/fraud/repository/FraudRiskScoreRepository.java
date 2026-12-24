package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudRiskScore;
import com.securecommerce.platform.fraud.entity.RiskLevel;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.List;
import java.util.Optional;

@Repository
public interface FraudRiskScoreRepository extends JpaRepository<FraudRiskScore, Long> {

    Optional<FraudRiskScore> findFirstByOrderIdOrderByEvaluatedAtDesc(Long orderId);

    Optional<FraudRiskScore> findByOrderId(Long orderId);

    List<FraudRiskScore> findByUserIdOrderByEvaluatedAtDesc(Long userId, Pageable pageable);

    Page<FraudRiskScore> findByRiskLevel(RiskLevel riskLevel, Pageable pageable);

    long countByRiskLevel(RiskLevel riskLevel);

    long countByEvaluatedAtAfter(Instant after);

    @Query("SELECT AVG(f.riskScore) FROM FraudRiskScore f")
    Double getAverageRiskScore();

    @Query("SELECT f FROM FraudRiskScore f LEFT JOIN FETCH f.order LEFT JOIN FETCH f.user WHERE f.order.id = :orderId")
    Optional<FraudRiskScore> findWithDetailsByOrderId(@Param("orderId") Long orderId);

    @Query("SELECT f FROM FraudRiskScore f LEFT JOIN FETCH f.order LEFT JOIN FETCH f.user ORDER BY f.evaluatedAt DESC")
    List<FraudRiskScore> findRecentEvaluations(Pageable pageable);

    List<FraudRiskScore> findTop10ByOrderByRiskScoreDescEvaluatedAtDesc();

    @Query("SELECT COUNT(DISTINCT f.order.id) FROM FraudRiskScore f WHERE f.order IS NOT NULL")
    long countDistinctOrderIds();

    @Query("SELECT COUNT(f) FROM FraudRiskScore f WHERE f.riskFactors IS NULL OR TRIM(f.riskFactors) = ''")
    long countMissingRiskFactors();

    @Query("SELECT COUNT(f) FROM FraudRiskScore f WHERE f.evaluatedAt IS NULL")
    long countMissingEvaluatedAt();

    @Query("SELECT COUNT(f) FROM FraudRiskScore f WHERE f.order IS NULL")
    long countMissingOrder();

    @Query("SELECT f FROM FraudRiskScore f LEFT JOIN FETCH f.order WHERE f.evaluatedAt >= :since ORDER BY f.evaluatedAt DESC")
    List<FraudRiskScore> findRecentSince(@Param("since") Instant since, Pageable pageable);
}
