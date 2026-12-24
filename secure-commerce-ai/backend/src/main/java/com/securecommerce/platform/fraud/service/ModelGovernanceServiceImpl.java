package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import com.securecommerce.platform.fraud.entity.FraudModelEvaluation;
import com.securecommerce.platform.fraud.entity.FraudModelMetadata;
import com.securecommerce.platform.fraud.entity.FraudModelPromotionRequest;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudModelEvaluationRepository;
import com.securecommerce.platform.fraud.repository.FraudModelMetadataRepository;
import com.securecommerce.platform.fraud.repository.FraudModelPromotionRequestRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ModelGovernanceServiceImpl implements ModelGovernanceService {

    private static final Set<Integer> ALLOWED_CANARY_PCTS = Set.of(0, 1, 5, 10);
    private static final Map<String, Set<String>> ALLOWED_TRANSITIONS = Map.of(
            "INACTIVE", Set.of("SHADOW", "RETIRED"),
            "SHADOW", Set.of("CANARY", "INACTIVE", "SUSPENDED", "RETIRED"),
            "CANARY", Set.of("ACTIVE", "SHADOW", "SUSPENDED", "RETIRED"),
            "ACTIVE", Set.of("SUSPENDED", "RETIRED", "CANARY"),
            "SUSPENDED", Set.of("INACTIVE", "SHADOW", "RETIRED"),
            "RETIRED", Set.of()
    );

    private final FraudModelMetadataRepository modelMetadataRepository;
    private final FraudModelEvaluationRepository evaluationRepository;
    private final FraudModelPromotionRequestRepository promotionRequestRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> evaluatePromotionEligibility(String modelId, String evaluationId) {
        List<Map<String, Object>> checks = new ArrayList<>();
        List<String> failureReasons = new ArrayList<>();

        Optional<FraudModelMetadata> modelOpt = modelMetadataRepository.findByModelId(modelId);
        if (modelOpt.isEmpty()) {
            addCheck(checks, failureReasons, "MODEL_EXISTS", false, "Registered model not found: " + modelId);
            return buildEligibilityResult(modelId, evaluationId, false, checks, failureReasons);
        }
        FraudModelMetadata model = modelOpt.get();
        addCheck(checks, failureReasons, "MODEL_EXISTS", true, "Model found: " + model.getModelName() + " v" + model.getModelVersion());

        boolean notRetired = !"RETIRED".equalsIgnoreCase(model.getStatus());
        addCheck(checks, failureReasons, "MODEL_STATUS_ELIGIBLE", notRetired, "Current status: " + model.getStatus());

        if (evaluationId == null || evaluationId.isBlank()) {
            addCheck(checks, failureReasons, "EVALUATION_EXISTS", false, "Evaluation ID is required.");
            return buildEligibilityResult(modelId, evaluationId, false, checks, failureReasons);
        }

        Optional<FraudModelEvaluation> evalOpt = evaluationRepository.findByEvaluationId(evaluationId);
        if (evalOpt.isEmpty()) {
            addCheck(checks, failureReasons, "EVALUATION_EXISTS", false, "Evaluation report not found: " + evaluationId);
            return buildEligibilityResult(modelId, evaluationId, false, checks, failureReasons);
        }
        FraudModelEvaluation eval = evalOpt.get();
        addCheck(checks, failureReasons, "EVALUATION_EXISTS", true, "Evaluation found: " + eval.getEvaluationId());

        boolean versionMatch = Objects.equals(model.getModelVersion(), eval.getModelVersion());
        addCheck(checks, failureReasons, "MODEL_VERSION_MATCH", versionMatch,
                "Model v" + model.getModelVersion() + " vs Eval v" + eval.getModelVersion());

        boolean schemaMatch = Objects.equals(model.getFeatureSchemaVersion(), eval.getFeatureSchemaVersion());
        addCheck(checks, failureReasons, "FEATURE_SCHEMA_COMPATIBLE", schemaMatch,
                "Model schema " + model.getFeatureSchemaVersion() + " vs Eval schema " + eval.getFeatureSchemaVersion());

        boolean hasChecksum = eval.getModelChecksum() != null && !eval.getModelChecksum().isBlank();
        addCheck(checks, failureReasons, "ARTIFACT_CHECKSUM_PRESENT", hasChecksum,
                hasChecksum ? "SHA-256 checksum recorded" : "Missing model artifact checksum");

        boolean minSample = eval.getSampleSize() >= 30;
        addCheck(checks, failureReasons, "MIN_SAMPLE_SIZE", minSample,
                "Eligible sample size=" + eval.getSampleSize() + " (min 30)");

        boolean minFraud = eval.getFraudCount() >= 5;
        addCheck(checks, failureReasons, "MIN_FRAUD_COUNT", minFraud,
                "Confirmed fraud count=" + eval.getFraudCount() + " (min 5)");

        boolean minLegit = eval.getLegitimateCount() >= 5;
        addCheck(checks, failureReasons, "MIN_LEGITIMATE_COUNT", minLegit,
                "Legitimate count=" + eval.getLegitimateCount() + " (min 5)");

        boolean minCoverage = eval.getLabelCoveragePct() >= 50.0;
        addCheck(checks, failureReasons, "MIN_LABEL_COVERAGE", minCoverage,
                "Label coverage=" + eval.getLabelCoveragePct() + "% (min 50%)");

        Map<String, Object> comp = readJson(eval.getComparisonJson());
        Map<String, Object> mlM = asMap(comp.get("ml_metrics"));
        Map<String, Object> cal = readJson(eval.getCalibrationJson());

        boolean hasCoreMetrics = mlM.get("precision") != null && mlM.get("recall") != null
                && mlM.get("f1") != null && mlM.get("roc_auc") != null && mlM.get("pr_auc") != null;
        addCheck(checks, failureReasons, "ML_METRICS_PRESENT", hasCoreMetrics,
                hasCoreMetrics ? "Precision, Recall, F1, ROC-AUC, PR-AUC present" : "Missing core ML evaluation metrics");

        boolean hasBrier = mlM.get("brier_score") != null || cal.get("brier_score") != null;
        addCheck(checks, failureReasons, "CALIBRATION_METRICS_PRESENT", hasBrier,
                hasBrier ? "Brier score / calibration metrics recorded" : "Missing calibration metrics");

        boolean eligible = failureReasons.isEmpty();
        return buildEligibilityResult(modelId, evaluationId, eligible, checks, failureReasons);
    }

    @Override
    @Transactional
    public Map<String, Object> createPromotionRequest(Map<String, Object> payload, String requesterEmail, String ipAddress) {
        if (requesterEmail == null || requesterEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated admin identity required.");
        }
        String modelId = str(payload.get("modelId"));
        String targetStatus = str(payload.get("targetStatus")).toUpperCase(Locale.ROOT);
        String deploymentMode = strOrDefault(payload.get("deploymentMode"), targetStatus);
        String evaluationId = str(payload.get("evaluationId"));
        String reason = str(payload.get("reason"));
        int canaryPct = intVal(payload.get("canaryPercentage"), 0);
        double ruleWeight = doubleVal(payload.get("ruleWeight"), 1.0);
        double mlWeight = doubleVal(payload.get("mlWeight"), 0.0);

        if (modelId.isBlank() || targetStatus.isBlank() || evaluationId.isBlank() || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "modelId, targetStatus, evaluationId, and reason are required.");
        }
        if (!ALLOWED_CANARY_PCTS.contains(canaryPct)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "canaryPercentage must be one of 0, 1, 5, or 10.");
        }
        if (!Double.isFinite(ruleWeight) || !Double.isFinite(mlWeight)
                || ruleWeight < 0.0 || mlWeight < 0.0 || Math.abs((ruleWeight + mlWeight) - 1.0) > 1e-6) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "ruleWeight and mlWeight must be non-negative and sum to 1.0.");
        }

        FraudModelMetadata model = modelMetadataRepository.findByModelId(modelId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Model not found: " + modelId));

        String currentStatus = model.getStatus().toUpperCase(Locale.ROOT);
        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(currentStatus, Set.of());
        if (!allowed.contains(targetStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Invalid lifecycle transition from " + currentStatus + " to " + targetStatus);
        }

        if (promotionRequestRepository.existsByModelIdAndModelVersionAndTargetStatusAndRequestStatus(
                modelId, model.getModelVersion(), targetStatus, "PENDING")) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A PENDING promotion request already exists for this model version and target status.");
        }

        // Enforce eligibility checks before allowing promotion request
        Map<String, Object> eligibility = evaluatePromotionEligibility(modelId, evaluationId);
        if (!Boolean.TRUE.equals(eligibility.get("eligible"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Model is ineligible for promotion: " + eligibility.get("reasons"));
        }

        String requestId = "promo_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);
        FraudModelPromotionRequest req = FraudModelPromotionRequest.builder()
                .requestId(requestId)
                .modelId(model.getModelId())
                .modelVersion(model.getModelVersion())
                .currentStatus(currentStatus)
                .targetStatus(targetStatus)
                .deploymentMode(deploymentMode)
                .canaryPercentage(canaryPct)
                .ruleWeight(ruleWeight)
                .mlWeight(mlWeight)
                .evaluationId(evaluationId)
                .reason(reason)
                .requestedBy(requesterEmail.trim())
                .requestStatus("PENDING")
                .expiresAt(Instant.now().plus(7, ChronoUnit.DAYS))
                .build();

        promotionRequestRepository.save(req);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("MODEL_PROMOTION_REQUESTED")
                .performedBy(requesterEmail)
                .ipAddress(ipAddress)
                .details(String.format("Requested promotion %s: %s v%s (%s -> %s, canary=%d%%, eval=%s)",
                        requestId, modelId, model.getModelVersion(), currentStatus, targetStatus, canaryPct, evaluationId))
                .build());

        return toDto(req);
    }

    @Override
    @Transactional
    public Map<String, Object> approvePromotionRequest(String requestId, String approverEmail, String notes, String ipAddress) {
        if (approverEmail == null || approverEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated approver identity required.");
        }

        FraudModelPromotionRequest req = promotionRequestRepository.findByRequestIdForUpdate(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Promotion request not found: " + requestId));

        if (!"PENDING".equalsIgnoreCase(req.getRequestStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Promotion request is already " + req.getRequestStatus() + " and cannot be approved.");
        }

        if (Instant.now().isAfter(req.getExpiresAt())) {
            req.setRequestStatus("EXPIRED");
            promotionRequestRepository.save(req);
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Promotion request has expired.");
        }

        // Strict Dual-Approval Guard: prevent self-approval
        if (req.getRequestedBy().equalsIgnoreCase(approverEmail.trim())) {
            throw new ResponseStatusException(HttpStatus.FORBIDDEN,
                    "Self-approval is prohibited. A different administrator must approve this promotion request.");
        }

        FraudModelMetadata model = modelMetadataRepository.findByModelId(req.getModelId())
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Model not found: " + req.getModelId()));

        if (!Objects.equals(model.getModelVersion(), req.getModelVersion())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Model version changed since request creation.");
        }

        Set<String> allowed = ALLOWED_TRANSITIONS.getOrDefault(model.getStatus().toUpperCase(Locale.ROOT), Set.of());
        if (!allowed.contains(req.getTargetStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Lifecycle transition no longer valid from " + model.getStatus() + " to " + req.getTargetStatus());
        }

        Map<String, Object> eligibility = evaluatePromotionEligibility(req.getModelId(), req.getEvaluationId());
        if (!Boolean.TRUE.equals(eligibility.get("eligible"))) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Model no longer meets promotion eligibility: " + eligibility.get("reasons"));
        }

        req.setRequestStatus("APPROVED");
        req.setReviewedBy(approverEmail.trim());
        req.setReviewNotes(notes);
        req.setReviewedAt(Instant.now());
        promotionRequestRepository.save(req);

        model.setStatus(req.getTargetStatus());
        modelMetadataRepository.save(model);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("MODEL_PROMOTION_APPROVED")
                .performedBy(approverEmail)
                .ipAddress(ipAddress)
                .details(String.format("Approved promotion %s (requestedBy=%s): %s v%s -> %s",
                        requestId, req.getRequestedBy(), req.getModelId(), req.getModelVersion(), req.getTargetStatus()))
                .build());

        return toDto(req);
    }

    @Override
    @Transactional
    public Map<String, Object> rejectPromotionRequest(String requestId, String reviewerEmail, String notes, String ipAddress) {
        if (reviewerEmail == null || reviewerEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Authenticated reviewer identity required.");
        }

        FraudModelPromotionRequest req = promotionRequestRepository.findByRequestIdForUpdate(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Promotion request not found: " + requestId));

        if (!"PENDING".equalsIgnoreCase(req.getRequestStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Promotion request is already " + req.getRequestStatus() + ".");
        }

        req.setRequestStatus("REJECTED");
        req.setReviewedBy(reviewerEmail.trim());
        req.setReviewNotes(notes);
        req.setReviewedAt(Instant.now());
        promotionRequestRepository.save(req);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("MODEL_PROMOTION_REJECTED")
                .performedBy(reviewerEmail)
                .ipAddress(ipAddress)
                .details(String.format("Rejected promotion %s: %s v%s (notes=%s)",
                        requestId, req.getModelId(), req.getModelVersion(), notes != null ? notes : ""))
                .build());

        return toDto(req);
    }

    @Override
    public Page<Map<String, Object>> getPromotionRequests(Pageable pageable) {
        return promotionRequestRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toDto);
    }

    @Override
    public Map<String, Object> getPromotionRequestDetail(String requestId) {
        FraudModelPromotionRequest req = promotionRequestRepository.findByRequestId(requestId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Promotion request not found: " + requestId));
        return toDto(req);
    }

    @Override
    public Page<Map<String, Object>> getGovernanceHistory(Pageable pageable) {
        return auditLogRepository.findAllByOrderByCreatedAtDesc(pageable).map(log -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", log.getId());
            m.put("action", log.getAction());
            m.put("performedBy", log.getPerformedBy());
            m.put("details", log.getDetails());
            m.put("createdAt", log.getCreatedAt());
            return m;
        });
    }

    private void addCheck(List<Map<String, Object>> checks, List<String> reasons, String code, boolean passed, String detail) {
        checks.add(Map.of("code", code, "passed", passed, "detail", detail));
        if (!passed) {
            reasons.add(code + ": " + detail);
        }
    }

    private Map<String, Object> buildEligibilityResult(
            String modelId, String evaluationId, boolean eligible,
            List<Map<String, Object>> checks, List<String> reasons
    ) {
        Map<String, Object> res = new LinkedHashMap<>();
        res.put("modelId", modelId);
        res.put("evaluationId", evaluationId);
        res.put("eligible", eligible);
        res.put("checks", checks);
        res.put("reasons", reasons);
        return res;
    }

    private Map<String, Object> toDto(FraudModelPromotionRequest r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("requestId", r.getRequestId());
        m.put("modelId", r.getModelId());
        m.put("modelVersion", r.getModelVersion());
        m.put("currentStatus", r.getCurrentStatus());
        m.put("targetStatus", r.getTargetStatus());
        m.put("deploymentMode", r.getDeploymentMode());
        m.put("canaryPercentage", r.getCanaryPercentage());
        m.put("ruleWeight", r.getRuleWeight());
        m.put("mlWeight", r.getMlWeight());
        m.put("evaluationId", r.getEvaluationId());
        m.put("reason", r.getReason());
        m.put("requestedBy", r.getRequestedBy());
        m.put("requestStatus", r.getRequestStatus());
        m.put("reviewedBy", r.getReviewedBy());
        m.put("reviewNotes", r.getReviewNotes());
        m.put("reviewedAt", r.getReviewedAt());
        m.put("expiresAt", r.getExpiresAt());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    private Map<String, Object> readJson(String raw) {
        try {
            return objectMapper.readValue(raw, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object o) {
        return o instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static String str(Object o) { return o == null ? "" : String.valueOf(o).trim(); }
    private static String strOrDefault(Object o, String d) { String s = str(o); return s.isBlank() ? d : s; }
    private static int intVal(Object o, int d) { return o instanceof Number n ? n.intValue() : d; }
    private static double doubleVal(Object o, double d) { return o instanceof Number n ? n.doubleValue() : d; }
}
