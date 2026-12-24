package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudTrustedLabelHistory;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudTrustedLabelHistoryRepository extends JpaRepository<FraudTrustedLabelHistory, Long> {
    Page<FraudTrustedLabelHistory> findByLabelIdOrderByLabelVersionDescChangedAtDesc(Long labelId, Pageable pageable);
    List<FraudTrustedLabelHistory> findByLabelIdOrderByLabelVersionDescChangedAtDesc(Long labelId);
}
