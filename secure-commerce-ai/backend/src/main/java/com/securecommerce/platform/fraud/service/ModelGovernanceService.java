package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

public interface ModelGovernanceService {
    Map<String, Object> evaluatePromotionEligibility(String modelId, String evaluationId);
    Map<String, Object> createPromotionRequest(Map<String, Object> payload, String requesterEmail, String ipAddress);
    Map<String, Object> approvePromotionRequest(String requestId, String approverEmail, String notes, String ipAddress);
    Map<String, Object> rejectPromotionRequest(String requestId, String reviewerEmail, String notes, String ipAddress);
    Page<Map<String, Object>> getPromotionRequests(Pageable pageable);
    Map<String, Object> getPromotionRequestDetail(String requestId);
    Page<Map<String, Object>> getGovernanceHistory(Pageable pageable);
}
