package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResearchInsightServiceImpl implements ResearchInsightService {

    private static final String RULE_VERSION = "1.0.0";
    private static final List<Map<String, Object>> RULE_CATALOG = List.of(
            ruleDef("INS-R01", "Insufficient Dataset Readiness", "DATASET", "HIGH", "Collect additional adjudicated fraud and legitimate cases."),
            ruleDef("INS-R02", "Dataset Leakage Failure", "DATASET", "CRITICAL", "Remove post-event features or overlapping customer groups."),
            ruleDef("INS-R03", "Missing Trusted Labels", "DATASET", "MEDIUM", "Record verified fraud and legitimate adjudications."),
            ruleDef("INS-R04", "Failed Experiment Run", "EXPERIMENT", "HIGH", "Inspect failure reason and retry only if retryEligible is true."),
            ruleDef("INS-R05", "Model Pending Validation or Rejected", "MODEL", "MEDIUM", "Review model validation evidence in Model Governance."),
            ruleDef("INS-R06", "Blocked Governance Assessment", "GOVERNANCE", "CRITICAL", "Remediate critical or high-severity quality-gate failures."),
            ruleDef("INS-R07", "Open Monitoring Alert", "MONITORING", "HIGH", "Inspect drift/data-quality monitoring snapshot and resolve alert."),
            ruleDef("INS-R08", "Incomplete Reproducibility Evidence Bundle", "REPRODUCIBILITY", "MEDIUM", "Generate missing runs/reports to complete the evidence bundle.")
    );

    private final FraudResearchInsightRepository insightRepository;
    private final FraudResearchInsightHistoryRepository historyRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudTrustedLabelRepository labelRepository;
    private final FraudExperimentRunRepository runRepository;
    private final FraudModelMetadataRepository modelMetadataRepository;
    private final FraudResearchGovernanceAssessmentRepository assessmentRepository;
    private final FraudMlMonitoringAlertRepository monitoringAlertRepository;
    private final FraudResearchEvidenceBundleRepository bundleRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public synchronized Map<String, Object> generateInsights(String adminEmail, String ipAddress) {
        long t0 = System.nanoTime();
        String actor = sha256Short(adminEmail);
        List<CandidateInsight> candidates = new ArrayList<>();

        // 1. Dataset insights (bounded scan)
        for (FraudDatasetVersion d : datasetVersionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if ("FAILED".equalsIgnoreCase(d.getLeakageStatus())) {
                candidates.add(new CandidateInsight("INS-R02", "DATASET", "Leakage failure on dataset " + d.getDatasetVersion(),
                        "Observed leakageStatus=FAILED on dataset " + d.getDatasetVersion() + ".",
                        "Dataset violates point-in-time or group separation constraints.",
                        "Remove post-event features or overlapping customer groups.",
                        "CRITICAL", List.of(d.getDatasetVersion()), Map.of("datasetVersion", d.getDatasetVersion())));
            } else if (d.getEligibleCount() < 30 || !"READY".equalsIgnoreCase(d.getReadinessStatus())) {
                candidates.add(new CandidateInsight("INS-R01", "DATASET", "Dataset " + d.getDatasetVersion() + " not ready",
                        "Observed eligibleCount=" + d.getEligibleCount() + ", readinessStatus=" + d.getReadinessStatus() + ".",
                        "Dataset sample size or readiness criteria are insufficient for reliable ML evaluation.",
                        "Collect additional adjudicated fraud and legitimate cases.",
                        "HIGH", List.of(d.getDatasetVersion()), Map.of("datasetVersion", d.getDatasetVersion())));
            }
        }

        if (labelRepository.count() == 0) {
            candidates.add(new CandidateInsight("INS-R03", "DATASET", "Zero trusted fraud labels recorded",
                    "Observed 0 records in fraud_trusted_labels.",
                    "Supervised ML evaluation and paired rule-vs-ML comparisons remain blocked.",
                    "Collect genuine adjudicated fraud and legitimate cases.",
                    "MEDIUM", List.of("fraud_trusted_labels:0"), Map.of("entity", "trusted_labels")));
        }

        // 2. Experiment run failures
        for (FraudExperimentRun r : runRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if ("FAILED".equalsIgnoreCase(r.getStatus()) || "VALIDATION_FAILED".equalsIgnoreCase(r.getStatus())) {
                candidates.add(new CandidateInsight("INS-R04", "EXPERIMENT", "Experiment run " + r.getRunId() + " failed",
                        "Observed run status=" + r.getStatus() + " for algorithm " + r.getAlgorithm() + ".",
                        "Experiment run failed to produce verified evaluation artifacts.",
                        "Inspect failure category and retry if retryEligible is true.",
                        "HIGH", List.of(r.getRunId()), Map.of("runId", r.getRunId(), "datasetVersion", r.getDatasetVersion())));
            }
        }

        // 3. Model governance
        for (FraudModelMetadata m : modelMetadataRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (List.of("PENDING_VALIDATION", "REJECTED").contains(m.getGovernanceStatus())) {
                candidates.add(new CandidateInsight("INS-R05", "MODEL", "Model " + m.getModelId() + " is " + m.getGovernanceStatus(),
                        "Observed model governanceStatus=" + m.getGovernanceStatus() + ", runtime status=" + m.getStatus() + ".",
                        "Model has not passed research governance approval.",
                        "Review validation evidence and complete governance checks.",
                        "MEDIUM", List.of(m.getModelId()), Map.of("modelId", m.getModelId())));
            }
        }

        // 4. Governance assessments
        for (FraudResearchGovernanceAssessment a : assessmentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if ("BLOCKED".equalsIgnoreCase(a.getDecisionStatus())) {
                candidates.add(new CandidateInsight("INS-R06", "GOVERNANCE", "Governance assessment " + a.getAssessmentId() + " BLOCKED",
                        "Observed decisionStatus=BLOCKED on dataset " + a.getDatasetVersion() + ".",
                        "Critical or high-severity quality gates failed.",
                        "Remediate failed quality gates before progressing research review.",
                        "CRITICAL", List.of(a.getAssessmentId()), Map.of("assessmentId", a.getAssessmentId(), "datasetVersion", a.getDatasetVersion())));
            }
        }

        // 5. Monitoring open alerts
        for (FraudMlMonitoringAlert al : monitoringAlertRepository.findByStatusOrderByCreatedAtDesc("OPEN", PageRequest.of(0, 50)).getContent()) {
            candidates.add(new CandidateInsight("INS-R07", "MONITORING", "Open monitoring alert " + al.getAlertId(),
                    "Observed OPEN monitoring alert (" + al.getSeverity() + "): " + al.getTitle() + ".",
                    "Data quality or drift monitoring raised an unresolved advisory alert.",
                    "Inspect monitoring run and acknowledge or resolve the alert.",
                    "HIGH", List.of(al.getAlertId()), Map.of("alertId", al.getAlertId())));
        }

        // 6. Reproducibility evidence bundles
        for (FraudResearchEvidenceBundle b : bundleRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 50)).getContent()) {
            if ("INCOMPLETE_EVIDENCE".equalsIgnoreCase(b.getCompletenessStatus())) {
                candidates.add(new CandidateInsight("INS-R08", "REPRODUCIBILITY", "Incomplete evidence bundle " + b.getBundleId(),
                        "Observed completenessStatus=INCOMPLETE_EVIDENCE for dataset " + b.getDatasetVersion() + ".",
                        "Missing artifacts prevent complete independent reproduction verification.",
                        "Generate missing runs/reports and rebuild the evidence bundle.",
                        "MEDIUM", List.of(b.getBundleId()), Map.of("bundleId", b.getBundleId(), "datasetVersion", b.getDatasetVersion())));
            }
        }

        // Batch-load existing insights by dedupKey in a single query (eliminates N+1 lookups)
        Map<String, FraudResearchInsight> existingMap = new LinkedHashMap<>();
        if (!candidates.isEmpty()) {
            List<String> keys = candidates.stream().map(CandidateInsight::dedupKey).distinct().toList();
            insightRepository.findByDedupKeyIn(keys).forEach(i -> existingMap.put(i.getDedupKey(), i));
        }

        Instant now = Instant.now();
        List<FraudResearchInsight> toSave = new ArrayList<>();
        List<FraudResearchInsightHistory> histToSave = new ArrayList<>();

        for (CandidateInsight c : candidates) {
            FraudResearchInsight existing = existingMap.get(c.dedupKey());
            if (existing != null) {
                int nextCount = existing.getOccurrenceCount() + 1;
                existing.setOccurrenceCount(nextCount);
                existing.setLastDetectedAt(now);
                existing.setObservedFacts(c.observedFacts);
                existing.setPriority(computePriority(c.severity, nextCount));
                toSave.add(existing);
            } else {
                String insightId = "INS-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
                FraudResearchInsight created = FraudResearchInsight.builder()
                        .insightId(insightId)
                        .dedupKey(c.dedupKey())
                        .category(c.category)
                        .title(c.title)
                        .observedFacts(c.observedFacts)
                        .systemInterpretation(c.systemInterpretation)
                        .recommendedAction(c.recommendedAction)
                        .severity(c.severity)
                        .priority(computePriority(c.severity, 1))
                        .status("ACTIVE")
                        .ruleId(c.ruleId)
                        .ruleVersion(RULE_VERSION)
                        .confidenceClassification("HIGH_EVIDENCE")
                        .evidenceRefsJson(toJson(c.evidenceRefs))
                        .relatedEntitiesJson(toJson(c.relatedEntities))
                        .occurrenceCount(1)
                        .firstDetectedAt(now)
                        .lastDetectedAt(now)
                        .updatedBy(actor)
                        .build();
                existingMap.put(c.dedupKey(), created);
                toSave.add(created);
                histToSave.add(FraudResearchInsightHistory.builder()
                        .insightId(insightId)
                        .previousStatus(null)
                        .newStatus("ACTIVE")
                        .actionType("DETECTED")
                        .actorRef(actor)
                        .reason("Detected by deterministic rule " + c.ruleId)
                        .ruleVersion(RULE_VERSION)
                        .build());
            }
        }

        if (!toSave.isEmpty()) insightRepository.saveAll(toSave);
        if (!histToSave.isEmpty()) historyRepository.saveAll(histToSave);

        double durationMs = Math.round((System.nanoTime() - t0) / 1_000_000.0 * 100.0) / 100.0;
        recordAudit("RESEARCH_INSIGHTS_GENERATED", "Batch-evaluated insight rules; processed=" + candidates.size() + " in " + durationMs + "ms", adminEmail, ipAddress);
        return Map.of(
                "advisoryOnly", true,
                "liveMlActive", false,
                "processedInsights", candidates.size(),
                "totalStoredInsights", insightRepository.count(),
                "durationMs", durationMs
        );
    }

    private record CandidateInsight(
            String ruleId, String category, String title, String observedFacts, String systemInterpretation,
            String recommendedAction, String severity, List<String> evidenceRefs, Map<String, Object> relatedEntities
    ) {
        String dedupKey() {
            String entityKey = String.valueOf(relatedEntities.values().stream().findFirst().orElse("global"));
            return ruleId + ":" + category + ":" + entityKey;
        }
    }

    @Override
    public Page<Map<String, Object>> getInsights(String category, String severity, String status, String search, Pageable pageable) {
        List<FraudResearchInsight> all = insightRepository.findAllByOrderByLastDetectedAtDesc(PageRequest.of(0, 500)).getContent();
        String q = search != null ? search.trim().toLowerCase(Locale.ROOT) : "";

        List<Map<String, Object>> filtered = all.stream()
                .filter(i -> category == null || category.isBlank() || category.trim().equalsIgnoreCase(i.getCategory()))
                .filter(i -> severity == null || severity.isBlank() || severity.trim().equalsIgnoreCase(i.getSeverity()))
                .filter(i -> status == null || status.isBlank() || status.trim().equalsIgnoreCase(i.getStatus()))
                .filter(i -> q.isEmpty()
                        || i.getTitle().toLowerCase(Locale.ROOT).contains(q)
                        || i.getInsightId().toLowerCase(Locale.ROOT).contains(q)
                        || i.getRuleId().toLowerCase(Locale.ROOT).contains(q))
                .map(this::toInsightDto)
                .toList();

        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        List<Map<String, Object>> pageContent = start >= filtered.size() ? List.of() : filtered.subList(start, end);
        return new PageImpl<>(pageContent, pageable, filtered.size());
    }

    @Override
    public Map<String, Object> getOverview() {
        long active = insightRepository.countByStatus("ACTIVE");
        long acknowledged = insightRepository.countByStatus("ACKNOWLEDGED");
        long resolved = insightRepository.countByStatus("RESOLVED");
        long dismissed = insightRepository.countByStatus("DISMISSED");
        long critical = insightRepository.countByStatusAndSeverity("ACTIVE", "CRITICAL");
        long high = insightRepository.countByStatusAndSeverity("ACTIVE", "HIGH");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("liveMlActive", false);
        res.put("totalInsights", insightRepository.count());
        res.put("activeInsights", active);
        res.put("acknowledgedInsights", acknowledged);
        res.put("resolvedInsights", resolved);
        res.put("dismissedInsights", dismissed);
        res.put("criticalActiveInsights", critical);
        res.put("highActiveInsights", high);
        res.put("priorityMethodology", "Deterministic mapping: CRITICAL->P0, HIGH->P1 (P0 if occurrenceCount>=5), MEDIUM->P2 (P1 if occurrenceCount>=3), LOW/INFO->P3.");
        return res;
    }

    @Override
    public Map<String, Object> getInsightDetail(String insightId) {
        FraudResearchInsight i = findOrThrow(insightId);
        Map<String, Object> dto = toInsightDto(i);
        dto.put("history", historyRepository.findByInsightIdOrderByChangedAtDesc(insightId, PageRequest.of(0, 50))
                .getContent().stream().map(this::toHistoryDto).toList());
        return dto;
    }

    @Override
    @Transactional
    public Map<String, Object> acknowledgeInsight(String insightId, String reason, String adminEmail, String ipAddress) {
        return transition(insightId, "ACKNOWLEDGED", "ACKNOWLEDGED", reason, adminEmail, ipAddress, false);
    }

    @Override
    @Transactional
    public Map<String, Object> resolveInsight(String insightId, String reason, String adminEmail, String ipAddress) {
        return transition(insightId, "RESOLVED", "RESOLVED", reason, adminEmail, ipAddress, false);
    }

    @Override
    @Transactional
    public Map<String, Object> dismissInsight(String insightId, String reason, String adminEmail, String ipAddress) {
        return transition(insightId, "DISMISSED", "DISMISSED", reason, adminEmail, ipAddress, true);
    }

    @Override
    public Page<Map<String, Object>> getHistory(String insightId, Pageable pageable) {
        Page<FraudResearchInsightHistory> page = (insightId != null && !insightId.isBlank())
                ? historyRepository.findByInsightIdOrderByChangedAtDesc(insightId.trim(), pageable)
                : historyRepository.findAllByOrderByChangedAtDesc(pageable);
        return page.map(this::toHistoryDto);
    }

    @Override
    public List<Map<String, Object>> getRules() {
        return RULE_CATALOG;
    }

    private Map<String, Object> transition(
            String insightId, String targetStatus, String actionType,
            String reason, String adminEmail, String ipAddress, boolean reasonRequired
    ) {
        if (reasonRequired && (reason == null || reason.isBlank())) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "A dismissal reason is mandatory.");
        }
        FraudResearchInsight ins = findOrThrow(insightId);
        String prev = ins.getStatus();
        if ("RESOLVED".equals(prev) || "DISMISSED".equals(prev)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Insight is already in terminal status: " + prev);
        }

        String actor = sha256Short(adminEmail);
        ins.setStatus(targetStatus);
        ins.setUpdatedBy(actor);
        if ("DISMISSED".equals(targetStatus)) {
            ins.setDismissalReason(reason.trim());
        }
        FraudResearchInsight saved = insightRepository.save(ins);

        historyRepository.save(FraudResearchInsightHistory.builder()
                .insightId(saved.getInsightId())
                .previousStatus(prev)
                .newStatus(targetStatus)
                .actionType(actionType)
                .actorRef(actor)
                .reason(reason != null ? reason.trim() : "Status transitioned to " + targetStatus)
                .ruleVersion(saved.getRuleVersion())
                .build());

        recordAudit("RESEARCH_INSIGHT_" + actionType, "Insight " + insightId + ": " + prev + " -> " + targetStatus, adminEmail, ipAddress);
        return toInsightDto(saved);
    }

    private void upsert(
            String ruleId, String category, String title, String observedFacts, String systemInterpretation,
            String recommendedAction, String severity, List<String> evidenceRefs,
            Map<String, Object> relatedEntities, String actor
    ) {
        String entityKey = String.valueOf(relatedEntities.values().stream().findFirst().orElse("global"));
        String dedupKey = ruleId + ":" + category + ":" + entityKey;
        Instant now = Instant.now();

        Optional<FraudResearchInsight> existingOpt = insightRepository.findByDedupKey(dedupKey);
        if (existingOpt.isPresent()) {
            FraudResearchInsight existing = existingOpt.get();
            int nextCount = existing.getOccurrenceCount() + 1;
            existing.setOccurrenceCount(nextCount);
            existing.setLastDetectedAt(now);
            existing.setObservedFacts(observedFacts);
            existing.setPriority(computePriority(severity, nextCount));
            insightRepository.save(existing);
            return;
        }

        String insightId = "INS-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        FraudResearchInsight saved = insightRepository.save(FraudResearchInsight.builder()
                .insightId(insightId)
                .dedupKey(dedupKey)
                .category(category)
                .title(title)
                .observedFacts(observedFacts)
                .systemInterpretation(systemInterpretation)
                .recommendedAction(recommendedAction)
                .severity(severity)
                .priority(computePriority(severity, 1))
                .status("ACTIVE")
                .ruleId(ruleId)
                .ruleVersion(RULE_VERSION)
                .confidenceClassification("HIGH_EVIDENCE")
                .evidenceRefsJson(toJson(evidenceRefs))
                .relatedEntitiesJson(toJson(relatedEntities))
                .occurrenceCount(1)
                .firstDetectedAt(now)
                .lastDetectedAt(now)
                .updatedBy(actor)
                .build());

        historyRepository.save(FraudResearchInsightHistory.builder()
                .insightId(saved.getInsightId())
                .previousStatus(null)
                .newStatus("ACTIVE")
                .actionType("DETECTED")
                .actorRef(actor)
                .reason("Detected by deterministic rule " + ruleId)
                .ruleVersion(RULE_VERSION)
                .build());
    }

    private FraudResearchInsight findOrThrow(String insightId) {
        return insightRepository.findByInsightId(insightId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Research insight not found: " + insightId));
    }

    private Map<String, Object> toInsightDto(FraudResearchInsight i) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("insightId", i.getInsightId());
        m.put("dedupKey", i.getDedupKey());
        m.put("category", i.getCategory());
        m.put("title", i.getTitle());
        m.put("observedFacts", i.getObservedFacts());
        m.put("systemInterpretation", i.getSystemInterpretation());
        m.put("recommendedAction", i.getRecommendedAction());
        m.put("severity", i.getSeverity());
        m.put("priority", i.getPriority());
        m.put("status", i.getStatus());
        m.put("ruleId", i.getRuleId());
        m.put("ruleVersion", i.getRuleVersion());
        m.put("confidenceClassification", i.getConfidenceClassification());
        m.put("evidenceRefs", fromJsonList(i.getEvidenceRefsJson()));
        m.put("relatedEntities", fromJsonMap(i.getRelatedEntitiesJson()));
        m.put("occurrenceCount", i.getOccurrenceCount());
        m.put("firstDetectedAt", i.getFirstDetectedAt());
        m.put("lastDetectedAt", i.getLastDetectedAt());
        m.put("dismissalReason", i.getDismissalReason());
        return m;
    }

    private Map<String, Object> toHistoryDto(FraudResearchInsightHistory h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("insightId", h.getInsightId());
        m.put("previousStatus", h.getPreviousStatus());
        m.put("newStatus", h.getNewStatus());
        m.put("actionType", h.getActionType());
        m.put("actorRef", h.getActorRef());
        m.put("reason", h.getReason());
        m.put("ruleVersion", h.getRuleVersion());
        m.put("changedAt", h.getChangedAt());
        return m;
    }

    private static Map<String, Object> ruleDef(String id, String name, String cat, String sev, String action) {
        return Map.of(
                "ruleId", id,
                "ruleName", name,
                "category", cat,
                "ruleVersion", RULE_VERSION,
                "severity", sev,
                "recommendedAction", action,
                "active", true
        );
    }

    private static String computePriority(String severity, int occurrenceCount) {
        if ("CRITICAL".equalsIgnoreCase(severity)) return "P0";
        if ("HIGH".equalsIgnoreCase(severity)) return occurrenceCount >= 5 ? "P0" : "P1";
        if ("MEDIUM".equalsIgnoreCase(severity)) return occurrenceCount >= 3 ? "P1" : "P2";
        return "P3";
    }

    private void recordAudit(String action, String details, String adminEmail, String ipAddress) {
        auditLogRepository.save(FraudAuditLog.builder()
                .action(action)
                .details(details)
                .performedBy(adminEmail != null ? adminEmail : "system")
                .ipAddress(ipAddress)
                .build());
    }

    private String toJson(Object val) {
        try {
            return objectMapper.writeValueAsString(val);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private List<String> fromJsonList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private Map<String, Object> fromJsonMap(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
        }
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
