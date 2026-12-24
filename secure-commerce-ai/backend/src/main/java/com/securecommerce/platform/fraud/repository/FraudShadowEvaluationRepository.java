package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudShadowEvaluation;
import com.securecommerce.platform.fraud.entity.ShadowEvaluationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;

@Repository
public interface FraudShadowEvaluationRepository
        extends JpaRepository<FraudShadowEvaluation, Long>, JpaSpecificationExecutor<FraudShadowEvaluation> {

    Page<FraudShadowEvaluation> findAllByOrderByEvaluatedAtDesc(Pageable pageable);

    List<FraudShadowEvaluation> findTop20ByOrderByScoreDisagreementDesc();

    List<FraudShadowEvaluation> findTop20ByOrderByEvaluatedAtDesc();

    boolean existsByOrderIdAndEvaluationStatus(Long orderId, ShadowEvaluationStatus status);

    boolean existsByOrderIdAndModelIdAndModelVersionAndEvaluationStatus(
            Long orderId, String modelId, String modelVersion, ShadowEvaluationStatus status
    );

    long countByEvaluationStatus(ShadowEvaluationStatus status);

    long countByEvaluationStatusAndAgreement(ShadowEvaluationStatus status, Boolean agreement);

    long countByEvaluationStatusAndDisagreementType(ShadowEvaluationStatus status, String disagreementType);

    @Query("SELECT AVG(s.scoreDisagreement) FROM FraudShadowEvaluation s WHERE s.evaluationStatus = 'COMPLETED'")
    Double getAverageScoreDisagreement();

    @Query("SELECT AVG(s.inferenceTimeMs) FROM FraudShadowEvaluation s WHERE s.evaluationStatus = 'COMPLETED'")
    Double getAverageInferenceTimeMs();

    long countByScoreDisagreementLessThanEqual(int maxDisagreement);

    @Query("SELECT s.inferenceTimeMs FROM FraudShadowEvaluation s WHERE s.evaluationStatus = com.securecommerce.platform.fraud.entity.ShadowEvaluationStatus.COMPLETED AND s.inferenceTimeMs IS NOT NULL ORDER BY s.inferenceTimeMs ASC")
    List<Long> findCompletedLatencies(Pageable pageable);
}
