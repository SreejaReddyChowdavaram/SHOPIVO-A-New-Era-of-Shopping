package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Map;

public interface ModelLifecycleGovernanceService {
    Page<Map<String, Object>> listModels(Pageable pageable);
    Page<Map<String, Object>> getModelHistory(String modelId, Pageable pageable);
    Map<String, Object> getValidationEvidence(String modelId);
    Map<String, Object> submitForValidation(String modelId, Map<String, Object> payload, String adminId, String correlationId);
    Map<String, Object> approveModel(String modelId, String notes, String adminId, String correlationId);
    Map<String, Object> rejectModel(String modelId, String reason, String adminId, String correlationId);
    Map<String, Object> archiveModel(String modelId, String reason, String adminId, String correlationId);
    Map<String, Object> compareCandidates(List<String> modelIds);
    Map<String, Object> getGovernanceStats();
}
