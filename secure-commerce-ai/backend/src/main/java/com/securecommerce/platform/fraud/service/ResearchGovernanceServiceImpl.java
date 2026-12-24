package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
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
public class ResearchGovernanceServiceImpl implements ResearchGovernanceService {

    private final FraudResearchPolicyRepository policyRepository;
    private final FraudResearchGovernanceAssessmentRepository assessmentRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudTrustedLabelRepository labelRepository;
    private final FraudExperimentRunRepository runRepository;
    private final FraudResearchArtifactRepository artifactRepository;
    private final FraudResearchEvidenceBundleRepository bundleRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> validatePolicy(Map<String, Object> payload) {
        List<String> errors = new ArrayList<>();
        String policyName = optStr(payload.get("policyName"), 120);
        String policyVersion = optStr(payload.get("policyVersion"), 30);
        if (policyName == null) errors.add("policyName is required.");
        if (policyVersion == null) errors.add("policyVersion is required.");

        int minSamples = payload.get("minSamples") instanceof Number n ? n.intValue() : 50;
        int minPos = payload.get("minPositiveSamples") instanceof Number n ? n.intValue() : 10;
        int minNeg = payload.get("minNegativeSamples") instanceof Number n ? n.intValue() : 20;
        double minCov = payload.get("minLabelCoveragePct") instanceof Number n ? n.doubleValue() : 70.0;

        if (minSamples < 1 || minPos < 1 || minNeg < 1) {
            errors.add("Sample thresholds must be >= 1.");
        }
        if (minCov < 0.0 || minCov > 100.0) {
            errors.add("minLabelCoveragePct must be in [0, 100].");
        }

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("valid", errors.isEmpty());
        res.put("errors", errors);
        res.put("policyChecksum", sha256Hex(toJson(payload)));
        return res;
    }

    @Override
    @Transactional
    public Map<String, Object> createPolicy(Map<String, Object> payload, String adminEmail, String ipAddress) {
        Map<String, Object> val = validatePolicy(payload);
        if (!Boolean.TRUE.equals(val.get("valid"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid research policy: " + val.get("errors"));
        }

        String policyId = "POL-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        FraudResearchPolicy saved = policyRepository.save(FraudResearchPolicy.builder()
                .policyId(policyId)
                .policyVersion(String.valueOf(payload.get("policyVersion")).trim())
                .policyName(String.valueOf(payload.get("policyName")).trim())
                .description(optStr(payload.get("description"), 2000))
                .policyJson(toJson(payload))
                .policyChecksum(String.valueOf(val.get("policyChecksum")))
                .active(true)
                .createdBy(sha256Short(adminEmail))
                .build());

        recordAudit("RESEARCH_POLICY_CREATED", "Created policy " + policyId + " v" + saved.getPolicyVersion(), adminEmail, ipAddress);
        return toPolicyDto(saved);
    }

    @Override
    public Page<Map<String, Object>> getPolicies(Pageable pageable) {
        return policyRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toPolicyDto);
    }

    @Override
    @Transactional
    public Map<String, Object> runQualityGateAssessment(Map<String, Object> payload, String adminEmail, String ipAddress) {
        String datasetVersion = optStr(payload.get("datasetVersion"), 64);
        if (datasetVersion == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "datasetVersion is required.");
        }

        FraudDatasetVersion ds = datasetVersionRepository.findByDatasetVersion(datasetVersion)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion));

        FraudResearchPolicy policy = policyRepository.findFirstByActiveTrueOrderByCreatedAtDesc().orElse(null);
        String policyId = policy != null ? policy.getPolicyId() : "POL-DEFAULT";
        String policyVersion = policy != null ? policy.getPolicyVersion() : "1.0.0";
        Map<String, Object> polCfg = policy != null ? fromJson(policy.getPolicyJson()) : Map.of();

        int minSamples = polCfg.get("minSamples") instanceof Number n ? n.intValue() : 50;
        int minPos = polCfg.get("minPositiveSamples") instanceof Number n ? n.intValue() : 10;
        int minNeg = polCfg.get("minNegativeSamples") instanceof Number n ? n.intValue() : 20;
        double minCov = polCfg.get("minLabelCoveragePct") instanceof Number n ? n.doubleValue() : 70.0;

        List<FraudExperimentRun> dsRuns = runRepository.findAll().stream()
                .filter(r -> datasetVersion.equals(r.getDatasetVersion()))
                .toList();
        FraudExperimentRun latestCompleted = dsRuns.stream()
                .filter(r -> "COMPLETED".equalsIgnoreCase(r.getStatus()))
                .findFirst().orElse(null);
        List<FraudResearchArtifact> runArts = latestCompleted != null
                ? artifactRepository.findByRunIdOrderByCreatedAtDesc(latestCompleted.getRunId())
                : List.of();
        FraudResearchEvidenceBundle bundle = bundleRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 50))
                .getContent().stream()
                .filter(b -> datasetVersion.equals(b.getDatasetVersion()))
                .findFirst().orElse(null);

        List<Map<String, Object>> checks = new ArrayList<>();
        boolean dsSufficient = ds.getEligibleCount() >= minSamples && ds.getFraudCount() >= minPos && ds.getLegitimateCount() >= minNeg;
        checks.add(check("QG-01", "Dataset Sample Sufficiency", "DATASET",
                dsSufficient ? "PASS" : "FAIL", dsSufficient ? "INFO" : "CRITICAL",
                Map.of("eligible", ds.getEligibleCount(), "fraud", ds.getFraudCount(), "legit", ds.getLegitimateCount()),
                dsSufficient ? "Dataset satisfies sample thresholds." : "Insufficient eligible/fraud/legitimate samples.",
                policyVersion, dsSufficient ? null : "Collect additional adjudicated fraud and legitimate cases."));

        boolean covOk = ds.getLabelCoveragePct() >= minCov;
        checks.add(check("QG-02", "Trusted Label Coverage", "DATASET",
                covOk ? "PASS" : "FAIL", covOk ? "INFO" : "HIGH",
                Map.of("labelCoveragePct", ds.getLabelCoveragePct()),
                covOk ? "Label coverage meets policy threshold." : "Label coverage below policy threshold.",
                policyVersion, covOk ? null : "Increase confirmed adjudication coverage."));

        boolean leakOk = "PASSED".equalsIgnoreCase(ds.getLeakageStatus());
        checks.add(check("QG-03", "Leakage Assessment", "DATASET",
                leakOk ? "PASS" : "FAIL", leakOk ? "INFO" : "CRITICAL",
                Map.of("leakageStatus", ds.getLeakageStatus()),
                leakOk ? "Leakage checks passed." : "Leakage check failed.",
                policyVersion, leakOk ? null : "Resolve point-in-time or group leakage violations."));

        boolean manifestOk = ds.getFeatureManifestChecksum() != null && !ds.getFeatureManifestChecksum().isBlank();
        checks.add(check("QG-04", "Feature Manifest Completeness", "REPRODUCIBILITY",
                manifestOk ? "PASS" : "WARNING", manifestOk ? "INFO" : "MEDIUM",
                Map.of("featureManifestVersion", ds.getFeatureManifestVersion()),
                manifestOk ? "Feature manifest checksum recorded." : "Feature manifest checksum missing.",
                policyVersion, manifestOk ? null : "Attach feature manifest checksum to dataset."));

        boolean runOk = latestCompleted != null;
        checks.add(check("QG-05", "Completed Experiment Run", "EXPERIMENT",
                runOk ? "PASS" : "FAIL", runOk ? "INFO" : "HIGH",
                Map.of("totalRuns", dsRuns.size()),
                runOk ? "Completed offline experiment run recorded." : "No completed offline experiment run exists.",
                policyVersion, runOk ? null : "Execute an offline experiment run on this dataset."));

        boolean artOk = !runArts.isEmpty() && runArts.stream().allMatch(a -> "VERIFIED".equalsIgnoreCase(a.getIntegrityStatus()));
        checks.add(check("QG-06", "Artifact Integrity", "REPRODUCIBILITY",
                artOk ? "PASS" : (runArts.isEmpty() ? "NOT_EVALUATED" : "FAIL"),
                artOk ? "INFO" : "HIGH",
                Map.of("artifactCount", runArts.size()),
                artOk ? "All run artifacts verified." : "Artifacts missing or unverified.",
                policyVersion, artOk ? null : "Register and verify SHA-256 artifact checksums."));

        boolean bndOk = bundle != null && "COMPLETE".equalsIgnoreCase(bundle.getCompletenessStatus());
        checks.add(check("QG-07", "Evidence Bundle Completeness", "EVIDENCE",
                bndOk ? "PASS" : "FAIL", bndOk ? "INFO" : "MEDIUM",
                Map.of("bundlePresent", bundle != null),
                bndOk ? "Complete research evidence bundle present." : "Research evidence bundle missing or incomplete.",
                policyVersion, bndOk ? null : "Generate a complete research evidence bundle."));

        long criticalFails = checks.stream()
                .filter(c -> "FAIL".equals(c.get("status")) && List.of("CRITICAL", "HIGH").contains(c.get("severity")))
                .count();
        long anyFails = checks.stream().filter(c -> "FAIL".equals(c.get("status"))).count();

        String decision;
        if (ds.getEligibleCount() == 0 && dsRuns.isEmpty()) {
            decision = "INCOMPLETE";
        } else if (criticalFails > 0) {
            decision = "BLOCKED";
        } else if (anyFails > 0) {
            decision = "NEEDS_REVIEW";
        } else {
            decision = "PASS_RESEARCH_POLICY";
        }

        Double qualityScore = null;
        if (ds.getEligibleCount() > 0 || !dsRuns.isEmpty()) {
            double passed = checks.stream()
                    .mapToDouble(c -> "PASS".equals(c.get("status")) ? 1.0 : ("WARNING".equals(c.get("status")) ? 0.5 : 0.0))
                    .sum();
            qualityScore = Math.round((passed / checks.size() * 100.0) * 100.0) / 100.0;
        }

        List<String> remediations = checks.stream()
                .map(c -> (String) c.get("remediation"))
                .filter(Objects::nonNull)
                .toList();
        List<String> missingEvidence = checks.stream()
                .filter(c -> !"PASS".equals(c.get("status")))
                .map(c -> String.valueOf(c.get("checkName")))
                .toList();

        String assessmentId = "ASM-" + UUID.randomUUID().toString().substring(0, 10).toUpperCase(Locale.ROOT);
        FraudResearchGovernanceAssessment saved = assessmentRepository.save(FraudResearchGovernanceAssessment.builder()
                .assessmentId(assessmentId)
                .policyId(policyId)
                .policyVersion(policyVersion)
                .datasetVersion(datasetVersion)
                .runId(latestCompleted != null ? latestCompleted.getRunId() : null)
                .bundleId(bundle != null ? bundle.getBundleId() : null)
                .decisionStatus(decision)
                .researchQualityScore(qualityScore)
                .checksJson(toJson(checks))
                .remediationJson(toJson(remediations))
                .missingEvidenceJson(toJson(missingEvidence))
                .createdBy(sha256Short(adminEmail))
                .build());

        recordAudit("RESEARCH_GOVERNANCE_ASSESSED", "Assessed " + datasetVersion + " -> " + decision, adminEmail, ipAddress);
        return toAssessmentDto(saved);
    }

    @Override
    public Page<Map<String, Object>> getAssessments(String datasetVersion, Pageable pageable) {
        Page<FraudResearchGovernanceAssessment> page = (datasetVersion != null && !datasetVersion.isBlank())
                ? assessmentRepository.findByDatasetVersionOrderByCreatedAtDesc(datasetVersion.trim(), pageable)
                : assessmentRepository.findAllByOrderByCreatedAtDesc(pageable);
        return page.map(this::toAssessmentDto);
    }

    @Override
    public Map<String, Object> getLineage(String datasetVersion) {
        if (datasetVersion == null || datasetVersion.isBlank()) {
            return Map.of("status", "NO_DATASET_SELECTED", "nodes", List.of(), "missingLinks", List.of("DATASET"));
        }
        FraudDatasetVersion ds = datasetVersionRepository.findByDatasetVersion(datasetVersion.trim()).orElse(null);
        if (ds == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion);
        }
        List<FraudExperimentRun> runs = runRepository.findAll().stream()
                .filter(r -> datasetVersion.equals(r.getDatasetVersion()))
                .limit(10)
                .toList();
        FraudResearchEvidenceBundle bundle = bundleRepository.findAllByOrderByCreatedAtDesc(PageRequest.of(0, 20))
                .getContent().stream()
                .filter(b -> datasetVersion.equals(b.getDatasetVersion()))
                .findFirst().orElse(null);
        FraudResearchGovernanceAssessment latestAsm = assessmentRepository
                .findByDatasetVersionOrderByCreatedAtDesc(datasetVersion, PageRequest.of(0, 1))
                .getContent().stream().findFirst().orElse(null);

        List<Map<String, Object>> nodes = new ArrayList<>();
        nodes.add(node("DATASET", ds.getDatasetVersion(), ds.getExportChecksum()));
        nodes.add(node("FEATURE_MANIFEST", ds.getFeatureManifestVersion(), ds.getFeatureManifestChecksum()));
        nodes.add(node("EXPERIMENT_RUN", runs.isEmpty() ? null : runs.get(0).getRunId(), runs.isEmpty() ? null : runs.get(0).getConfigChecksum()));
        nodes.add(node("EVIDENCE_BUNDLE", bundle != null ? bundle.getBundleId() : null, bundle != null ? bundle.getBundleChecksum() : null));
        nodes.add(node("GOVERNANCE_ASSESSMENT", latestAsm != null ? latestAsm.getAssessmentId() : null, latestAsm != null ? latestAsm.getDecisionStatus() : null));

        List<String> missing = nodes.stream()
                .filter(n -> n.get("id") == null)
                .map(n -> String.valueOf(n.get("type")))
                .toList();

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("datasetVersion", ds.getDatasetVersion());
        res.put("complete", missing.isEmpty());
        res.put("missingLinks", missing);
        res.put("nodes", nodes);
        res.put("piiExcluded", true);
        return res;
    }

    @Override
    public Map<String, Object> getReproducibilityAssessment(String datasetVersion) {
        if (datasetVersion == null || datasetVersion.isBlank()) {
            return Map.of("status", "NO_DATASET_SELECTED", "missingEvidence", List.of("datasetVersion"));
        }
        FraudDatasetVersion ds = datasetVersionRepository.findByDatasetVersion(datasetVersion.trim()).orElse(null);
        if (ds == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion);
        }
        List<FraudExperimentRun> runs = runRepository.findAll().stream()
                .filter(r -> datasetVersion.equals(r.getDatasetVersion()))
                .toList();
        List<String> missing = new ArrayList<>();
        if (ds.getFeatureManifestChecksum() == null) missing.add("feature_manifest_checksum");
        if (runs.isEmpty()) missing.add("experiment_run_history");

        return Map.of(
                "datasetVersion", ds.getDatasetVersion(),
                "datasetChecksum", ds.getExportChecksum(),
                "runCount", runs.size(),
                "verificationStatus", missing.isEmpty() ? "EVIDENCE_COMPLETE" : "INCOMPLETE_REPRODUCIBILITY_EVIDENCE",
                "missingEvidence", missing,
                "limitations", List.of("Evidence completeness does not replace independent re-execution verification.")
        );
    }

    @Override
    public Map<String, Object> getRemediationRecommendations(String datasetVersion) {
        long labelCount = labelRepository.count();
        List<String> recs = new ArrayList<>();
        if (labelCount == 0) {
            recs.add("Collect genuine adjudicated fraud and legitimate cases before training or evaluating ML models.");
        }
        if (datasetVersion != null && !datasetVersion.isBlank()) {
            assessmentRepository.findByDatasetVersionOrderByCreatedAtDesc(datasetVersion.trim(), PageRequest.of(0, 1))
                    .getContent().stream().findFirst()
                    .ifPresent(a -> recs.addAll(fromJsonList(a.getRemediationJson())));
        }
        return Map.of(
                "advisoryOnly", true,
                "recommendations", recs.stream().distinct().toList()
        );
    }

    private Map<String, Object> check(
            String id, String name, String category, String status, String severity,
            Map<String, Object> evidence, String explanation, String policyVersion, String remediation
    ) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("checkId", id);
        m.put("checkName", name);
        m.put("category", category);
        m.put("status", status);
        m.put("severity", severity);
        m.put("evidence", evidence);
        m.put("explanation", explanation);
        m.put("policyVersion", policyVersion);
        m.put("remediation", remediation);
        return m;
    }

    private Map<String, Object> node(String type, String id, String ref) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("type", type);
        m.put("id", id);
        m.put("ref", ref);
        return m;
    }

    private Map<String, Object> toPolicyDto(FraudResearchPolicy p) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("policyId", p.getPolicyId());
        m.put("policyVersion", p.getPolicyVersion());
        m.put("policyName", p.getPolicyName());
        m.put("policyChecksum", p.getPolicyChecksum());
        m.put("active", p.isActive());
        m.put("createdAt", p.getCreatedAt());
        return m;
    }

    private Map<String, Object> toAssessmentDto(FraudResearchGovernanceAssessment a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("assessmentId", a.getAssessmentId());
        m.put("policyId", a.getPolicyId());
        m.put("policyVersion", a.getPolicyVersion());
        m.put("datasetVersion", a.getDatasetVersion());
        m.put("runId", a.getRunId());
        m.put("bundleId", a.getBundleId());
        m.put("decisionStatus", a.getDecisionStatus());
        m.put("researchQualityScore", a.getResearchQualityScore());
        m.put("authorizesDeployment", false);
        m.put("authorizesLiveMl", false);
        m.put("checks", fromJsonObjList(a.getChecksJson()));
        m.put("remediations", fromJsonList(a.getRemediationJson()));
        m.put("missingEvidence", fromJsonList(a.getMissingEvidenceJson()));
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    private void recordAudit(String action, String details, String adminEmail, String ipAddress) {
        auditLogRepository.save(FraudAuditLog.builder()
                .action(action)
                .details(details)
                .performedBy(adminEmail != null ? adminEmail : "system")
                .ipAddress(ipAddress)
                .build());
    }

    private String optStr(Object obj, int maxLen) {
        if (obj == null) return null;
        String s = String.valueOf(obj).trim();
        if (s.isEmpty()) return null;
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private String toJson(Object value) {
        try {
            return objectMapper.writeValueAsString(value);
        } catch (Exception ex) {
            return "{}";
        }
    }

    private Map<String, Object> fromJson(String json) {
        if (json == null || json.isBlank()) return Map.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return Map.of();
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

    private List<Map<String, Object>> fromJsonObjList(String json) {
        if (json == null || json.isBlank()) return List.of();
        try {
            return objectMapper.readValue(json, new TypeReference<>() {});
        } catch (Exception ex) {
            return List.of();
        }
    }

    private static String sha256Short(String input) {
        return sha256Hex(input == null ? "system" : input).substring(0, 16);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                hex.append(String.format("%02x", b));
            }
            return hex.toString();
        } catch (Exception ex) {
            return Integer.toHexString(input.hashCode());
        }
    }
}
