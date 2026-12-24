package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudModelGovernanceAudit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudModelGovernanceAuditRepository extends JpaRepository<FraudModelGovernanceAudit, Long> {
    Page<FraudModelGovernanceAudit> findByModelIdOrderByCreatedAtDesc(String modelId, Pageable pageable);
    Page<FraudModelGovernanceAudit> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
