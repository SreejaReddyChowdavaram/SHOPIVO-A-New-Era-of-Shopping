package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ResearchPlatformHealthServiceImpl implements ResearchPlatformHealthService {

    private final FraudResearchIntegrityRunRepository integrityRunRepository;
    private final FraudResearchIntegrityFindingRepository findingRepository;
    private final FraudResearchPerfMetricRepository perfMetricRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudExperimentConfigRepository configRepository;
    private final FraudExperimentRunRepository runRepository;
    private final FraudResearchArtifactRepository artifactRepository;
    private final FraudResearchGovernanceAssessmentRepository assessmentRepository;
    private final FraudResearchEvidenceBundleRepository bundleRepository;
    private final FraudResearchInsightRepository insightRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final FraudModelMetadataRepository modelMetadataRepository;
    private final FraudMlExperimentRepository mlExperimentRepository;
    private final FraudExperimentRecoveryRecordRepository recoveryRecordRepository;
    private final FraudArtifactIntegrityCheckRepository artifactIntegrityCheckRepository;
    private final FraudDeploymentReadinessAssessmentRepository deploymentAssessmentRepository;
    private final FraudReleaseRiskFindingRepository releaseRiskFindingRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getPlatformHealthOverview() {
        FraudResearchIntegrityRun latestRun = integrityRunRepository.findFirstByOrderByCreatedAtDesc().orElse(null);
        long openFindings = findingRepository.countByResolutionStatus("OPEN");
        long criticalFindings = findingRepository.countByResolutionStatusAndSeverity("OPEN", "CRITICAL");
        long highFindings = findingRepository.countByResolutionStatusAndSeverity("OPEN", "HIGH");
        long mediumFindings = findingRepository.countByResolutionStatusAndSeverity("OPEN", "MEDIUM");
        long lowFindings = findingRepository.countByResolutionStatusAndSeverity("OPEN", "LOW");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("platformStatus", Map.of(
                "fraudRuleEngine", "ACTIVE",
                "mlScoring", "INACTIVE",
                "offlineMlResearch", "AVAILABLE",
                "liveMl", "DISABLED",
                "shadowMl", "DISABLED",
                "canaryMl", "DISABLED",
                "hybridMl", "DISABLED"
        ));
        res.put("integritySummary", Map.of(
                "latestRunId", latestRun != null ? latestRun.getRunId() : "NONE",
                "overallStatus", latestRun != null ? latestRun.getOverallStatus() : "NOT_RUN",
                "openFindings", openFindings,
                "criticalFindings", criticalFindings,
                "highFindings", highFindings,
                "mediumFindings", mediumFindings,
                "lowFindings", lowFindings
        ));
        res.put("auditOptimizations", List.of(
                "SQL GROUP BY & SUM database-level aggregations enabled for dataset & model analytics",
                "Batch dedupKey IN (...) lookup & saveAll() enabled in ResearchInsightServiceImpl",
                "V48 composite PostgreSQL indexes added across datasets, runs, artifacts, governance, insights & monitoring alerts",
                "Optimistic locking (@Version) enforced on FraudResearchInsight and FraudExperimentRun"
        ));
        res.put("performanceSummary", getPerformanceOverview());
        return res;
    }

    @Override
    @Transactional
    public synchronized Map<String, Object> runReadOnlyIntegrityValidation(String adminEmail, String ipAddress) {
        long t0 = System.nanoTime();
        String runId = "INT-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        List<FraudResearchIntegrityFinding> findings = new ArrayList<>();

        Set<String> datasetVersions = new HashSet<>();
        for (FraudDatasetVersion d : datasetVersionRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            datasetVersions.add(d.getDatasetVersion());
            if (d.getExportChecksum() == null || d.getExportChecksum().isBlank()) {
                findings.add(finding(runId, "DATASET_INTEGRITY", "HIGH", "DATASET_VERSION", d.getDatasetVersion(),
                        "Dataset version is missing exportChecksum.",
                        "Re-export or verify dataset checksum via Dataset Builder."));
            }
            if (d.getFeatureManifestChecksum() == null || d.getFeatureManifestChecksum().isBlank()) {
                findings.add(finding(runId, "LINEAGE_GAP", "MEDIUM", "DATASET_VERSION", d.getDatasetVersion(),
                        "Dataset version is missing featureManifestChecksum.",
                        "Attach versioned feature manifest checksum."));
            }
        }

        Set<String> configIds = new HashSet<>();
        configRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()
                .forEach(c -> configIds.add(c.getConfigId()));

        Set<String> runIds = new HashSet<>();
        for (FraudExperimentRun r : runRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            runIds.add(r.getRunId());
            if (!datasetVersions.contains(r.getDatasetVersion())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "HIGH", "EXPERIMENT_RUN", r.getRunId(),
                        "Run references missing datasetVersion: " + r.getDatasetVersion(),
                        "Verify dataset registry consistency."));
            }
            if (!configIds.contains(r.getConfigId())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "MEDIUM", "EXPERIMENT_RUN", r.getRunId(),
                        "Run references missing configId: " + r.getConfigId(),
                        "Verify experiment configuration registry."));
            }
        }

        Set<String> artifactIds = new HashSet<>();
        for (FraudResearchArtifact a : artifactRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            artifactIds.add(a.getArtifactId());
            if (!"VERIFIED".equalsIgnoreCase(a.getIntegrityStatus())) {
                findings.add(finding(runId, "ARTIFACT_INTEGRITY", "CRITICAL", "RESEARCH_ARTIFACT", a.getArtifactId(),
                        "Artifact integrityStatus is " + a.getIntegrityStatus(),
                        "Re-verify artifact SHA-256 checksum."));
            }
            if (!runIds.contains(a.getRunId())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "MEDIUM", "RESEARCH_ARTIFACT", a.getArtifactId(),
                        "Artifact references missing runId: " + a.getRunId(),
                        "Inspect artifact lineage."));
            }
        }

        for (FraudResearchGovernanceAssessment asm : assessmentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            if (!datasetVersions.contains(asm.getDatasetVersion())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "HIGH", "GOVERNANCE_ASSESSMENT", asm.getAssessmentId(),
                        "Assessment references missing datasetVersion: " + asm.getDatasetVersion(),
                        "Verify dataset version reference."));
            }
        }

        for (FraudResearchEvidenceBundle b : bundleRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            if ("INCOMPLETE_EVIDENCE".equalsIgnoreCase(b.getCompletenessStatus())) {
                findings.add(finding(runId, "EVIDENCE_COMPLETENESS", "LOW", "EVIDENCE_BUNDLE", b.getBundleId(),
                        "Evidence bundle is marked INCOMPLETE_EVIDENCE.",
                        "Complete missing runs or reports before rebuilding bundle."));
            }
        }

        for (FraudResearchInsight ins : insightRepository.findAllByOrderByLastDetectedAtDesc(PageRequest.of(0, 500)).getContent()) {
            if (ins.getEvidenceRefsJson() == null || ins.getEvidenceRefsJson().isBlank() || "[]".equals(ins.getEvidenceRefsJson().trim())) {
                findings.add(finding(runId, "INSIGHT_EVIDENCE", "MEDIUM", "RESEARCH_INSIGHT", ins.getInsightId(),
                        "Research insight has empty evidence references.",
                        "Review insight rule evidence attachment."));
            }
        }

        // Cross-module checks for Sprints 8, 19 & 20
        Set<String> mlExpIds = new HashSet<>();
        mlExperimentRepository.findAll(PageRequest.of(0, 500)).getContent()
                .forEach(e -> mlExpIds.add(e.getExperimentId()));
        for (FraudModelMetadata m : modelMetadataRepository.findAll(PageRequest.of(0, 500)).getContent()) {
            if (!"INACTIVE".equalsIgnoreCase(m.getStatus())) {
                findings.add(finding(runId, "ML_SAFETY_VIOLATION", "CRITICAL", "MODEL_METADATA", m.getModelId(),
                        "Model runtime status is " + m.getStatus() + " (must remain INACTIVE).",
                        "Deactivate model immediately; only rule engine is authoritative."));
            }
            if (m.getExperimentId() != null && !m.getExperimentId().isBlank()
                    && !mlExpIds.contains(m.getExperimentId()) && !runIds.contains(m.getExperimentId())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "MEDIUM", "MODEL_METADATA", m.getModelId(),
                        "Model references missing experimentId: " + m.getExperimentId(),
                        "Verify experiment lineage for model."));
            }
        }

        for (FraudExperimentRecoveryRecord rec : recoveryRecordRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            if (!runIds.contains(rec.getRunId())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "MEDIUM", "RECOVERY_RECORD", rec.getRecoveryId(),
                        "Recovery record references missing runId: " + rec.getRunId(),
                        "Inspect experiment run and recovery lineage."));
            }
        }

        for (FraudArtifactIntegrityCheck chk : artifactIntegrityCheckRepository.findAllByOrderByValidatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            if (!artifactIds.contains(chk.getArtifactId())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "LOW", "ARTIFACT_INTEGRITY_CHECK", chk.getCheckId(),
                        "Integrity check references missing artifactId: " + chk.getArtifactId(),
                        "Inspect artifact registry consistency."));
            }
        }

        Set<String> depAssessIds = new HashSet<>();
        deploymentAssessmentRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()
                .forEach(a -> depAssessIds.add(a.getAssessmentId()));
        for (FraudReleaseRiskFinding rf : releaseRiskFindingRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 500)).getContent()) {
            if (!depAssessIds.contains(rf.getAssessmentId())) {
                findings.add(finding(runId, "ORPHAN_REFERENCE", "LOW", "RELEASE_RISK_FINDING", rf.getFindingId(),
                        "Release risk finding references missing assessmentId: " + rf.getAssessmentId(),
                        "Verify deployment readiness assessment persistence."));
            }
        }

        int critical = (int) findings.stream().filter(f -> "CRITICAL".equals(f.getSeverity())).count();
        int high = (int) findings.stream().filter(f -> "HIGH".equals(f.getSeverity())).count();
        int medium = (int) findings.stream().filter(f -> "MEDIUM".equals(f.getSeverity())).count();
        int low = (int) findings.stream().filter(f -> "LOW".equals(f.getSeverity())).count();
        String overallStatus = (critical > 0 || high > 0) ? "INTEGRITY_ISSUES"
                : (findings.isEmpty() ? "HEALTHY" : "WARNINGS");

        double durationMs = Math.round((System.nanoTime() - t0) / 1_000_000.0 * 100.0) / 100.0;

        if (!findings.isEmpty()) {
            findingRepository.saveAll(findings);
        }
        FraudResearchIntegrityRun savedRun = integrityRunRepository.save(FraudResearchIntegrityRun.builder()
                .runId(runId)
                .overallStatus(overallStatus)
                .totalFindings(findings.size())
                .criticalCount(critical)
                .highCount(high)
                .mediumCount(medium)
                .lowCount(low)
                .durationMs(durationMs)
                .triggeredBy(sha256Short(adminEmail))
                .build());

        perfMetricRepository.save(FraudResearchPerfMetric.builder()
                .metricId("PERF-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT))
                .operationName("INTEGRITY_VALIDATION")
                .durationMs(durationMs)
                .status("SUCCESS")
                .build());

        auditLogRepository.save(FraudAuditLog.builder()
                .action("RESEARCH_INTEGRITY_VALIDATED")
                .performedBy(adminEmail != null ? adminEmail : "system")
                .details("Read-only integrity run " + runId + ": status=" + overallStatus + ", findings=" + findings.size())
                .ipAddress(ipAddress)
                .build());

        return toRunDto(savedRun);
    }

    @Override
    public Page<Map<String, Object>> getIntegrityRuns(Pageable pageable) {
        return integrityRunRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toRunDto);
    }

    @Override
    public Page<Map<String, Object>> getIntegrityFindings(String runId, String severity, String resolutionStatus, Pageable pageable) {
        List<FraudResearchIntegrityFinding> all = (runId != null && !runId.isBlank())
                ? findingRepository.findByRunIdOrderByDetectedAtDesc(runId.trim(), PageRequest.of(0, 500)).getContent()
                : findingRepository.findAllByOrderByDetectedAtDesc(PageRequest.of(0, 500)).getContent();

        List<Map<String, Object>> filtered = all.stream()
                .filter(f -> severity == null || severity.isBlank() || severity.trim().equalsIgnoreCase(f.getSeverity()))
                .filter(f -> resolutionStatus == null || resolutionStatus.isBlank() || resolutionStatus.trim().equalsIgnoreCase(f.getResolutionStatus()))
                .map(this::toFindingDto)
                .toList();

        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        List<Map<String, Object>> content = start >= filtered.size() ? List.of() : filtered.subList(start, end);
        return new PageImpl<>(content, pageable, filtered.size());
    }

    @Override
    public Map<String, Object> getPerformanceOverview() {
        List<Object[]> rows = perfMetricRepository.summarizeByOperation();
        List<Map<String, Object>> ops = new ArrayList<>();
        for (Object[] r : rows) {
            ops.add(Map.of(
                    "operationName", String.valueOf(r[0]),
                    "count", r[1] instanceof Number n ? n.longValue() : 0L,
                    "avgDurationMs", r[2] instanceof Number n ? Math.round(n.doubleValue() * 100.0) / 100.0 : 0.0,
                    "maxDurationMs", r[3] instanceof Number n ? Math.round(n.doubleValue() * 100.0) / 100.0 : 0.0
            ));
        }
        return Map.of(
                "totalRecordedMetrics", perfMetricRepository.count(),
                "operations", ops
        );
    }

    @Override
    @Transactional
    public String exportIntegrityFindingsJson(String runId, String adminEmail, String ipAddress) {
        List<Map<String, Object>> list = getIntegrityFindings(runId, null, null, PageRequest.of(0, 500)).getContent();
        auditLogRepository.save(FraudAuditLog.builder()
                .action("RESEARCH_INTEGRITY_EXPORTED")
                .performedBy(adminEmail != null ? adminEmail : "system")
                .details("Exported " + list.size() + " PII-free integrity findings")
                .ipAddress(ipAddress)
                .build());
        try {
            return objectMapper.writerWithDefaultPrettyPrinter().writeValueAsString(list);
        } catch (Exception ex) {
            return "[]";
        }
    }

    private FraudResearchIntegrityFinding finding(
            String runId, String category, String severity, String entityType,
            String entityRef, String observedIssue, String recommendedAction
    ) {
        return FraudResearchIntegrityFinding.builder()
                .findingId("FND-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT))
                .runId(runId)
                .category(category)
                .severity(severity)
                .entityType(entityType)
                .entityRef(entityRef)
                .observedIssue(observedIssue)
                .recommendedAction(recommendedAction)
                .resolutionStatus("OPEN")
                .build();
    }

    private Map<String, Object> toRunDto(FraudResearchIntegrityRun r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runId", r.getRunId());
        m.put("overallStatus", r.getOverallStatus());
        m.put("totalFindings", r.getTotalFindings());
        m.put("criticalCount", r.getCriticalCount());
        m.put("highCount", r.getHighCount());
        m.put("mediumCount", r.getMediumCount());
        m.put("lowCount", r.getLowCount());
        m.put("durationMs", r.getDurationMs());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    private Map<String, Object> toFindingDto(FraudResearchIntegrityFinding f) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("findingId", f.getFindingId());
        m.put("runId", f.getRunId());
        m.put("category", f.getCategory());
        m.put("severity", f.getSeverity());
        m.put("entityType", f.getEntityType());
        m.put("entityRef", f.getEntityRef());
        m.put("observedIssue", f.getObservedIssue());
        m.put("recommendedAction", f.getRecommendedAction());
        m.put("resolutionStatus", f.getResolutionStatus());
        m.put("detectedAt", f.getDetectedAt());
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
