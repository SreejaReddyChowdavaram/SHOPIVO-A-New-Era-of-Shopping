package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudResearchSecurityEvent;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;

public interface FraudResearchSecurityEventRepository extends JpaRepository<FraudResearchSecurityEvent, Long> {
    Page<FraudResearchSecurityEvent> findAllByOrderByCreatedAtDesc(Pageable pageable);
    long countByCategory(String category);
    long countByOutcome(String outcome);

    @Query("SELECT e.category, COUNT(e) FROM FraudResearchSecurityEvent e GROUP BY e.category")
    List<Object[]> countGroupByCategory();
}
