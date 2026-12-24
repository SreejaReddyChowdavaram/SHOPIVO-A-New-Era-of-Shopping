package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

@Repository
public interface FraudAuditLogRepository extends JpaRepository<FraudAuditLog, Long> {
    Page<FraudAuditLog> findAllByOrderByCreatedAtDesc(Pageable pageable);
}
