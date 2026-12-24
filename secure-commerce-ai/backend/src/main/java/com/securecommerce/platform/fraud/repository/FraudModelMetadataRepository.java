package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudModelMetadata;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FraudModelMetadataRepository extends JpaRepository<FraudModelMetadata, Long> {
    Optional<FraudModelMetadata> findByModelId(String modelId);
    List<FraudModelMetadata> findByStatusOrderByCreatedAtDesc(String status);
    Optional<FraudModelMetadata> findFirstByStatusOrderByUpdatedAtDesc(String status);
    Page<FraudModelMetadata> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByGovernanceStatus(String governanceStatus);
    List<FraudModelMetadata> findByGovernanceStatusInOrderByCreatedAtDesc(List<String> statuses);

    @Query("SELECT COALESCE(m.governanceStatus, 'DRAFT'), COUNT(m) FROM FraudModelMetadata m GROUP BY m.governanceStatus")
    List<Object[]> countGroupByGovernanceStatus();

    @Query("SELECT COALESCE(m.status, 'INACTIVE'), COUNT(m) FROM FraudModelMetadata m GROUP BY m.status")
    List<Object[]> countGroupByRuntimeStatus();
}
