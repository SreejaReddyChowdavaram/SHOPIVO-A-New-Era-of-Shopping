package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchPolicy;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudResearchPolicyRepository extends JpaRepository<FraudResearchPolicy, Long> {
    Optional<FraudResearchPolicy> findByPolicyId(String policyId);
    Optional<FraudResearchPolicy> findFirstByActiveTrueOrderByCreatedAtDesc();
    Page<FraudResearchPolicy> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
