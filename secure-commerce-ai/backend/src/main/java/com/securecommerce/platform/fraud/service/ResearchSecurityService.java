package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public interface ResearchSecurityService {
    void recordEvent(
            String category, String eventType, String actorEmail, String operation,
            String resourceType, String resourceRef, String outcome, String reason
    );
    Map<String, Object> getSecurityOverview();
    Page<Map<String, Object>> getSecurityEvents(
            String category, String outcome, String resourceType,
            Instant startDate, Instant endDate, Pageable pageable
    );
    List<Map<String, Object>> getSecurityAuditFindings();
    void enforceResearchRateLimit(String actorKey, String operation);
    String sanitizeCsvCell(String value);
    void validateSafeId(String id, String fieldName);
}
