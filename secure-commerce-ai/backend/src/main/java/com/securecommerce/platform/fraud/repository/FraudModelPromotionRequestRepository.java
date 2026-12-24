package com.securecommerce.platform.fraud.repository;

import com.securecommerce.platform.fraud.entity.FraudModelPromotionRequest;
import jakarta.persistence.LockModeType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Lock;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.stereotype.Repository;

import java.util.Optional;

@Repository
public interface FraudModelPromotionRequestRepository extends JpaRepository<FraudModelPromotionRequest, Long> {
    Optional<FraudModelPromotionRequest> findByRequestId(String requestId);

    @Lock(LockModeType.PESSIMISTIC_WRITE)
    @Query("SELECT r FROM FraudModelPromotionRequest r WHERE r.requestId = :requestId")
    Optional<FraudModelPromotionRequest> findByRequestIdForUpdate(@Param("requestId") String requestId);

    Page<FraudModelPromotionRequest> findAllByOrderByCreatedAtDesc(Pageable pageable);

    boolean existsByModelIdAndModelVersionAndTargetStatusAndRequestStatus(
            String modelId, String modelVersion, String targetStatus, String requestStatus
    );
}
