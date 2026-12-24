package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudCanaryAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudCanaryAssignmentRepository extends JpaRepository<FraudCanaryAssignment, Long> {
    Optional<FraudCanaryAssignment> findByOrderId(Long orderId);
    long countByAssignedToCanary(boolean assignedToCanary);
}
