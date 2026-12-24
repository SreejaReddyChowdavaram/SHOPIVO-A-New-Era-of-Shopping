package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.AlertSeverity;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome;
import com.securecommerce.platform.fraud.entity.FraudAlert;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.time.Instant;
import java.util.Collection;
import java.util.List;
import java.util.Optional;

@Repository
public interface FraudAlertRepository extends JpaRepository<FraudAlert, Long> {

    Page<FraudAlert> findByStatus(AlertStatus status, Pageable pageable);

    Page<FraudAlert> findBySeverity(AlertSeverity severity, Pageable pageable);

    Page<FraudAlert> findByStatusAndSeverity(AlertStatus status, AlertSeverity severity, Pageable pageable);

    List<FraudAlert> findByUserIdOrderByCreatedAtDesc(Long userId, Pageable pageable);

    long countByStatus(AlertStatus status);

    long countBySeverity(AlertSeverity severity);

    long countByUserIdAndStatus(Long userId, AlertStatus status);

    long countByAdjudicationOutcome(FraudAdjudicationOutcome outcome);

    boolean existsByOrderIdAndStatusIn(Long orderId, Collection<AlertStatus> statuses);

    Optional<FraudAlert> findFirstByOrderIdAndStatusIn(Long orderId, Collection<AlertStatus> statuses);

    Optional<FraudAlert> findFirstByOrderIdOrderByCreatedAtDesc(Long orderId);

    List<FraudAlert> findByOrderId(Long orderId);

    @Query("SELECT fa.alertType, COUNT(fa) FROM FraudAlert fa GROUP BY fa.alertType")
    List<Object[]> countByAlertTypeGrouped();

    @Query("SELECT fa FROM FraudAlert fa LEFT JOIN FETCH fa.user LEFT JOIN FETCH fa.order LEFT JOIN FETCH fa.resolvedBy LEFT JOIN FETCH fa.adjudicatedBy WHERE fa.id = :id")
    FraudAlert findWithDetailsById(@Param("id") Long id);

    @Query("SELECT fa FROM FraudAlert fa LEFT JOIN FETCH fa.user LEFT JOIN FETCH fa.order LEFT JOIN FETCH fa.resolvedBy LEFT JOIN FETCH fa.adjudicatedBy " +
            "WHERE (:status IS NULL OR fa.status = :status) " +
            "AND (:severity IS NULL OR fa.severity = :severity) " +
            "ORDER BY fa.createdAt DESC")
    Page<FraudAlert> findFiltered(
            @Param("status") AlertStatus status,
            @Param("severity") AlertSeverity severity,
            Pageable pageable
    );

    @Query("SELECT fa FROM FraudAlert fa LEFT JOIN FETCH fa.user LEFT JOIN FETCH fa.order LEFT JOIN FETCH fa.resolvedBy LEFT JOIN FETCH fa.adjudicatedBy " +
            "WHERE (:status IS NULL OR fa.status = :status) " +
            "AND (:severity IS NULL OR fa.severity = :severity) " +
            "AND (:startDate IS NULL OR fa.createdAt >= :startDate) " +
            "AND (:endDate IS NULL OR fa.createdAt <= :endDate) " +
            "ORDER BY fa.createdAt DESC")
    Page<FraudAlert> findFilteredAdvanced(
            @Param("status") AlertStatus status,
            @Param("severity") AlertSeverity severity,
            @Param("startDate") Instant startDate,
            @Param("endDate") Instant endDate,
            Pageable pageable
    );

    List<FraudAlert> findTop10ByOrderByCreatedAtDesc();

    List<FraudAlert> findTop10ByAdjudicatedAtIsNotNullOrderByAdjudicatedAtDesc();

    @Query("SELECT COALESCE(fa.labelMaturity, 'NOT_REVIEWED'), COUNT(fa) FROM FraudAlert fa GROUP BY fa.labelMaturity")
    List<Object[]> countByLabelMaturityGrouped();

    @Query("SELECT fa.adjudicationOutcome, COUNT(fa) FROM FraudAlert fa GROUP BY fa.adjudicationOutcome")
    List<Object[]> countByAdjudicationOutcomeGrouped();

    @Query("SELECT COUNT(fa) FROM FraudAlert fa WHERE fa.adjudicationOutcome <> com.securecommerce.platform.fraud.entity.FraudAdjudicationOutcome.UNVERIFIED AND (fa.evidenceReference IS NULL OR TRIM(fa.evidenceReference) = '')")
    long countAdjudicatedMissingEvidence();

    @Query("SELECT COUNT(fa) FROM FraudAlert fa WHERE fa.order IS NULL")
    long countAlertsMissingOrder();

    @Query("SELECT fa FROM FraudAlert fa WHERE fa.createdAt >= :since ORDER BY fa.createdAt DESC")
    List<FraudAlert> findCreatedSince(@Param("since") Instant since, Pageable pageable);

    @Query("SELECT fa.severity, fa.adjudicationOutcome, COUNT(fa) FROM FraudAlert fa GROUP BY fa.severity, fa.adjudicationOutcome")
    List<Object[]> countBySeverityAndOutcomeGrouped();
}
