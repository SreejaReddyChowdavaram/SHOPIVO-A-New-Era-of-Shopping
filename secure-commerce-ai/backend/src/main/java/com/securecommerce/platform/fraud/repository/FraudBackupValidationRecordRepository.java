package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudBackupValidationRecord;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;

public interface FraudBackupValidationRecordRepository extends JpaRepository<FraudBackupValidationRecord, Long> {
    Page<FraudBackupValidationRecord> findAllByOrderByCreatedAtDesc(Pageable pageable);
    Optional<FraudBackupValidationRecord> findTopByBackupSourceOrderByCreatedAtDesc(String backupSource);
    long countByValidationStatus(String validationStatus);
}
