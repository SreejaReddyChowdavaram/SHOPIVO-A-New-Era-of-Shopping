package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.entity.FraudResearchSecurityEvent;
import com.securecommerce.platform.fraud.repository.FraudResearchSecurityEventRepository;
import com.securecommerce.platform.security.service.RateLimiterService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Duration;
import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResearchSecurityServiceImpl implements ResearchSecurityService {

    private static final Pattern SAFE_ID_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");
    private static final long MAX_RANGE_DAYS = 365L;

    private final FraudResearchSecurityEventRepository securityEventRepository;
    private final RateLimiterService rateLimiterService;

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void recordEvent(
            String category, String eventType, String actorEmail, String operation,
            String resourceType, String resourceRef, String outcome, String reason
    ) {
        String safeReason = reason != null ? (reason.length() > 480 ? reason.substring(0, 480) : reason) : null;
        securityEventRepository.save(FraudResearchSecurityEvent.builder()
                .eventId("SEC-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT))
                .category(category != null ? category : "ADMIN_OPERATION")
                .eventType(eventType != null ? eventType : "RESEARCH_EVENT")
                .actorRef(sha256Short(actorEmail))
                .operation(operation != null ? operation : "UNKNOWN")
                .resourceType(resourceType)
                .resourceRef(resourceRef)
                .outcome(outcome != null ? outcome : "SUCCESS")
                .correlationId(UUID.randomUUID().toString())
                .reason(safeReason)
                .build());
    }

    @Override
    public Map<String, Object> getSecurityOverview() {
        long total = securityEventRepository.count();
        Map<String, Integer> byCat = new LinkedHashMap<>();
        for (Object[] row : securityEventRepository.countGroupByCategory()) {
            byCat.put(String.valueOf(row[0]), row[1] instanceof Number n ? n.intValue() : 0);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("totalSecurityEvents", total);
        res.put("accessDeniedCount", byCat.getOrDefault("ACCESS_DENIED", 0) + byCat.getOrDefault("AUTHORIZATION_FAILURE", 0));
        res.put("exportEventsCount", byCat.getOrDefault("EXPORT_COMPLETED", 0) + byCat.getOrDefault("EXPORT_FAILED", 0));
        res.put("validationFailuresCount", byCat.getOrDefault("VALIDATION_FAILURE", 0));
        res.put("rateLimitEventsCount", byCat.getOrDefault("RATE_LIMIT_EXCEEDED", 0));
        res.put("adminOperationsCount", byCat.getOrDefault("ADMIN_OPERATION", 0));
        res.put("categoryDistribution", byCat);
        res.put("controlsStatus", Map.of(
                "adminAuthorization", "ENFORCED_BACKEND_PREAUTHORIZE_AND_URL",
                "securityHeaders", "ENFORCED_CSP_NOSNIFF_FRAME_DENY_REFERRER",
                "exportProtection", "ENFORCED_BOUNDED_CSV_INJECTION_SAFE_PII_STRIPPED",
                "inputValidation", "ENFORCED_ID_PATTERN_DATE_AND_PAGE_BOUNDS",
                "rateLimiting", rateLimiterService.isEnabled() ? "ENFORCED_FIXED_WINDOW_RESEARCH_LIMIT" : "CONFIGURED_DISABLED"
        ));
        res.put("mlSafetyStatus", Map.of(
                "fraudRuleEngine", "ACTIVE",
                "mlScoring", "INACTIVE",
                "offlineMlResearch", "AVAILABLE",
                "liveMl", "DISABLED",
                "shadowMl", "DISABLED",
                "canaryMl", "DISABLED",
                "hybridMl", "DISABLED"
        ));
        return res;
    }

    @Override
    public Page<Map<String, Object>> getSecurityEvents(
            String category, String outcome, String resourceType,
            Instant startDate, Instant endDate, Pageable pageable
    ) {
        if (startDate != null && endDate != null) {
            if (startDate.isAfter(endDate)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate cannot be after endDate.");
            }
            if (Duration.between(startDate, endDate).toDays() > MAX_RANGE_DAYS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date range cannot exceed " + MAX_RANGE_DAYS + " days.");
            }
        }

        List<FraudResearchSecurityEvent> all = securityEventRepository
                .findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500))
                .getContent();

        List<Map<String, Object>> filtered = all.stream()
                .filter(e -> category == null || category.isBlank() || category.trim().equalsIgnoreCase(e.getCategory()))
                .filter(e -> outcome == null || outcome.isBlank() || outcome.trim().equalsIgnoreCase(e.getOutcome()))
                .filter(e -> resourceType == null || resourceType.isBlank() || resourceType.trim().equalsIgnoreCase(e.getResourceType()))
                .filter(e -> startDate == null || (e.getCreatedAt() != null && !e.getCreatedAt().isBefore(startDate)))
                .filter(e -> endDate == null || (e.getCreatedAt() != null && !e.getCreatedAt().isAfter(endDate)))
                .map(this::toEventDto)
                .toList();

        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        List<Map<String, Object>> content = start >= filtered.size() ? List.of() : filtered.subList(start, end);
        return new PageImpl<>(content, pageable, filtered.size());
    }

    @Override
    public List<Map<String, Object>> getSecurityAuditFindings() {
        return List.of(
                Map.of(
                        "findingId", "SEC-AUD-01",
                        "riskLevel", "LOW",
                        "status", "MITIGATED",
                        "description", "Explicit HTTP security headers (X-Content-Type-Options, X-Frame-Options, Referrer-Policy, Permissions-Policy) enforced in SecurityConfig.",
                        "recommendedAction", "Keep headers active and review CSP policies on frontend asset updates."
                ),
                Map.of(
                        "findingId", "SEC-AUD-02",
                        "riskLevel", "MEDIUM",
                        "status", "MITIGATED",
                        "description", "Research export endpoints apply strict ID regex validation, bounded row limits, PII stripping, and CSV formula-injection neutralization.",
                        "recommendedAction", "Monitor EXPORT_COMPLETED and EXPORT_FAILED security events."
                ),
                Map.of(
                        "findingId", "SEC-AUD-03",
                        "riskLevel", "MEDIUM",
                        "status", "MITIGATED",
                        "description", "Expensive research operations protected by fixed-window RateLimiterService research bucket.",
                        "recommendedAction", "Consider distributed Redis rate-limiter if deploying multi-instance horizontal replicas."
                ),
                Map.of(
                        "findingId", "SEC-AUD-04",
                        "riskLevel", "LOW",
                        "status", "MITIGATED",
                        "description", "AccessDeniedHandler records AUTHORIZATION_FAILURE events for non-admin access attempts to /admin/fraud/**.",
                        "recommendedAction", "Review ACCESS_DENIED counts periodically in Tab 19."
                )
        );
    }

    @Override
    public void enforceResearchRateLimit(String actorKey, String operation) {
        var result = rateLimiterService.checkResearchOpLimit(actorKey != null ? actorKey : "anonymous");
        if (!result.isAllowed()) {
            recordEvent("RATE_LIMIT_EXCEEDED", "RESEARCH_RATE_LIMIT", actorKey, operation,
                    "RATE_LIMIT", operation, "DENIED", "Retry after " + result.getRetryAfterSeconds() + "s");
            throw new ResponseStatusException(HttpStatus.TOO_MANY_REQUESTS,
                    "Research operation rate limit exceeded. Retry after " + result.getRetryAfterSeconds() + " seconds.");
        }
    }

    @Override
    public String sanitizeCsvCell(String value) {
        if (value == null) return "";
        String trimmed = value.replace("\r", " ").replace("\n", " ");
        if (!trimmed.isEmpty()) {
            char first = trimmed.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t') {
                return "'" + trimmed;
            }
        }
        return trimmed;
    }

    @Override
    public void validateSafeId(String id, String fieldName) {
        if (id == null || !SAFE_ID_PATTERN.matcher(id.trim()).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + fieldName + " identifier.");
        }
    }

    private Map<String, Object> toEventDto(FraudResearchSecurityEvent e) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("eventId", e.getEventId());
        m.put("category", e.getCategory());
        m.put("eventType", e.getEventType());
        m.put("actorRef", e.getActorRef());
        m.put("operation", e.getOperation());
        m.put("resourceType", e.getResourceType());
        m.put("resourceRef", e.getResourceRef());
        m.put("outcome", e.getOutcome());
        m.put("correlationId", e.getCorrelationId());
        m.put("reason", e.getReason());
        m.put("createdAt", e.getCreatedAt());
        return m;
    }

    private static String sha256Short(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest((input == null ? "system" : input).getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (int i = 0; i < 8 && i < hash.length; i++) {
                hex.append(String.format("%02x", hash[i]));
            }
            return hex.toString();
        } catch (Exception ex) {
            return "sys";
        }
    }
}
