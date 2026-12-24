package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudModelEvaluation;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudModelEvaluationRepository extends JpaRepository<FraudModelEvaluation, Long> {
    Optional<FraudModelEvaluation> findByEvaluationId(String evaluationId);
    Optional<FraudModelEvaluation> findFirstByOrderByEvaluatedAtDesc();
    Page<FraudModelEvaluation> findAllByOrderByEvaluatedAtDesc(Pageable pageable);
    boolean existsByEvaluationId(String evaluationId);
}
