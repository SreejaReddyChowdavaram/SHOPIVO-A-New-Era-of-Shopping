package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.regex.Pattern;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ModelLifecycleGovernanceServiceImpl implements ModelLifecycleGovernanceService {

    private static final String EXPECTED_SCHEMA_VERSION = "1.0.0";
    private static final Pattern SHA256_HEX = Pattern.compile("^[a-fA-F0-9]{64}$");

    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "REGISTERED", Set.of("VALIDATION_PENDING", "REJECTED", "ARCHIVED"),
            "VALIDATION_PENDING", Set.of("VALIDATED", "REJECTED", "ARCHIVED"),
            "VALIDATED", Set.of("APPROVED", "REJECTED", "ARCHIVED"),
            "APPROVED", Set.of("ARCHIVED"),
            "REJECTED", Set.of("VALIDATION_PENDING", "ARCHIVED"),
            "ARCHIVED", Set.of()
    );

    private final FraudModelMetadataRepository modelRepository;
    private final FraudModelGovernanceAuditRepository auditRepository;
    private final FraudModelEvaluationRepository evaluationRepository;
    private final FraudMlExperimentRepository experimentRepository;
    private final FraudAuditLogRepository fraudAuditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Page<Map<String, Object>> listModels(Pageable pageable) {
        return modelRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toModelDto);
    }

    @Override
    public Page<Map<String, Object>> getModelHistory(String modelId, Pageable pageable) {
        requireModel(modelId);
        return auditRepository.findByModelIdOrderByCreatedAtDesc(modelId, pageable).map(this::toAuditDto);
    }

    @Override
    public Map<String, Object> getValidationEvidence(String modelId) {
        FraudModelMetadata model = requireModel(modelId);
        return evaluateValidationGate(model);
    }

    @Override
    @Transactional
    public Map<String, Object> submitForValidation(String modelId, Map<String, Object> payload, String adminId, String correlationId) {
        FraudModelMetadata model = requireModel(modelId);
        String prev = normGov(model.getGovernanceStatus());
        ensureTransition(prev, "VALIDATION_PENDING");

        if (payload != null) {
            if (payload.get("validationReportRef") != null) model.setValidationReportRef(str(payload.get("validationReportRef")));
            if (payload.get("experimentId") != null) model.setExperimentId(str(payload.get("experimentId")));
            if (payload.get("datasetChecksum") != null) model.setDatasetChecksum(str(payload.get("datasetChecksum")));
            if (payload.get("featureManifestChecksum") != null) model.setFeatureManifestChecksum(str(payload.get("featureManifestChecksum")));
            if (payload.get("artifactChecksum") != null) model.setArtifactChecksum(str(payload.get("artifactChecksum")));
            if (payload.get("governanceNotes") != null) model.setGovernanceNotes(str(payload.get("governanceNotes")));
        }

        // Keep runtime status strictly INACTIVE
        model.setStatus("INACTIVE");
        Map<String, Object> gate = evaluateValidationGate(model);
        boolean passed = Boolean.TRUE.equals(gate.get("eligibleForApproval"));

        if (passed) {
            model.setGovernanceStatus("VALIDATED");
            model.setValidationStatus("VALIDATED");
            model.setValidatedAt(Instant.now());
        } else {
            model.setGovernanceStatus("VALIDATION_PENDING");
            model.setValidationStatus("VALIDATION_INCOMPLETE");
        }
        modelRepository.save(model);

        recordAudit(model.getModelId(), "SUBMIT_VALIDATION", prev, model.getGovernanceStatus(),
                adminId, "Submitted for governance validation (passed=" + passed + ")",
                model.getArtifactChecksum(), correlationId);

        Map<String, Object> res = toModelDto(model);
        res.put("validationGate", gate);
        return res;
    }

    @Override
    @Transactional
    public Map<String, Object> approveModel(String modelId, String notes, String adminId, String correlationId) {
        if (adminId == null || adminId.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Administrator identity required.");
        }
        FraudModelMetadata model = requireModel(modelId);
        String prev = normGov(model.getGovernanceStatus());
        if ("APPROVED".equals(prev)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Model is already APPROVED.");
        }
        ensureTransition(prev, "APPROVED");

        Map<String, Object> gate = evaluateValidationGate(model);
        if (!Boolean.TRUE.equals(gate.get("eligibleForApproval"))) {
            @SuppressWarnings("unchecked")
            List<String> reasons = (List<String>) gate.getOrDefault("failureReasons", List.of("Validation gate failed."));
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Approval blocked by validation gate: " + String.join("; ", reasons));
        }

        model.setGovernanceStatus("APPROVED");
        model.setApprovedAt(Instant.now());
        model.setApprovedBy(adminId);
        if (notes != null && !notes.isBlank()) {
            model.setGovernanceNotes(notes.trim());
        }
        // CRITICAL: Approved models MUST remain INACTIVE; never activate live inference
        model.setStatus("INACTIVE");
        modelRepository.save(model);

        recordAudit(model.getModelId(), "APPROVE_MODEL", prev, "APPROVED",
                adminId, notes != null ? notes.trim() : "Approved for offline governance registry (remains INACTIVE)",
                model.getArtifactChecksum(), correlationId);

        return toModelDto(model);
    }

    @Override
    @Transactional
    public Map<String, Object> rejectModel(String modelId, String reason, String adminId, String correlationId) {
        if (reason == null || reason.trim().length() < 3) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Rejection reason is required (minimum 3 characters).");
        }
        FraudModelMetadata model = requireModel(modelId);
        String prev = normGov(model.getGovernanceStatus());
        ensureTransition(prev, "REJECTED");

        model.setGovernanceStatus("REJECTED");
        model.setRejectedAt(Instant.now());
        model.setRejectionReason(reason.trim());
        model.setStatus("INACTIVE");
        modelRepository.save(model);

        recordAudit(model.getModelId(), "REJECT_MODEL", prev, "REJECTED",
                adminId, reason.trim(), model.getArtifactChecksum(), correlationId);

        return toModelDto(model);
    }

    @Override
    @Transactional
    public Map<String, Object> archiveModel(String modelId, String reason, String adminId, String correlationId) {
        FraudModelMetadata model = requireModel(modelId);
        String prev = normGov(model.getGovernanceStatus());
        ensureTransition(prev, "ARCHIVED");

        model.setGovernanceStatus("ARCHIVED");
        model.setArchivedAt(Instant.now());
        model.setStatus("RETIRED");
        if (reason != null && !reason.isBlank()) {
            model.setGovernanceNotes(reason.trim());
        }
        modelRepository.save(model);

        recordAudit(model.getModelId(), "ARCHIVE_MODEL", prev, "ARCHIVED",
                adminId, reason != null && !reason.isBlank() ? reason.trim() : "Model archived",
                model.getArtifactChecksum(), correlationId);

        return toModelDto(model);
    }

    @Override
    public Map<String, Object> compareCandidates(List<String> modelIds) {
        List<FraudModelMetadata> list;
        if (modelIds == null || modelIds.isEmpty()) {
            list = modelRepository.findByGovernanceStatusInOrderByCreatedAtDesc(List.of("APPROVED", "VALIDATED"));
        } else {
            list = modelIds.stream().map(modelRepository::findByModelId).filter(Optional::isPresent).map(Optional::get).toList();
        }
        return Map.of(
                "advisoryOnly", true,
                "liveInferenceDisabled", true,
                "candidates", list.stream().map(this::toModelDto).toList()
        );
    }

    @Override
    public Map<String, Object> getGovernanceStats() {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        for (String st : List.of("REGISTERED", "VALIDATION_PENDING", "VALIDATED", "APPROVED", "REJECTED", "ARCHIVED")) {
            byStatus.put(st, modelRepository.countByGovernanceStatus(st));
        }
        return Map.of(
                "totalModels", modelRepository.count(),
                "statusCounts", byStatus,
                "approvedModelsRemainInactive", true,
                "ruleEngineAuthoritative", true
        );
    }

    private Map<String, Object> evaluateValidationGate(FraudModelMetadata model) {
        List<Map<String, Object>> checks = new ArrayList<>();
        List<String> failures = new ArrayList<>();

        boolean notArchived = !"ARCHIVED".equalsIgnoreCase(normGov(model.getGovernanceStatus()));
        addCheck(checks, failures, "NOT_ARCHIVED", notArchived, notArchived ? "Model is not archived" : "Archived models cannot be approved");

        boolean schemaCompat = EXPECTED_SCHEMA_VERSION.equals(model.getFeatureSchemaVersion());
        addCheck(checks, failures, "SCHEMA_COMPATIBLE", schemaCompat,
                schemaCompat ? "Feature schema 1.0.0 compatible" : "Incompatible feature schema: " + model.getFeatureSchemaVersion());

        boolean dsChecksumOk = isSha256(model.getDatasetChecksum());
        addCheck(checks, failures, "DATASET_CHECKSUM", dsChecksumOk,
                dsChecksumOk ? "Dataset SHA-256 checksum present" : "Missing or invalid dataset SHA-256 checksum");

        boolean manChecksumOk = isSha256(model.getFeatureManifestChecksum());
        addCheck(checks, failures, "MANIFEST_CHECKSUM", manChecksumOk,
                manChecksumOk ? "Feature manifest SHA-256 checksum valid" : "Missing or invalid feature manifest checksum");

        boolean artChecksumOk = isSha256(model.getArtifactChecksum());
        addCheck(checks, failures, "ARTIFACT_CHECKSUM", artChecksumOk,
                artChecksumOk ? "Artifact SHA-256 checksum valid" : "Missing or invalid artifact SHA-256 checksum");

        // Verify attached validation report or experiment
        Optional<FraudModelEvaluation> evalOpt = model.getValidationReportRef() != null && !model.getValidationReportRef().isBlank()
                ? evaluationRepository.findByEvaluationId(model.getValidationReportRef())
                : Optional.empty();
        Optional<FraudMlExperiment> expOpt = model.getExperimentId() != null && !model.getExperimentId().isBlank()
                ? experimentRepository.findByExperimentId(model.getExperimentId())
                : Optional.empty();

        boolean reportExists = evalOpt.isPresent() || expOpt.isPresent();
        addCheck(checks, failures, "VALIDATION_REPORT_EXISTS", reportExists,
                reportExists ? "Validation evidence found" : "No linked evaluation report or experiment found");

        boolean evalNotFailed = true;
        boolean checksumMatchesEvidence = true;
        boolean generalizationPresent = false;
        if (evalOpt.isPresent()) {
            FraudModelEvaluation ev = evalOpt.get();
            evalNotFailed = ev.getSampleSize() >= 30 && ev.getFraudCount() >= 5 && ev.getLegitimateCount() >= 5 && ev.getLabelCoveragePct() >= 50.0;
            if (ev.getModelChecksum() != null && isSha256(model.getArtifactChecksum())) {
                checksumMatchesEvidence = ev.getModelChecksum().equalsIgnoreCase(model.getArtifactChecksum());
            }
            generalizationPresent = true;
        }
        if (expOpt.isPresent()) {
            FraudMlExperiment ex = expOpt.get();
            boolean expOk = "COMPLETED".equalsIgnoreCase(ex.getStatus())
                    && !"FAILED".equalsIgnoreCase(ex.getValidationStatus());
            evalNotFailed = evalNotFailed && expOk;
            if (ex.getArtifactChecksum() != null && isSha256(model.getArtifactChecksum())) {
                checksumMatchesEvidence = checksumMatchesEvidence && ex.getArtifactChecksum().equalsIgnoreCase(model.getArtifactChecksum());
            }
            generalizationPresent = ex.getValidationReportJson() != null && !ex.getValidationReportJson().equals("{}");
        }
        addCheck(checks, failures, "EVALUATION_PASSED", reportExists && evalNotFailed,
                (reportExists && evalNotFailed) ? "Evaluation passed minimum criteria" : "Evaluation failed or below minimum sample criteria");
        addCheck(checks, failures, "CHECKSUM_INTEGRITY_MATCH", reportExists && checksumMatchesEvidence,
                checksumMatchesEvidence ? "Artifact checksum matches attached evidence" : "Artifact checksum mismatch (possible tampering)");
        addCheck(checks, failures, "GENERALIZATION_EVIDENCE", generalizationPresent,
                generalizationPresent ? "Generalization / validation evidence attached" : "Missing generalization validation evidence");

        Map<String, Object> metrics = readJson(model.getEvaluationMetrics());
        boolean hasMetrics = metrics.get("f1") != null || metrics.get("precision") != null || metrics.get("auc_roc") != null;
        addCheck(checks, failures, "REQUIRED_METRICS", hasMetrics,
                hasMetrics ? "Evaluation metrics recorded" : "Missing required evaluation metrics");

        return Map.of(
                "modelId", model.getModelId(),
                "eligibleForApproval", failures.isEmpty(),
                "checks", checks,
                "failureReasons", failures
        );
    }

    private void ensureTransition(String from, String to) {
        if (!ALLOWED_TRANSITIONS.getOrDefault(from, Set.of()).contains(to)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Invalid governance lifecycle transition: " + from + " -> " + to);
        }
    }

    private FraudModelMetadata requireModel(String modelId) {
        return modelRepository.findByModelId(modelId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Model not found: " + modelId));
    }

    private void recordAudit(String modelId, String action, String prev, String next, String adminId,
                             String reason, String checksum, String correlationId) {
        auditRepository.save(FraudModelGovernanceAudit.builder()
                .modelId(modelId)
                .action(action)
                .previousStatus(prev)
                .newStatus(next)
                .administratorId(adminId != null ? adminId : "ADMIN")
                .reason(reason)
                .evidenceChecksum(checksum)
                .correlationId(correlationId)
                .build());
        fraudAuditLogRepository.save(FraudAuditLog.builder()
                .action("MODEL_GOV_" + action)
                .performedBy(adminId != null ? adminId : "ADMIN")
                .details(String.format("Model %s: %s -> %s (%s)", modelId, prev, next, reason))
                .build());
    }

    private Map<String, Object> toModelDto(FraudModelMetadata m) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("modelId", m.getModelId());
        dto.put("modelName", m.getModelName());
        dto.put("modelVersion", m.getModelVersion());
        dto.put("modelType", m.getModelType());
        dto.put("runtimeStatus", m.getStatus());
        dto.put("governanceStatus", normGov(m.getGovernanceStatus()));
        dto.put("validationStatus", m.getValidationStatus());
        dto.put("validationReportRef", m.getValidationReportRef());
        dto.put("experimentId", m.getExperimentId());
        dto.put("trainingDatasetVersion", m.getTrainingDatasetVersion());
        dto.put("datasetChecksum", m.getDatasetChecksum());
        dto.put("featureSchemaVersion", m.getFeatureSchemaVersion());
        dto.put("featureManifestChecksum", m.getFeatureManifestChecksum());
        dto.put("artifactChecksum", m.getArtifactChecksum());
        dto.put("evaluationMetrics", readJson(m.getEvaluationMetrics()));
        dto.put("validatedAt", m.getValidatedAt());
        dto.put("approvedAt", m.getApprovedAt());
        dto.put("approvedBy", m.getApprovedBy());
        dto.put("rejectedAt", m.getRejectedAt());
        dto.put("rejectionReason", m.getRejectionReason());
        dto.put("archivedAt", m.getArchivedAt());
        dto.put("governanceNotes", m.getGovernanceNotes());
        dto.put("createdAt", m.getCreatedAt());
        dto.put("updatedAt", m.getUpdatedAt());
        return dto;
    }

    private Map<String, Object> toAuditDto(FraudModelGovernanceAudit a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", a.getId());
        m.put("modelId", a.getModelId());
        m.put("action", a.getAction());
        m.put("previousStatus", a.getPreviousStatus());
        m.put("newStatus", a.getNewStatus());
        m.put("administratorId", a.getAdministratorId());
        m.put("reason", a.getReason());
        m.put("evidenceChecksum", a.getEvidenceChecksum());
        m.put("correlationId", a.getCorrelationId());
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    private static void addCheck(List<Map<String, Object>> checks, List<String> failures, String code, boolean passed, String msg) {
        checks.add(Map.of("check", code, "passed", passed, "message", msg));
        if (!passed) failures.add(code + ": " + msg);
    }

    private static boolean isSha256(String s) {
        return s != null && SHA256_HEX.matcher(s.trim()).matches();
    }

    private static String normGov(String s) {
        return s == null || s.isBlank() ? "REGISTERED" : s.trim().toUpperCase(Locale.ROOT);
    }

    private static String str(Object o) {
        return o == null ? null : String.valueOf(o).trim();
    }

    private Map<String, Object> readJson(String raw) {
        if (raw == null || raw.isBlank()) return Map.of();
        try { return objectMapper.readValue(raw, new TypeReference<>() {}); } catch (Exception e) { return Map.of(); }
    }
}
