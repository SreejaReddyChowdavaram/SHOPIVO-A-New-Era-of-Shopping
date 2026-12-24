package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudDatasetVersion;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

@Repository
public interface FraudDatasetVersionRepository extends JpaRepository<FraudDatasetVersion, Long> {
    Optional<FraudDatasetVersion> findByDatasetVersion(String datasetVersion);
    Page<FraudDatasetVersion> findAllByOrderByCreatedAtDesc(Pageable pageable);
    boolean existsByDatasetVersion(String datasetVersion);

    @Query("SELECT d.readinessStatus, COUNT(d) FROM FraudDatasetVersion d GROUP BY d.readinessStatus")
    List<Object[]> countGroupByReadinessStatus();

    @Query("SELECT d.leakageStatus, COUNT(d) FROM FraudDatasetVersion d GROUP BY d.leakageStatus")
    List<Object[]> countGroupByLeakageStatus();

    @Query("SELECT COALESCE(SUM(d.eligibleCount), 0) FROM FraudDatasetVersion d")
    long sumEligibleRows();
}
