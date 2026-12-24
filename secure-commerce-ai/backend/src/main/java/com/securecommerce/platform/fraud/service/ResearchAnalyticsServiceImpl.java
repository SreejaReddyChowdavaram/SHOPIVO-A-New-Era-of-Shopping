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
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResearchAnalyticsServiceImpl implements ResearchAnalyticsService {

    private static final int BOUNDED_SCAN = 500;
    private static final long MAX_RANGE_DAYS = 365L;
    private static final DateTimeFormatter DAY_FMT = DateTimeFormatter.ISO_LOCAL_DATE.withZone(ZoneOffset.UTC);

    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudTrustedLabelRepository labelRepository;
    private final FraudMlExperimentRepository experimentRepository;
    private final FraudExperimentBatchRepository batchRepository;
    private final FraudExperimentRunRepository runRepository;
    private final FraudResearchArtifactRepository artifactRepository;
    private final FraudResearchEvidenceBundleRepository bundleRepository;
    private final FraudModelMetadataRepository modelMetadataRepository;
    private final FraudResearchPolicyRepository policyRepository;
    private final FraudResearchGovernanceAssessmentRepository assessmentRepository;
    private final FraudMlMonitoringRunRepository monitoringRunRepository;
    private final FraudMlMonitoringAlertRepository monitoringAlertRepository;
    private final FraudMlMonitoringConfigRepository monitoringConfigRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getOverview(Instant startDate, Instant endDate) {
        validateDateRange(startDate, endDate);

        long totalDatasets = datasetVersionRepository.count();
        long totalLabels = labelRepository.count();
        long totalExperiments = experimentRepository.count() + runRepository.count();
        long totalBatches = batchRepository.count();
        long totalModels = modelMetadataRepository.count();
        long totalAssessments = assessmentRepository.count();
        long totalBundles = bundleRepository.count();
        long totalMonitoringRuns = monitoringRunRepository.count();
        long openMonitoringAlerts = monitoringAlertRepository.countByStatus("OPEN");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("liveMlActive", false);
        res.put("ruleEngineAuthoritative", true);
        res.put("totalDatasets", totalDatasets);
        res.put("totalTrustedLabels", totalLabels);
        res.put("totalExperimentsAndRuns", totalExperiments);
        res.put("totalBatches", totalBatches);
        res.put("totalModels", totalModels);
        res.put("totalGovernanceAssessments", totalAssessments);
        res.put("totalEvidenceBundles", totalBundles);
        res.put("totalMonitoringRuns", totalMonitoringRuns);
        res.put("openMonitoringAlerts", openMonitoringAlerts);
        res.put("hasAnyResearchData", (totalDatasets + totalLabels + totalExperiments + totalModels + totalAssessments) > 0);
        return res;
    }

    @Override
    public Map<String, Object> getDatasetAnalytics(String datasetVersion, Instant startDate, Instant endDate) {
        validateDateRange(startDate, endDate);

        long totalDatasets = datasetVersionRepository.count();
        long totalLabels = labelRepository.count();
        if ((datasetVersion == null || datasetVersion.isBlank()) && startDate == null && endDate == null) {
            Map<String, Integer> readinessDist = toCountMap(datasetVersionRepository.countGroupByReadinessStatus());
            Map<String, Integer> leakageDist = toCountMap(datasetVersionRepository.countGroupByLeakageStatus());
            Map<String, Integer> labelOutcomes = toCountMap(labelRepository.countGroupByAdjudicationOutcome());
            long totalEligibleRows = datasetVersionRepository.sumEligibleRows();
            long missingEvidenceCount = labelRepository.countMissingEvidence();

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("status", (totalDatasets == 0 && totalLabels == 0) ? "NO_DATA" : "AVAILABLE");
            res.put("aggregationMode", "SQL_GROUP_BY");
            res.put("totalDatasetVersions", totalDatasets);
            res.put("totalEligibleRows", totalEligibleRows);
            res.put("readinessDistribution", readinessDist);
            res.put("leakageDistribution", leakageDist);
            res.put("totalTrustedLabels", totalLabels);
            res.put("labelClassDistribution", labelOutcomes);
            res.put("missingLabelEvidenceCount", missingEvidenceCount);
            return res;
        }

        List<FraudDatasetVersion> datasets = datasetVersionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(d -> datasetVersion == null || datasetVersion.isBlank() || datasetVersion.trim().equals(d.getDatasetVersion()))
                .filter(d -> inRange(d.getCreatedAt(), startDate, endDate))
                .toList();

        List<FraudTrustedLabel> labels = labelRepository.findAll(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(l -> inRange(l.getCreatedAt(), startDate, endDate))
                .toList();

        Map<String, Integer> readinessDist = new LinkedHashMap<>();
        Map<String, Integer> leakageDist = new LinkedHashMap<>();
        int missingManifestCount = 0;
        int totalEligibleRows = 0;

        for (FraudDatasetVersion d : datasets) {
            readinessDist.merge(nonNull(d.getReadinessStatus(), "UNKNOWN"), 1, Integer::sum);
            leakageDist.merge(nonNull(d.getLeakageStatus(), "UNKNOWN"), 1, Integer::sum);
            if (d.getFeatureManifestChecksum() == null || d.getFeatureManifestChecksum().isBlank()) {
                missingManifestCount++;
            }
            totalEligibleRows += d.getEligibleCount();
        }

        Map<String, Integer> labelOutcomes = new LinkedHashMap<>();
        int missingEvidenceCount = 0;
        for (FraudTrustedLabel l : labels) {
            labelOutcomes.merge(nonNull(l.getAdjudicationOutcome(), "UNKNOWN"), 1, Integer::sum);
            if (l.getEvidenceReference() == null || l.getEvidenceReference().isBlank()) {
                missingEvidenceCount++;
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", datasets.isEmpty() && labels.isEmpty() ? "NO_DATA" : "AVAILABLE");
        res.put("totalDatasetVersions", datasets.size());
        res.put("totalEligibleRows", totalEligibleRows);
        res.put("readinessDistribution", readinessDist);
        res.put("leakageDistribution", leakageDist);
        res.put("missingManifestCount", missingManifestCount);
        res.put("totalTrustedLabels", labels.size());
        res.put("labelClassDistribution", labelOutcomes);
        res.put("missingLabelEvidenceCount", missingEvidenceCount);
        return res;
    }

    @Override
    public Map<String, Object> getExperimentAnalytics(String datasetVersion, String algorithm, Instant startDate, Instant endDate) {
        validateDateRange(startDate, endDate);

        List<FraudMlExperiment> exps = experimentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(e -> datasetVersion == null || datasetVersion.isBlank() || datasetVersion.trim().equals(e.getDatasetVersion()))
                .filter(e -> algorithm == null || algorithm.isBlank() || algorithm.trim().equalsIgnoreCase(e.getAlgorithm()))
                .filter(e -> inRange(e.getCreatedAt(), startDate, endDate))
                .toList();

        List<FraudExperimentRun> runs = runRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(r -> datasetVersion == null || datasetVersion.isBlank() || datasetVersion.trim().equals(r.getDatasetVersion()))
                .filter(r -> algorithm == null || algorithm.isBlank() || algorithm.trim().equalsIgnoreCase(r.getAlgorithm()))
                .filter(r -> inRange(r.getCreatedAt(), startDate, endDate))
                .toList();

        long totalBatches = batchRepository.count();
        Map<String, Integer> statusDist = new LinkedHashMap<>();
        Map<String, Integer> byAlgorithm = new LinkedHashMap<>();
        Map<String, Integer> byDataset = new LinkedHashMap<>();
        Map<String, Integer> bySchema = new LinkedHashMap<>();

        for (FraudMlExperiment e : exps) {
            statusDist.merge(nonNull(e.getStatus(), "UNKNOWN"), 1, Integer::sum);
            byAlgorithm.merge(nonNull(e.getAlgorithm(), "UNKNOWN"), 1, Integer::sum);
            byDataset.merge(nonNull(e.getDatasetVersion(), "UNKNOWN"), 1, Integer::sum);
            bySchema.merge(nonNull(e.getFeatureSchemaVersion(), "1.0.0"), 1, Integer::sum);
        }
        for (FraudExperimentRun r : runs) {
            statusDist.merge(nonNull(r.getStatus(), "UNKNOWN"), 1, Integer::sum);
            byAlgorithm.merge(nonNull(r.getAlgorithm(), "UNKNOWN"), 1, Integer::sum);
            byDataset.merge(nonNull(r.getDatasetVersion(), "UNKNOWN"), 1, Integer::sum);
        }

        int total = exps.size() + runs.size();
        int completed = statusDist.getOrDefault("COMPLETED", 0);
        int failed = statusDist.getOrDefault("FAILED", 0) + statusDist.getOrDefault("VALIDATION_FAILED", 0);
        int cancelled = statusDist.getOrDefault("CANCELLED", 0);

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", total == 0 ? "NO_DATA" : "AVAILABLE");
        res.put("totalExperiments", total);
        res.put("totalBatches", totalBatches);
        res.put("completionRatePct", total > 0 ? round2(completed * 100.0 / total) : null);
        res.put("failureRatePct", total > 0 ? round2(failed * 100.0 / total) : null);
        res.put("cancellationRatePct", total > 0 ? round2(cancelled * 100.0 / total) : null);
        res.put("statusDistribution", statusDist);
        res.put("byAlgorithm", byAlgorithm);
        res.put("byDataset", byDataset);
        res.put("byFeatureSchema", bySchema);
        return res;
    }

    @Override
    public Map<String, Object> getModelAnalytics(String lifecycleStatus) {
        if (lifecycleStatus == null || lifecycleStatus.isBlank()) {
            long totalModels = modelMetadataRepository.count();
            Map<String, Integer> lifecycleDist = toCountMap(modelMetadataRepository.countGroupByGovernanceStatus());
            Map<String, Integer> validationStatusDist = toCountMap(modelMetadataRepository.countGroupByRuntimeStatus());

            Map<String, Object> res = new LinkedHashMap<>();
            res.put("status", totalModels == 0 ? "NO_DATA" : "AVAILABLE");
            res.put("aggregationMode", "SQL_GROUP_BY");
            res.put("totalModels", totalModels);
            res.put("lifecycleDistribution", lifecycleDist);
            res.put("awaitingValidationCount", lifecycleDist.getOrDefault("PENDING_VALIDATION", 0));
            res.put("awaitingReviewCount", lifecycleDist.getOrDefault("VALIDATED", 0));
            res.put("approvedResearchModelsCount", lifecycleDist.getOrDefault("APPROVED_FOR_RESEARCH", 0));
            res.put("rejectedModelsCount", lifecycleDist.getOrDefault("REJECTED", 0));
            res.put("archivedModelsCount", lifecycleDist.getOrDefault("ARCHIVED", 0));
            res.put("runtimeStatusDistribution", validationStatusDist);
            return res;
        }

        List<FraudModelMetadata> models = modelMetadataRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(m -> lifecycleStatus == null || lifecycleStatus.isBlank()
                        || lifecycleStatus.trim().equalsIgnoreCase(m.getGovernanceStatus()))
                .toList();

        Map<String, Integer> lifecycleDist = new LinkedHashMap<>();
        Map<String, Integer> validationStatusDist = new LinkedHashMap<>();
        for (FraudModelMetadata m : models) {
            lifecycleDist.merge(nonNull(m.getGovernanceStatus(), "DRAFT"), 1, Integer::sum);
            validationStatusDist.merge(nonNull(m.getStatus(), "INACTIVE"), 1, Integer::sum);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", models.isEmpty() ? "NO_DATA" : "AVAILABLE");
        res.put("totalModels", models.size());
        res.put("lifecycleDistribution", lifecycleDist);
        res.put("awaitingValidationCount", lifecycleDist.getOrDefault("PENDING_VALIDATION", 0));
        res.put("awaitingReviewCount", lifecycleDist.getOrDefault("VALIDATED", 0));
        res.put("approvedResearchModelsCount", lifecycleDist.getOrDefault("APPROVED_FOR_RESEARCH", 0));
        res.put("rejectedModelsCount", lifecycleDist.getOrDefault("REJECTED", 0));
        res.put("archivedModelsCount", lifecycleDist.getOrDefault("ARCHIVED", 0));
        res.put("runtimeStatusDistribution", validationStatusDist);
        return res;
    }

    @Override
    public Map<String, Object> getGovernanceAnalytics(String decisionStatus, Instant startDate, Instant endDate) {
        validateDateRange(startDate, endDate);

        List<FraudResearchGovernanceAssessment> list = assessmentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(a -> decisionStatus == null || decisionStatus.isBlank()
                        || decisionStatus.trim().equalsIgnoreCase(a.getDecisionStatus()))
                .filter(a -> inRange(a.getCreatedAt(), startDate, endDate))
                .toList();

        Map<String, Integer> decisionDist = new LinkedHashMap<>();
        Map<String, Integer> policyVersionDist = new LinkedHashMap<>();
        Map<String, Integer> gateFailures = new LinkedHashMap<>();
        int criticalCount = 0;
        int highCount = 0;

        for (FraudResearchGovernanceAssessment a : list) {
            decisionDist.merge(nonNull(a.getDecisionStatus(), "UNKNOWN"), 1, Integer::sum);
            policyVersionDist.merge(nonNull(a.getPolicyVersion(), "1.0.0"), 1, Integer::sum);
            for (Map<String, Object> c : fromJsonObjList(a.getChecksJson())) {
                if ("FAIL".equals(c.get("status"))) {
                    gateFailures.merge(String.valueOf(c.getOrDefault("checkId", "UNKNOWN")), 1, Integer::sum);
                    String sev = String.valueOf(c.getOrDefault("severity", ""));
                    if ("CRITICAL".equals(sev)) criticalCount++;
                    if ("HIGH".equals(sev)) highCount++;
                }
            }
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", list.isEmpty() ? "NO_DATA" : "AVAILABLE");
        res.put("totalAssessments", list.size());
        res.put("totalPolicies", policyRepository.count());
        res.put("decisionDistribution", decisionDist);
        res.put("passCount", decisionDist.getOrDefault("PASS_RESEARCH_POLICY", 0));
        res.put("blockedCount", decisionDist.getOrDefault("BLOCKED", 0));
        res.put("needsReviewCount", decisionDist.getOrDefault("NEEDS_REVIEW", 0));
        res.put("incompleteCount", decisionDist.getOrDefault("INCOMPLETE", 0));
        res.put("policyVersionDistribution", policyVersionDist);
        res.put("qualityGateFailureDistribution", gateFailures);
        res.put("criticalGateFailures", criticalCount);
        res.put("highSeverityIssues", highCount);
        return res;
    }

    @Override
    public Map<String, Object> getReproducibilityAnalytics(String datasetVersion) {
        List<FraudExperimentRun> runs = runRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(r -> datasetVersion == null || datasetVersion.isBlank() || datasetVersion.trim().equals(r.getDatasetVersion()))
                .toList();

        List<FraudResearchArtifact> arts = artifactRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent();
        List<FraudResearchEvidenceBundle> bundles = bundleRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(b -> datasetVersion == null || datasetVersion.isBlank() || datasetVersion.trim().equals(b.getDatasetVersion()))
                .toList();

        Map<String, Integer> reproDist = new LinkedHashMap<>();
        for (FraudExperimentRun r : runs) {
            reproDist.merge(nonNull(r.getReproducibilityStatus(), "REPRODUCTION_NOT_VERIFIED"), 1, Integer::sum);
        }
        Map<String, Integer> artifactIntegrityDist = new LinkedHashMap<>();
        for (FraudResearchArtifact a : arts) {
            artifactIntegrityDist.merge(nonNull(a.getIntegrityStatus(), "UNKNOWN"), 1, Integer::sum);
        }
        Map<String, Integer> bundleDist = new LinkedHashMap<>();
        for (FraudResearchEvidenceBundle b : bundles) {
            bundleDist.merge(nonNull(b.getCompletenessStatus(), "INCOMPLETE_EVIDENCE"), 1, Integer::sum);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", runs.isEmpty() && arts.isEmpty() && bundles.isEmpty() ? "NO_DATA" : "AVAILABLE");
        res.put("totalRunsTracked", runs.size());
        res.put("reproducibilityStatusDistribution", reproDist);
        res.put("totalArtifacts", arts.size());
        res.put("artifactIntegrityDistribution", artifactIntegrityDist);
        res.put("totalEvidenceBundles", bundles.size());
        res.put("bundleCompletenessDistribution", bundleDist);
        res.put("note", "Metadata presence does not replace independent reproduction verification.");
        return res;
    }

    @Override
    public Map<String, Object> getMonitoringAnalytics(String alertStatus, Instant startDate, Instant endDate) {
        validateDateRange(startDate, endDate);

        List<FraudMlMonitoringRun> runs = monitoringRunRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(r -> inRange(r.getCreatedAt(), startDate, endDate))
                .toList();

        List<FraudMlMonitoringAlert> alerts = monitoringAlertRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN))
                .getContent().stream()
                .filter(a -> alertStatus == null || alertStatus.isBlank() || alertStatus.trim().equalsIgnoreCase(a.getStatus()))
                .filter(a -> inRange(a.getCreatedAt(), startDate, endDate))
                .toList();

        Map<String, Integer> driftDist = new LinkedHashMap<>();
        for (FraudMlMonitoringRun r : runs) {
            driftDist.merge(nonNull(r.getDriftStatus(), "UNKNOWN"), 1, Integer::sum);
        }
        Map<String, Integer> alertDist = new LinkedHashMap<>();
        for (FraudMlMonitoringAlert a : alerts) {
            alertDist.merge(nonNull(a.getStatus(), "OPEN") + ":" + nonNull(a.getSeverity(), "INFO"), 1, Integer::sum);
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("status", runs.isEmpty() && alerts.isEmpty() ? "NO_DATA" : "AVAILABLE");
        res.put("monitoringSnapshotCount", runs.size());
        res.put("driftStatusDistribution", driftDist);
        res.put("monitoringAlertCount", alerts.size());
        res.put("alertDistribution", alertDist);
        res.put("monitoringConfigCount", monitoringConfigRepository.count());
        return res;
    }

    @Override
    public Page<Map<String, Object>> getActivityTimeline(
            String category, String datasetVersion, Instant startDate, Instant endDate, Pageable pageable) {
        validateDateRange(startDate, endDate);

        List<Map<String, Object>> events = new ArrayList<>();

        for (FraudDatasetVersion d : datasetVersionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (datasetVersion != null && !datasetVersion.isBlank() && !datasetVersion.equals(d.getDatasetVersion())) continue;
            if (!inRange(d.getCreatedAt(), startDate, endDate)) continue;
            events.add(event("DATASET", "DATASET_VERSION_CREATED", d.getDatasetVersion(), d.getCreatedBy(), d.getCreatedAt()));
        }
        for (FraudExperimentBatch b : batchRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (!inRange(b.getCreatedAt(), startDate, endDate)) continue;
            events.add(event("EXPERIMENT", "EXPERIMENT_BATCH_CREATED", b.getBatchId(), b.getCreatedBy(), b.getCreatedAt()));
        }
        for (FraudResearchGovernanceAssessment a : assessmentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (datasetVersion != null && !datasetVersion.isBlank() && !datasetVersion.equals(a.getDatasetVersion())) continue;
            if (!inRange(a.getCreatedAt(), startDate, endDate)) continue;
            events.add(event("GOVERNANCE", "GOVERNANCE_ASSESSMENT_" + a.getDecisionStatus(), a.getAssessmentId(), a.getCreatedBy(), a.getCreatedAt()));
        }
        for (FraudResearchEvidenceBundle b : bundleRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (datasetVersion != null && !datasetVersion.isBlank() && !datasetVersion.equals(b.getDatasetVersion())) continue;
            if (!inRange(b.getCreatedAt(), startDate, endDate)) continue;
            events.add(event("EVIDENCE", "EVIDENCE_BUNDLE_CREATED", b.getBundleId(), b.getCreatedBy(), b.getCreatedAt()));
        }
        for (FraudMlMonitoringAlert al : monitoringAlertRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (!inRange(al.getCreatedAt(), startDate, endDate)) continue;
            events.add(event("MONITORING", "MONITORING_ALERT_" + al.getSeverity(), al.getAlertId(), "system", al.getCreatedAt()));
        }
        for (FraudAuditLog logEntry : auditLogRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 100)).getContent()) {
            if (!inRange(logEntry.getCreatedAt(), startDate, endDate)) continue;
            events.add(event("AUDIT", logEntry.getAction(), "AUD-" + logEntry.getId(), sha256Short(logEntry.getPerformedBy()), logEntry.getCreatedAt()));
        }

        List<Map<String, Object>> filtered = events.stream()
                .filter(e -> category == null || category.isBlank() || category.trim().equalsIgnoreCase(String.valueOf(e.get("category"))))
                .sorted((a, b) -> ((Instant) b.get("timestamp")).compareTo((Instant) a.get("timestamp")))
                .toList();

        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        List<Map<String, Object>> pageContent = start >= filtered.size() ? List.of() : filtered.subList(start, end);
        return new PageImpl<>(pageContent, pageable, filtered.size());
    }

    @Override
    public Map<String, Object> getTrends(Instant startDate, Instant endDate) {
        validateDateRange(startDate, endDate);

        Map<String, Map<String, Integer>> daily = new TreeMap<>();
        datasetVersionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN)).getContent()
                .stream().filter(d -> inRange(d.getCreatedAt(), startDate, endDate))
                .forEach(d -> incrementBucket(daily, d.getCreatedAt(), "datasetsCreated"));
        runRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN)).getContent()
                .stream().filter(r -> inRange(r.getCreatedAt(), startDate, endDate))
                .forEach(r -> incrementBucket(daily, r.getCreatedAt(), "experimentRuns"));
        assessmentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN)).getContent()
                .stream().filter(a -> inRange(a.getCreatedAt(), startDate, endDate))
                .forEach(a -> incrementBucket(daily, a.getCreatedAt(), "governanceAssessments"));
        monitoringAlertRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, BOUNDED_SCAN)).getContent()
                .stream().filter(al -> inRange(al.getCreatedAt(), startDate, endDate))
                .forEach(al -> incrementBucket(daily, al.getCreatedAt(), "monitoringAlerts"));

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("dataClassification", "OBSERVED_HISTORICAL_DATA");
        res.put("interpretationNote", "Counts reflect observed historical research records only; no forward predictions or model accuracy claims.");
        res.put("status", daily.isEmpty() ? "NO_DATA" : "AVAILABLE");
        res.put("dailySeries", daily);
        return res;
    }

    private void incrementBucket(Map<String, Map<String, Integer>> daily, Instant ts, String key) {
        if (ts == null) return;
        String day = DAY_FMT.format(ts);
        daily.computeIfAbsent(day, k -> new LinkedHashMap<>()).merge(key, 1, Integer::sum);
    }

    private Map<String, Object> event(String category, String eventType, String ref, String actorRef, Instant ts) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("category", category);
        m.put("eventType", eventType);
        m.put("entityRef", ref);
        m.put("actorRef", actorRef);
        m.put("timestamp", ts != null ? ts : Instant.now());
        return m;
    }

    private void validateDateRange(Instant startDate, Instant endDate) {
        if (startDate != null && endDate != null) {
            if (startDate.isAfter(endDate)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "startDate cannot be after endDate.");
            }
            if (Duration.between(startDate, endDate).toDays() > MAX_RANGE_DAYS) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Date range cannot exceed " + MAX_RANGE_DAYS + " days.");
            }
        }
    }

    private boolean inRange(Instant ts, Instant start, Instant end) {
        if (ts == null) return start == null && end == null;
        if (start != null && ts.isBefore(start)) return false;
        if (end != null && ts.isAfter(end)) return false;
        return true;
    }

    private List<Map<String, Object>> fromJsonObjList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static Map<String, Integer> toCountMap(List<Object[]> rows) {
        Map<String, Integer> out = new LinkedHashMap<>();
        if (rows == null) return out;
        for (Object[] r : rows) {
            String key = r[0] != null ? String.valueOf(r[0]) : "UNKNOWN";
            int count = r[1] instanceof Number n ? n.intValue() : 0;
            out.put(key, count);
        }
        return out;
    }

    private static String nonNull(String val, String fallback) {
        return (val == null || val.isBlank()) ? fallback : val;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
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
