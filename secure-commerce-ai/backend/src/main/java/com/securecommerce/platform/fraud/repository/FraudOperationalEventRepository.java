package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudOperationalEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface FraudOperationalEventRepository extends JpaRepository<FraudOperationalEvent, Long> {
    Page<FraudOperationalEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);
    List<FraudOperationalEvent> findTop20ByEventCategoryOrderByCreatedAtDesc(String category);
    long countBySeverityAndIsResolved(String severity, boolean isResolved);
    long countByIsResolved(boolean isResolved);
}
