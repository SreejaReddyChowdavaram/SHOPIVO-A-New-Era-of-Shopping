package com.securecommerce.platform.fraud.controller;

import com.securecommerce.platform.common.ApiResponse;
import com.securecommerce.platform.fraud.dto.*;
import com.securecommerce.platform.fraud.entity.AlertSeverity;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.fraud.entity.RiskLevel;
import com.securecommerce.platform.fraud.service.CanaryAndHybridService;
import com.securecommerce.platform.fraud.service.DatasetOperationsService;
import com.securecommerce.platform.fraud.service.ExperimentService;
import com.securecommerce.platform.fraud.service.FraudDetectionService;
import com.securecommerce.platform.fraud.service.FraudIntelligenceService;
import com.securecommerce.platform.fraud.service.ModelEvaluationService;
import com.securecommerce.platform.fraud.service.ModelGovernanceService;
import com.securecommerce.platform.fraud.service.ShadowEvaluationService;
import com.securecommerce.platform.user.entity.User;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.format.annotation.DateTimeFormat;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.Instant;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/admin/fraud")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminFraudController {

    private final FraudDetectionService fraudDetectionService;
    private final FraudIntelligenceService fraudIntelligenceService;
    private final ShadowEvaluationService shadowEvaluationService;
    private final ModelEvaluationService modelEvaluationService;
    private final ModelGovernanceService modelGovernanceService;
    private final CanaryAndHybridService canaryAndHybridService;
    private final DatasetOperationsService datasetOperationsService;
    private final ExperimentService experimentService;
    private final com.securecommerce.platform.fraud.service.FraudCollectionHealthService collectionHealthService;
    private final com.securecommerce.platform.fraud.service.ModelLifecycleGovernanceService lifecycleGovernanceService;
    private final com.securecommerce.platform.fraud.service.MlMonitoringService mlMonitoringService;
    private final com.securecommerce.platform.fraud.service.TrustedLabelService trustedLabelService;
    private final com.securecommerce.platform.fraud.service.ResearchIntelligenceService researchIntelligenceService;
    private final com.securecommerce.platform.fraud.service.ResearchValidationService researchValidationService;
    private final com.securecommerce.platform.fraud.service.ExperimentOrchestrationService orchestrationService;
    private final com.securecommerce.platform.fraud.service.ResearchGovernanceService researchGovernanceService;
    private final com.securecommerce.platform.fraud.service.ResearchAnalyticsService researchAnalyticsService;
    private final com.securecommerce.platform.fraud.service.ResearchInsightService researchInsightService;
    private final com.securecommerce.platform.fraud.service.ResearchPlatformHealthService platformHealthService;
    private final com.securecommerce.platform.fraud.service.ResearchSecurityService researchSecurityService;
    private final com.securecommerce.platform.fraud.service.OperationalResilienceService operationalResilienceService;
    private final com.securecommerce.platform.fraud.service.DeploymentReadinessService deploymentReadinessService;

    @GetMapping("/overview")
    public ResponseEntity<ApiResponse<FraudOverviewResponse>> getOverview() {
        FraudOverviewResponse overview = fraudDetectionService.getOverview();
        return ResponseEntity.ok(ApiResponse.success("Fraud overview retrieved successfully", overview));
    }

    @GetMapping("/alerts")
    public ResponseEntity<ApiResponse<Page<FraudAlertResponse>>> getAlerts(
            @RequestParam(required = false) AlertStatus status,
            @RequestParam(required = false) AlertSeverity severity,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        Page<FraudAlertResponse> alerts;
        if (startDate != null || endDate != null) {
            alerts = fraudDetectionService.getAlertsAdvanced(status, severity, startDate, endDate, pageable);
        } else {
            alerts = fraudDetectionService.getAlerts(status, severity, pageable);
        }
        return ResponseEntity.ok(ApiResponse.success("Fraud alerts retrieved successfully", alerts));
    }

    @GetMapping("/alerts/{id}")
    public ResponseEntity<ApiResponse<FraudAlertResponse>> getAlertById(@PathVariable Long id) {
        FraudAlertResponse alert = fraudDetectionService.getAlertById(id);
        return ResponseEntity.ok(ApiResponse.success("Fraud alert details retrieved", alert));
    }

    @RequestMapping(value = "/alerts/{id}/resolve", method = {RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<ApiResponse<FraudAlertResponse>> resolveAlert(
            @PathVariable Long id,
            @Valid @RequestBody FraudResolveAlertRequest request,
            @AuthenticationPrincipal User admin
    ) {
        FraudAlertResponse resolved = fraudDetectionService.resolveAlert(id, request, admin);
        return ResponseEntity.ok(ApiResponse.success("Fraud alert updated successfully", resolved));
    }

    @RequestMapping(value = "/alerts/{id}/adjudicate", method = {RequestMethod.PUT, RequestMethod.POST})
    public ResponseEntity<ApiResponse<FraudAlertResponse>> adjudicateAlert(
            @PathVariable Long id,
            @Valid @RequestBody FraudAdjudicateRequest request,
            @AuthenticationPrincipal User admin
    ) {
        FraudAlertResponse adjudicated = fraudDetectionService.adjudicateAlert(id, request, admin);
        return ResponseEntity.ok(ApiResponse.success("Fraud alert adjudicated successfully", adjudicated));
    }

    @GetMapping({"/scores/{orderId}", "/orders/{orderId}/risk"})
    public ResponseEntity<ApiResponse<FraudRiskScoreResponse>> getRiskScoreForOrder(@PathVariable Long orderId) {
        FraudRiskScoreResponse score = fraudDetectionService.getRiskScoreForOrder(orderId);
        return ResponseEntity.ok(ApiResponse.success("Order risk score retrieved", score));
    }

    @GetMapping({"/explanations/{orderId}", "/orders/{orderId}/explanation"})
    public ResponseEntity<ApiResponse<FraudRiskExplanationResponse>> getExplanationForOrder(@PathVariable Long orderId) {
        FraudRiskExplanationResponse explanation = fraudDetectionService.getExplanationForOrder(orderId);
        return ResponseEntity.ok(ApiResponse.success("Order fraud risk explanation retrieved", explanation));
    }

    @GetMapping({"/investigation/{userId}", "/users/{userId}/investigate"})
    public ResponseEntity<ApiResponse<FraudInvestigationResponse>> getInvestigationProfile(@PathVariable Long userId) {
        FraudInvestigationResponse profile = fraudDetectionService.getInvestigationProfile(userId);
        return ResponseEntity.ok(ApiResponse.success("User fraud investigation profile retrieved", profile));
    }

    @GetMapping("/trust-scores")
    public ResponseEntity<ApiResponse<List<TrustScoreResponse>>> getTrustScores(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)), Sort.by("id").ascending());
        List<TrustScoreResponse> scores = fraudDetectionService.getTrustScores(pageable);
        return ResponseEntity.ok(ApiResponse.success("Trust scores retrieved successfully", scores));
    }

    @GetMapping("/users/{userId}/trust-score")
    public ResponseEntity<ApiResponse<TrustScoreResponse>> getUserTrustScore(@PathVariable Long userId) {
        TrustScoreResponse trustScore = fraudDetectionService.getUserTrustScore(userId);
        return ResponseEntity.ok(ApiResponse.success("User trust score retrieved", trustScore));
    }

    // ─── FRAUD INTELLIGENCE & ML READINESS (PHASE 3) ───────────────────

    @GetMapping("/intelligence/overview")
    public ResponseEntity<ApiResponse<FraudIntelligenceOverviewResponse>> getIntelligenceOverview() {
        FraudIntelligenceOverviewResponse overview = fraudIntelligenceService.getOverview();
        return ResponseEntity.ok(ApiResponse.success("Fraud intelligence overview retrieved successfully", overview));
    }

    @GetMapping("/intelligence/trends")
    public ResponseEntity<ApiResponse<List<FraudTrendItemResponse>>> getIntelligenceTrends(
            @RequestParam(defaultValue = "14") int days
    ) {
        List<FraudTrendItemResponse> trends = fraudIntelligenceService.getTrends(days);
        return ResponseEntity.ok(ApiResponse.success("Fraud intelligence trends retrieved successfully", trends));
    }

    @GetMapping("/intelligence/rules")
    public ResponseEntity<ApiResponse<List<RulePerformanceResponse>>> getRulePerformance() {
        List<RulePerformanceResponse> rules = fraudIntelligenceService.getRulePerformance();
        return ResponseEntity.ok(ApiResponse.success("Fraud rule performance retrieved successfully", rules));
    }

    @GetMapping({"/intelligence/outcomes", "/intelligence/false-positives"})
    public ResponseEntity<ApiResponse<FalsePositiveAnalysisResponse>> getFalsePositiveAnalysis() {
        FalsePositiveAnalysisResponse analysis = fraudIntelligenceService.getFalsePositiveAnalysis();
        return ResponseEntity.ok(ApiResponse.success("False positive analysis retrieved successfully", analysis));
    }

    @GetMapping("/intelligence/features")
    public ResponseEntity<ApiResponse<FeatureQualityReportResponse>> getFeatureQualityReport() {
        FeatureQualityReportResponse report = fraudIntelligenceService.getFeatureQualityReport();
        return ResponseEntity.ok(ApiResponse.success("Feature quality and schema report retrieved successfully", report));
    }

    @GetMapping("/dataset/metadata")
    public ResponseEntity<ApiResponse<DatasetMetadataResponse>> getDatasetMetadata() {
        DatasetMetadataResponse metadata = fraudIntelligenceService.getDatasetMetadata();
        return ResponseEntity.ok(ApiResponse.success("Historical dataset metadata retrieved successfully", metadata));
    }

    @GetMapping(value = "/dataset/export", produces = "text/csv")
    public ResponseEntity<String> exportDataset(
            @RequestParam(defaultValue = "false") boolean includeUnlabeled,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String adminEmail = admin != null ? admin.getEmail() : "ADMIN";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        String csvData = fraudIntelligenceService.exportHistoricalDatasetCsv(includeUnlabeled, adminEmail, ip);

        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"shopivo_fraud_dataset.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csvData);
    }

    @GetMapping("/models")
    public ResponseEntity<ApiResponse<List<FraudModelMetadataDto>>> getModelRegistry() {
        List<FraudModelMetadataDto> models = fraudIntelligenceService.getModelMetadataList();
        return ResponseEntity.ok(ApiResponse.success("Fraud model registry retrieved successfully", models));
    }

    @PostMapping("/models")
    public ResponseEntity<ApiResponse<FraudModelMetadataDto>> registerModel(
            @Valid @RequestBody FraudModelMetadataDto dto,
            @AuthenticationPrincipal User admin
    ) {
        String adminEmail = admin != null ? admin.getEmail() : "ADMIN";
        FraudModelMetadataDto registered = fraudIntelligenceService.registerOrUpdateModel(dto, adminEmail);
        return ResponseEntity.ok(ApiResponse.success("Fraud model registered successfully", registered));
    }

    @PutMapping("/models/{modelId}/status")
    public ResponseEntity<ApiResponse<FraudModelMetadataDto>> updateModelStatus(
            @PathVariable String modelId,
            @RequestParam String status,
            @AuthenticationPrincipal User admin
    ) {
        String adminEmail = admin != null ? admin.getEmail() : "ADMIN";
        FraudModelMetadataDto updated = fraudIntelligenceService.setModelStatus(modelId, status, adminEmail);
        return ResponseEntity.ok(ApiResponse.success("Model status updated successfully", updated));
    }

    @GetMapping("/shadow-mode/metrics")
    public ResponseEntity<ApiResponse<ShadowMetricsResponse>> getShadowModeMetrics() {
        ShadowMetricsResponse metrics = shadowEvaluationService.getShadowMetrics();
        return ResponseEntity.ok(ApiResponse.success("Shadow mode metrics retrieved successfully", metrics));
    }

    @GetMapping("/shadow-mode/evaluations")
    public ResponseEntity<ApiResponse<Page<ShadowComparisonDto>>> getShadowEvaluations(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(required = false) String modelVersion,
            @RequestParam(required = false) Boolean agreement,
            @RequestParam(required = false) String mlPrediction,
            @RequestParam(required = false) RiskLevel ruleRiskLevel,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(
                Math.max(0, page),
                Math.max(1, Math.min(size, 100)),
                Sort.by(Sort.Direction.DESC, "evaluatedAt")
        );
        Page<ShadowComparisonDto> evaluations = shadowEvaluationService.getShadowEvaluations(
                startDate, endDate, modelVersion, agreement, mlPrediction, ruleRiskLevel, pageable
        );
        return ResponseEntity.ok(ApiResponse.success("Shadow evaluations retrieved successfully", evaluations));
    }

    // ─── MODEL EVALUATION & CALIBRATION (SPRINT 3D) ────────────────────

    @PostMapping("/model-evaluation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> saveModelEvaluation(
            @RequestBody Map<String, Object> reportPayload,
            @AuthenticationPrincipal User admin
    ) {
        String adminEmail = admin != null ? admin.getEmail() : "ADMIN";
        Map<String, Object> saved = modelEvaluationService.saveEvaluationReport(reportPayload, adminEmail);
        return ResponseEntity.ok(ApiResponse.success("Model evaluation report recorded successfully", saved));
    }

    @GetMapping("/model-evaluation/summary")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelEvaluationSummary() {
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation summary retrieved successfully",
                modelEvaluationService.getLatestEvaluationSummary()
        ));
    }

    @GetMapping("/model-evaluation/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getModelEvaluationHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation history retrieved successfully",
                modelEvaluationService.getEvaluationHistory(pageable)
        ));
    }

    @GetMapping("/model-evaluation/{evaluationId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelEvaluationDetail(@PathVariable String evaluationId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation detail retrieved successfully",
                modelEvaluationService.getEvaluationDetail(evaluationId)
        ));
    }

    @GetMapping("/model-evaluation/{evaluationId}/thresholds")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelEvaluationThresholds(@PathVariable String evaluationId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation thresholds retrieved successfully",
                modelEvaluationService.getEvaluationThresholds(evaluationId)
        ));
    }

    @GetMapping("/model-evaluation/{evaluationId}/calibration")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelEvaluationCalibration(@PathVariable String evaluationId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation calibration retrieved successfully",
                modelEvaluationService.getEvaluationCalibration(evaluationId)
        ));
    }

    @GetMapping("/model-evaluation/{evaluationId}/comparison")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelEvaluationComparison(@PathVariable String evaluationId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation comparison retrieved successfully",
                modelEvaluationService.getEvaluationComparison(evaluationId)
        ));
    }

    @GetMapping("/model-evaluation/{evaluationId}/dataset-quality")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getModelEvaluationDatasetQuality(@PathVariable String evaluationId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Model evaluation dataset quality retrieved successfully",
                modelEvaluationService.getEvaluationDatasetQuality(evaluationId)
        ));
    }

    // ─── GOVERNANCE, CANARY & HYBRID (SPRINT 4) ────────────────────────

    @GetMapping("/governance/eligibility")
    public ResponseEntity<ApiResponse<Map<String, Object>>> checkPromotionEligibility(
            @RequestParam String modelId,
            @RequestParam(required = false, defaultValue = "") String evaluationId
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                "Promotion eligibility evaluated",
                modelGovernanceService.evaluatePromotionEligibility(modelId, evaluationId)
        ));
    }

    @GetMapping("/governance/promotion-requests")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getPromotionRequests(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success(
                "Promotion requests retrieved",
                modelGovernanceService.getPromotionRequests(pageable)
        ));
    }

    @GetMapping("/governance/promotion-requests/{requestId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getPromotionRequestDetail(@PathVariable String requestId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Promotion request detail retrieved",
                modelGovernanceService.getPromotionRequestDetail(requestId)
        ));
    }

    @PostMapping("/governance/promotion-requests")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createPromotionRequest(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : null;
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Promotion request created",
                modelGovernanceService.createPromotionRequest(payload, email, ip)
        ));
    }

    @PostMapping("/governance/promotion-requests/{requestId}/approve")
    public ResponseEntity<ApiResponse<Map<String, Object>>> approvePromotionRequest(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : null;
        String notes = payload != null && payload.get("notes") != null ? String.valueOf(payload.get("notes")) : "";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Promotion request approved",
                modelGovernanceService.approvePromotionRequest(requestId, email, notes, ip)
        ));
    }

    @PostMapping("/governance/promotion-requests/{requestId}/reject")
    public ResponseEntity<ApiResponse<Map<String, Object>>> rejectPromotionRequest(
            @PathVariable String requestId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : null;
        String notes = payload != null && payload.get("notes") != null ? String.valueOf(payload.get("notes")) : "";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Promotion request rejected",
                modelGovernanceService.rejectPromotionRequest(requestId, email, notes, ip)
        ));
    }

    @GetMapping("/governance/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getGovernanceHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success(
                "Governance audit history retrieved",
                modelGovernanceService.getGovernanceHistory(pageable)
        ));
    }

    @GetMapping("/canary/config")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCanaryConfig() {
        return ResponseEntity.ok(ApiResponse.success("Canary configuration retrieved", canaryAndHybridService.getCanaryConfiguration()));
    }

    @GetMapping("/canary/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCanaryStatus() {
        return ResponseEntity.ok(ApiResponse.success("Canary status retrieved", canaryAndHybridService.getCanaryStatus()));
    }

    @PostMapping("/canary/propose")
    public ResponseEntity<ApiResponse<Map<String, Object>>> proposeCanaryConfig(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Canary configuration proposed",
                canaryAndHybridService.proposeCanaryConfiguration(payload, email, ip)
        ));
    }

    @PostMapping("/canary/activate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> activateCanary(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String reqId = payload != null && payload.get("approvedRequestId") != null ? String.valueOf(payload.get("approvedRequestId")) : "";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Canary activated",
                canaryAndHybridService.activateCanary(reqId, email, ip)
        ));
    }

    @PostMapping("/canary/deactivate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> deactivateCanary(
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : "Manual rollback";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Canary deactivated",
                canaryAndHybridService.deactivateCanary(reason, email, ip)
        ));
    }

    @GetMapping("/hybrid/config")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getHybridConfig() {
        return ResponseEntity.ok(ApiResponse.success("Hybrid configuration retrieved", canaryAndHybridService.getHybridConfiguration()));
    }

    @GetMapping("/hybrid/experiments")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getHybridExperiments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success("Hybrid experiments retrieved", canaryAndHybridService.getHybridExperiments(pageable)));
    }

    @GetMapping("/hybrid/analysis")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getHybridAnalysis() {
        return ResponseEntity.ok(ApiResponse.success("Hybrid score analysis retrieved", canaryAndHybridService.getHybridScoreAnalysis()));
    }

    @GetMapping("/canary/monitoring/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCanaryMonitoringOverview() {
        return ResponseEntity.ok(ApiResponse.success("Canary monitoring overview retrieved", canaryAndHybridService.getCanaryMonitoringOverview()));
    }

    @GetMapping("/canary/monitoring/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getCanaryMonitoringHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success("Canary monitoring history retrieved", canaryAndHybridService.getCanaryMonitoringHistory(pageable)));
    }

    @GetMapping("/canary/rollback-recommendations")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getRollbackRecommendations() {
        return ResponseEntity.ok(ApiResponse.success("Rollback recommendations retrieved", canaryAndHybridService.getRollbackRecommendations()));
    }

    // ─── DATASET OPERATIONS & ADJUDICATION PIPELINE (SPRINT 5) ─────────

    @GetMapping("/adjudication/queue")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getAdjudicationQueue(
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String riskLevel,
            @RequestParam(required = false) Boolean disagreement,
            @RequestParam(required = false) Boolean mlFailure,
            @RequestParam(required = false) String labelMaturity,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) Boolean evidenceComplete,
            @RequestParam(required = false) String reviewPriority,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "evaluatedAt") String sortBy,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        if (!java.util.Set.of("evaluatedAt", "priority", "riskScore").contains(sortBy)) {
            throw new org.springframework.web.server.ResponseStatusException(
                    org.springframework.http.HttpStatus.BAD_REQUEST,
                    "Invalid sortBy field: " + sortBy);
        }
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success(
                "Adjudication queue retrieved",
                datasetOperationsService.getAdjudicationQueue(
                        outcome, riskLevel, disagreement, mlFailure, labelMaturity, search,
                        evidenceComplete, reviewPriority, startDate, endDate, sortBy, pageable)
        ));
    }

    @GetMapping("/adjudication/orders/{orderId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getAdjudicationDetail(@PathVariable Long orderId) {
        return ResponseEntity.ok(ApiResponse.success(
                "Order adjudication detail retrieved",
                datasetOperationsService.getAdjudicationDetail(orderId)
        ));
    }

    @GetMapping("/adjudication/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getAdjudicationHistory(
            @RequestParam(required = false) Long orderId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success(
                "Adjudication history retrieved",
                datasetOperationsService.getAdjudicationHistory(orderId, pageable)
        ));
    }

    @PostMapping("/adjudication/orders/{orderId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> adjudicateOrder(
            @PathVariable Long orderId,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail()
                : (org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication() != null
                        ? org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication().getName()
                        : "ADMIN");
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Order adjudicated successfully",
                datasetOperationsService.adjudicateOrder(orderId, payload, email, ip)
        ));
    }

    @GetMapping("/dataset/eligibility")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetEligibility() {
        return ResponseEntity.ok(ApiResponse.success(
                "Dataset eligibility overview retrieved",
                datasetOperationsService.getDatasetEligibilityOverview()
        ));
    }

    @GetMapping("/dataset/quality")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetQuality() {
        return ResponseEntity.ok(ApiResponse.success(
                "Dataset quality overview retrieved",
                datasetOperationsService.getDatasetQualityOverview()
        ));
    }

    @GetMapping("/dataset/manifest")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getFeatureManifest() {
        return ResponseEntity.ok(ApiResponse.success(
                "Feature manifest retrieved",
                datasetOperationsService.getFeatureManifest()
        ));
    }

    @GetMapping("/dataset/versions")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getDatasetVersions(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success(
                "Dataset versions retrieved",
                datasetOperationsService.getDatasetVersions(pageable)
        ));
    }

    @GetMapping("/dataset/versions/{datasetVersion}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetVersionDetail(@PathVariable String datasetVersion) {
        return ResponseEntity.ok(ApiResponse.success(
                "Dataset version detail retrieved",
                datasetOperationsService.getDatasetVersionDetail(datasetVersion)
        ));
    }

    @PostMapping("/dataset/versions")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createDatasetVersion(
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success(
                "Immutable dataset version created",
                datasetOperationsService.createDatasetVersion(payload != null ? payload : Map.of(), email, ip)
        ));
    }

    @PostMapping(value = "/dataset/export-safe", produces = "text/csv")
    public ResponseEntity<String> exportPrivacySafeCsv(
            @RequestParam(defaultValue = "true") boolean eligibleOnly,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        String csv = datasetOperationsService.exportPrivacySafeCsv(eligibleOnly, email, ip);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"shopivo_fraud_dataset_safe.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv);
    }

    // ─── REPRODUCIBLE ML EXPERIMENTATION (SPRINT 6) ────────────────────

    @GetMapping("/experiments/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getExperimentOverview() {
        return ResponseEntity.ok(ApiResponse.success("Experiment overview retrieved", experimentService.getExperimentOverview()));
    }

    @GetMapping("/experiments")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getExperiments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success("Experiments retrieved", experimentService.getExperiments(pageable)));
    }

    @GetMapping("/experiments/{experimentId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getExperimentDetail(@PathVariable String experimentId) {
        return ResponseEntity.ok(ApiResponse.success("Experiment detail retrieved", experimentService.getExperimentDetail(experimentId)));
    }

    @PostMapping("/experiments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createExperiment(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success("Experiment queued", experimentService.createExperiment(payload, email, ip)));
    }

    @PostMapping("/experiments/{experimentId}/complete")
    public ResponseEntity<ApiResponse<Map<String, Object>>> completeExperiment(
            @PathVariable String experimentId,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        return ResponseEntity.ok(ApiResponse.success("Experiment recorded", experimentService.completeExperiment(experimentId, payload, email)));
    }

    @PostMapping("/experiments/{experimentId}/cancel")
    public ResponseEntity<ApiResponse<Map<String, Object>>> cancelExperiment(
            @PathVariable String experimentId,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : "ADMIN";
        String ip = request != null ? request.getRemoteAddr() : "127.0.0.1";
        return ResponseEntity.ok(ApiResponse.success("Experiment cancelled", experimentService.cancelExperiment(experimentId, email, ip)));
    }

    @GetMapping("/experiments/compare")
    public ResponseEntity<ApiResponse<Map<String, Object>>> compareExperiments(@RequestParam List<String> ids) {
        return ResponseEntity.ok(ApiResponse.success("Experiment comparison retrieved", experimentService.compareExperiments(ids)));
    }

    @GetMapping("/experiments/recommendations")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getExperimentRecommendations(
            @RequestParam(required = false, defaultValue = "") String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Advisory recommendations retrieved", experimentService.getAdvisoryRecommendations(datasetVersion)));
    }

    @GetMapping("/collection-health")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCollectionHealth() {
        return ResponseEntity.ok(ApiResponse.success("Fraud data collection health retrieved", collectionHealthService.getCollectionHealthOverview()));
    }

    @GetMapping("/collection-trends")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getCollectionTrends(
            @RequestParam(defaultValue = "30d") String period
    ) {
        return ResponseEntity.ok(ApiResponse.success("Fraud data collection trends retrieved", collectionHealthService.getCollectionTrends(period)));
    }

    @GetMapping("/dataset-milestones")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetMilestones() {
        return ResponseEntity.ok(ApiResponse.success("Dataset growth milestones retrieved", collectionHealthService.getDatasetMilestones()));
    }

    @GetMapping("/infrastructure-integrity")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getInfrastructureIntegrity() {
        return ResponseEntity.ok(ApiResponse.success("Fraud infrastructure integrity status retrieved", collectionHealthService.getInfrastructureIntegrity()));
    }

    // ─── ML MODEL GOVERNANCE CENTER ─────────────────────────────────────────

    @GetMapping("/model-governance/models")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> listGovernanceModels(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Governance models retrieved", lifecycleGovernanceService.listModels(pageable)));
    }

    @GetMapping("/model-governance/models/{modelId}/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getGovernanceModelHistory(
            @PathVariable String modelId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Model governance history retrieved", lifecycleGovernanceService.getModelHistory(modelId, pageable)));
    }

    @GetMapping("/model-governance/models/{modelId}/evidence")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getGovernanceModelEvidence(@PathVariable String modelId) {
        return ResponseEntity.ok(ApiResponse.success("Model validation evidence retrieved", lifecycleGovernanceService.getValidationEvidence(modelId)));
    }

    @PostMapping("/model-governance/models/{modelId}/submit-validation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> submitModelForValidation(
            @PathVariable String modelId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String corr = request != null ? request.getHeader("X-Correlation-Id") : null;
        return ResponseEntity.ok(ApiResponse.success("Model submitted for validation",
                lifecycleGovernanceService.submitForValidation(modelId, payload, email, corr)));
    }

    @PostMapping("/model-governance/models/{modelId}/approve")
    public ResponseEntity<ApiResponse<Map<String, Object>>> approveGovernanceModel(
            @PathVariable String modelId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String notes = payload != null && payload.get("notes") != null ? String.valueOf(payload.get("notes")) : null;
        String corr = request != null ? request.getHeader("X-Correlation-Id") : null;
        return ResponseEntity.ok(ApiResponse.success("Model approved (remains INACTIVE)",
                lifecycleGovernanceService.approveModel(modelId, notes, email, corr)));
    }

    @PostMapping("/model-governance/models/{modelId}/reject")
    public ResponseEntity<ApiResponse<Map<String, Object>>> rejectGovernanceModel(
            @PathVariable String modelId,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : "";
        String corr = request != null ? request.getHeader("X-Correlation-Id") : null;
        return ResponseEntity.ok(ApiResponse.success("Model rejected",
                lifecycleGovernanceService.rejectModel(modelId, reason, email, corr)));
    }

    @PostMapping("/model-governance/models/{modelId}/archive")
    public ResponseEntity<ApiResponse<Map<String, Object>>> archiveGovernanceModel(
            @PathVariable String modelId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : null;
        String corr = request != null ? request.getHeader("X-Correlation-Id") : null;
        return ResponseEntity.ok(ApiResponse.success("Model archived",
                lifecycleGovernanceService.archiveModel(modelId, reason, email, corr)));
    }

    @GetMapping("/model-governance/compare")
    public ResponseEntity<ApiResponse<Map<String, Object>>> compareGovernanceModels(
            @RequestParam(required = false) List<String> modelIds
    ) {
        return ResponseEntity.ok(ApiResponse.success("Candidate comparison retrieved", lifecycleGovernanceService.compareCandidates(modelIds)));
    }

    @GetMapping("/model-governance/stats")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getGovernanceStats() {
        return ResponseEntity.ok(ApiResponse.success("Governance statistics retrieved", lifecycleGovernanceService.getGovernanceStats()));
    }

    // ─── ML MONITORING, DRIFT & OBSERVABILITY CENTER ────────────────────────

    @GetMapping("/ml-monitoring/summary")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMlMonitoringSummary() {
        return ResponseEntity.ok(ApiResponse.success("ML monitoring summary retrieved", mlMonitoringService.getMonitoringSummary()));
    }

    @GetMapping("/ml-monitoring/runs/latest")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getLatestMonitoringRun() {
        return ResponseEntity.ok(ApiResponse.success("Latest monitoring run retrieved", mlMonitoringService.getLatestRun()));
    }

    @GetMapping("/ml-monitoring/runs")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getMonitoringRuns(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Monitoring runs retrieved", mlMonitoringService.getRuns(pageable)));
    }

    @GetMapping("/ml-monitoring/runs/{runId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMonitoringRunDetail(@PathVariable String runId) {
        return ResponseEntity.ok(ApiResponse.success("Monitoring run detail retrieved", mlMonitoringService.getRunDetail(runId)));
    }

    @GetMapping("/ml-monitoring/alerts")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getMonitoringAlerts(
            @RequestParam(required = false) String status,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Monitoring alerts retrieved", mlMonitoringService.getAlerts(status, pageable)));
    }

    @GetMapping("/ml-monitoring/alerts/{alertId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMonitoringAlertDetail(@PathVariable String alertId) {
        return ResponseEntity.ok(ApiResponse.success("Monitoring alert retrieved", mlMonitoringService.getAlertDetail(alertId)));
    }

    @PostMapping("/ml-monitoring/alerts/{alertId}/acknowledge")
    public ResponseEntity<ApiResponse<Map<String, Object>>> acknowledgeMonitoringAlert(
            @PathVariable String alertId,
            @AuthenticationPrincipal User admin
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        return ResponseEntity.ok(ApiResponse.success("Monitoring alert acknowledged", mlMonitoringService.acknowledgeAlert(alertId, email)));
    }

    @PostMapping("/ml-monitoring/alerts/{alertId}/resolve")
    public ResponseEntity<ApiResponse<Map<String, Object>>> resolveMonitoringAlert(
            @PathVariable String alertId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String notes = payload != null && payload.get("notes") != null ? String.valueOf(payload.get("notes")) : null;
        return ResponseEntity.ok(ApiResponse.success("Monitoring alert resolved", mlMonitoringService.resolveAlert(alertId, notes, email)));
    }

    @GetMapping("/ml-monitoring/config")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMonitoringConfig() {
        return ResponseEntity.ok(ApiResponse.success("Monitoring configuration retrieved", mlMonitoringService.getConfig()));
    }

    @PutMapping("/ml-monitoring/config")
    public ResponseEntity<ApiResponse<Map<String, Object>>> updateMonitoringConfig(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        return ResponseEntity.ok(ApiResponse.success("Monitoring configuration updated", mlMonitoringService.updateConfig(payload, email)));
    }

    @PostMapping("/ml-monitoring/runs/trigger")
    public ResponseEntity<ApiResponse<Map<String, Object>>> triggerMonitoringRun(
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String corr = request != null ? request.getHeader("X-Correlation-Id") : null;
        return ResponseEntity.ok(ApiResponse.success("Advisory monitoring run completed",
                mlMonitoringService.triggerManualMonitoringRun(payload, email, corr)));
    }

    private static String resolveAuthName() {
        var auth = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
        return auth != null ? auth.getName() : "ADMIN";
    }

    @GetMapping("/research/evaluation-summary")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchEvaluationSummary() {
        Map<String, Object> eligibility = datasetOperationsService.getDatasetEligibilityOverview();
        Map<String, Object> quality = datasetOperationsService.getDatasetQualityOverview();
        Map<String, Object> expOverview = experimentService.getExperimentOverview();
        Map<String, Object> expRec = experimentService.getAdvisoryRecommendations("");
        Map<String, Object> evalSummary = modelEvaluationService.getLatestEvaluationSummary();

        long eligibleCount = eligibility.get("eligibleCount") instanceof Number n ? n.longValue() : 0L;
        boolean evaluationReady = eligibleCount >= 30;
        String eligibilityStatus = eligibleCount == 0
                ? "NOT_ELIGIBLE"
                : (evaluationReady ? "EVALUATION_READY" : "STATISTICALLY_LIMITED");

        Map<String, Object> payload = new java.util.LinkedHashMap<>();
        payload.put("advisoryOnly", true);
        payload.put("notActive", true);
        payload.put("liveRuleEngineAuthoritative", true);
        payload.put("eligibilityStatus", eligibilityStatus);
        payload.put("conclusion", evaluationReady
                ? "PRELIMINARY_EVALUATION_AVAILABLE"
                : "INCONCLUSIVE — insufficient evidence");
        payload.put("datasetEligibility", eligibility);
        payload.put("datasetQuality", quality);
        payload.put("experimentOverview", expOverview);
        payload.put("advisoryRecommendation", expRec);
        payload.put("modelEvaluationSummary", evalSummary);
        return ResponseEntity.ok(ApiResponse.success("Sprint 8 research evaluation summary retrieved", payload));
    }

    // ==================== SPRINT 10: TRUSTED LABELING & LEAKAGE-SAFE DATASET BUILDER ====================

    @GetMapping("/label-intelligence/labels")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getTrustedLabels(
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String reviewStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Trusted labels retrieved",
                trustedLabelService.getLabelInventory(outcome, reviewStatus, pageable)));
    }

    @GetMapping("/label-intelligence/labels/{labelUuid}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getTrustedLabelDetail(@PathVariable String labelUuid) {
        return ResponseEntity.ok(ApiResponse.success("Trusted label detail retrieved",
                trustedLabelService.getLabelDetail(labelUuid)));
    }

    @GetMapping("/label-intelligence/labels/{labelUuid}/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getTrustedLabelHistory(
            @PathVariable String labelUuid,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Trusted label history retrieved",
                trustedLabelService.getLabelHistory(labelUuid, pageable)));
    }

    @PostMapping("/label-intelligence/labels")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createTrustedLabel(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Trusted label created",
                trustedLabelService.createLabel(payload, email, ip)));
    }

    @PostMapping("/label-intelligence/labels/{labelUuid}/review")
    public ResponseEntity<ApiResponse<Map<String, Object>>> reviewTrustedLabel(
            @PathVariable String labelUuid,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Trusted label reviewed",
                trustedLabelService.reviewLabel(labelUuid, payload, email, ip)));
    }

    @PostMapping("/label-intelligence/labels/{labelUuid}/correct")
    public ResponseEntity<ApiResponse<Map<String, Object>>> correctTrustedLabel(
            @PathVariable String labelUuid,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Trusted label corrected with audit history",
                trustedLabelService.correctLabel(labelUuid, payload, email, ip)));
    }

    @PostMapping("/label-intelligence/labels/{labelUuid}/dispute")
    public ResponseEntity<ApiResponse<Map<String, Object>>> disputeTrustedLabel(
            @PathVariable String labelUuid,
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Trusted label dispute recorded",
                trustedLabelService.disputeLabel(labelUuid, payload, email, ip)));
    }

    @GetMapping("/label-intelligence/quality")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getTrustedLabelQuality(
            @RequestParam(required = false) Integer minSampleSize,
            @RequestParam(required = false) Double minCoveragePct,
            @RequestParam(required = false) Double maxPendingPct
    ) {
        return ResponseEntity.ok(ApiResponse.success("Label quality summary retrieved",
                trustedLabelService.getLabelQualitySummary(minSampleSize, minCoveragePct, maxPendingPct)));
    }

    @GetMapping("/dataset-builder/datasets")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getDatasetBuilderInventory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Dataset inventory retrieved",
                trustedLabelService.getDatasetInventory(pageable)));
    }

    @PostMapping("/dataset-builder/datasets")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createDatasetBuilderVersion(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Versioned dataset generated",
                trustedLabelService.createDataset(payload, email, ip)));
    }

    @GetMapping("/dataset-builder/datasets/{datasetVersion}/status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetBuilderStatus(@PathVariable String datasetVersion) {
        return ResponseEntity.ok(ApiResponse.success("Dataset generation status retrieved",
                trustedLabelService.getDatasetGenerationStatus(datasetVersion)));
    }

    @GetMapping("/dataset-builder/datasets/{datasetVersion}/manifest")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetBuilderManifest(
            @PathVariable String datasetVersion,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Dataset manifest retrieved",
                trustedLabelService.getDatasetManifest(datasetVersion, email, ip)));
    }

    @GetMapping("/dataset-builder/datasets/{datasetVersion}/quality")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetBuilderQuality(@PathVariable String datasetVersion) {
        return ResponseEntity.ok(ApiResponse.success("Dataset quality report retrieved",
                trustedLabelService.getDatasetQualityReport(datasetVersion)));
    }

    @GetMapping("/dataset-builder/datasets/{datasetVersion}/leakage")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetBuilderLeakage(@PathVariable String datasetVersion) {
        return ResponseEntity.ok(ApiResponse.success("Dataset leakage report retrieved",
                trustedLabelService.getDatasetLeakageReport(datasetVersion)));
    }

    @GetMapping("/dataset-builder/datasets/{datasetVersion}/readiness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatasetBuilderReadiness(@PathVariable String datasetVersion) {
        return ResponseEntity.ok(ApiResponse.success("Dataset readiness report retrieved",
                trustedLabelService.getDatasetReadinessReport(datasetVersion)));
    }

    @GetMapping(value = "/dataset-builder/datasets/{datasetVersion}/export", produces = "text/csv")
    public ResponseEntity<String> exportDatasetBuilderSafe(
            @PathVariable String datasetVersion,
            @RequestParam(defaultValue = "CSV") String format,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        String csv = trustedLabelService.exportDatasetSafe(datasetVersion, format, email, ip);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + datasetVersion + "-safe.csv\"")
                .contentType(MediaType.parseMediaType("text/csv"))
                .body(csv);
    }

    @GetMapping("/dataset-builder/access-history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getDatasetBuilderAccessHistory(
            @RequestParam(required = false) String datasetVersion,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Dataset access history retrieved",
                trustedLabelService.getDatasetAccessHistory(datasetVersion, pageable)));
    }

    // ==================== SPRINT 11: ADVANCED RESEARCH, ABLATION & EXPLAINABILITY ====================

    @GetMapping("/research/feature-groups")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchFeatureGroups() {
        return ResponseEntity.ok(ApiResponse.success("Research feature groups retrieved",
                researchIntelligenceService.getFeatureGroups()));
    }

    @GetMapping("/research/ablation")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchAblationExperiments(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Ablation experiments retrieved",
                researchIntelligenceService.getAblationExperiments(pageable)));
    }

    @PostMapping("/research/ablation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> requestResearchAblationExperiment(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Offline ablation experiment queued",
                researchIntelligenceService.requestAblationExperiment(payload, email, ip)));
    }

    @GetMapping("/research/model-comparison")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchModelComparison(
            @RequestParam(required = false) Double costFp,
            @RequestParam(required = false) Double costFn
    ) {
        return ResponseEntity.ok(ApiResponse.success("Research model comparison retrieved",
                researchIntelligenceService.getModelComparison(costFp, costFn)));
    }

    @GetMapping("/research/explainability")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchExplainabilityReports() {
        return ResponseEntity.ok(ApiResponse.success("Research explainability reports retrieved",
                researchIntelligenceService.getExplainabilityReports()));
    }

    @GetMapping("/research/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research history retrieved",
                researchIntelligenceService.getResearchHistory(pageable)));
    }

    // ==================== SPRINT 12: RESEARCH VALIDATION & DECISION INTELLIGENCE ====================

    @GetMapping("/research-validation/dataset-sufficiency")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchValidationDatasetSufficiency(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Dataset sufficiency retrieved",
                researchValidationService.getDatasetSufficiency(datasetVersion)));
    }

    @GetMapping("/research-validation/confidence")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchValidationConfidence(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Statistical confidence report retrieved",
                researchValidationService.getConfidenceReport(datasetVersion)));
    }

    @GetMapping("/research-validation/robustness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchValidationRobustness(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Robustness analysis retrieved",
                researchValidationService.getRobustnessAnalysis(datasetVersion)));
    }

    @GetMapping("/research-validation/operating-points")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchValidationOperatingPoints(
            @RequestParam(required = false) Double minPrecision,
            @RequestParam(required = false) Double minRecall,
            @RequestParam(required = false) Double maxFpr
    ) {
        return ResponseEntity.ok(ApiResponse.success("Operating-point analysis retrieved",
                researchValidationService.getOperatingPoints(minPrecision, minRecall, maxFpr)));
    }

    @PostMapping("/research-validation/workload-estimate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> estimateResearchValidationWorkload(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Hypothetical workload estimate computed",
                researchValidationService.estimateWorkload(payload, email, ip)));
    }

    @GetMapping("/research-validation/rule-vs-ml")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchValidationRuleVsMl(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Paired rule-vs-ML comparison retrieved",
                researchValidationService.getPairedRuleVsMlComparison(datasetVersion)));
    }

    @GetMapping("/research-validation/decision-report")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchValidationDecisionReport(
            @RequestParam(required = false) String datasetVersion,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Research decision report generated",
                researchValidationService.getDecisionReport(datasetVersion, email, ip)));
    }

    @GetMapping("/research-validation/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchValidationHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Validation history retrieved",
                researchValidationService.getValidationHistory(pageable)));
    }

    // ==================== SPRINT 13: EXPERIMENT ORCHESTRATION & EVIDENCE ====================

    @PostMapping("/orchestration/configs/validate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> validateOrchestrationConfig(@RequestBody Map<String, Object> payload) {
        return ResponseEntity.ok(ApiResponse.success("Experiment configuration validated",
                orchestrationService.validateConfig(payload)));
    }

    @PostMapping("/orchestration/configs")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createOrchestrationConfig(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Experiment configuration saved",
                orchestrationService.createConfig(payload, email, ip)));
    }

    @GetMapping("/orchestration/configs")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getOrchestrationConfigs(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Experiment configurations retrieved",
                orchestrationService.getConfigs(pageable)));
    }

    @PostMapping("/orchestration/batches")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createOrchestrationBatch(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Experiment batch queued",
                orchestrationService.createBatch(payload, email, ip)));
    }

    @GetMapping("/orchestration/batches")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getOrchestrationBatches(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Experiment batches retrieved",
                orchestrationService.getBatches(pageable)));
    }

    @GetMapping("/orchestration/batches/{batchId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getOrchestrationBatchDetail(@PathVariable String batchId) {
        return ResponseEntity.ok(ApiResponse.success("Batch detail retrieved",
                orchestrationService.getBatchDetail(batchId)));
    }

    @GetMapping("/orchestration/runs")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getOrchestrationRuns(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Experiment runs retrieved",
                orchestrationService.getRuns(pageable)));
    }

    @GetMapping("/orchestration/runs/{runId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getOrchestrationRunDetail(@PathVariable String runId) {
        return ResponseEntity.ok(ApiResponse.success("Run detail retrieved",
                orchestrationService.getRunDetail(runId)));
    }

    @PostMapping("/orchestration/runs/{runId}/cancel")
    public ResponseEntity<ApiResponse<Map<String, Object>>> cancelOrchestrationRun(
            @PathVariable String runId,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Experiment run cancelled",
                orchestrationService.cancelRun(runId, email, ip)));
    }

    @PostMapping("/orchestration/runs/{runId}/retry")
    public ResponseEntity<ApiResponse<Map<String, Object>>> retryOrchestrationRun(
            @PathVariable String runId,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Experiment run retried",
                orchestrationService.retryRun(runId, email, ip)));
    }

    @GetMapping("/orchestration/artifacts")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getOrchestrationArtifacts(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research artifacts retrieved",
                orchestrationService.getArtifacts(pageable)));
    }

    @PostMapping("/orchestration/artifacts/{artifactId}/verify")
    public ResponseEntity<ApiResponse<Map<String, Object>>> verifyOrchestrationArtifact(
            @PathVariable String artifactId,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Artifact integrity verified",
                orchestrationService.verifyArtifact(artifactId, email, ip)));
    }

    @GetMapping("/orchestration/compare")
    public ResponseEntity<ApiResponse<Map<String, Object>>> compareOrchestrationRuns(
            @RequestParam(required = false) List<String> runIds
    ) {
        return ResponseEntity.ok(ApiResponse.success("Experiment comparison retrieved",
                orchestrationService.compareRuns(runIds)));
    }

    @PostMapping("/orchestration/bundles")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createResearchEvidenceBundle(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Research evidence bundle generated",
                orchestrationService.createEvidenceBundle(payload, email, ip)));
    }

    @GetMapping("/orchestration/bundles")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchEvidenceBundles(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research evidence bundles retrieved",
                orchestrationService.getEvidenceBundles(pageable)));
    }

    @GetMapping("/orchestration/bundles/{bundleId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchEvidenceBundleDetail(@PathVariable String bundleId) {
        return ResponseEntity.ok(ApiResponse.success("Evidence bundle detail retrieved",
                orchestrationService.getEvidenceBundleDetail(bundleId)));
    }

    @GetMapping(value = "/orchestration/bundles/{bundleId}/export", produces = "application/zip")
    public ResponseEntity<byte[]> exportResearchEvidenceBundleZip(
            @PathVariable String bundleId,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        byte[] zip = orchestrationService.exportEvidenceBundleZip(bundleId, email, ip);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"" + bundleId + "-evidence.zip\"")
                .contentType(MediaType.parseMediaType("application/zip"))
                .body(zip);
    }

    // ==================== SPRINT 14: RESEARCH GOVERNANCE & QUALITY GATES ====================

    @PostMapping("/research-governance/policies/validate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> validateResearchPolicy(@RequestBody Map<String, Object> payload) {
        return ResponseEntity.ok(ApiResponse.success("Research policy validated",
                researchGovernanceService.validatePolicy(payload)));
    }

    @PostMapping("/research-governance/policies")
    public ResponseEntity<ApiResponse<Map<String, Object>>> createResearchPolicy(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Research policy created",
                researchGovernanceService.createPolicy(payload, email, ip)));
    }

    @GetMapping("/research-governance/policies")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchPolicies(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research policies retrieved",
                researchGovernanceService.getPolicies(pageable)));
    }

    @PostMapping("/research-governance/assess")
    public ResponseEntity<ApiResponse<Map<String, Object>>> runResearchGovernanceAssessment(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Research governance assessment completed",
                researchGovernanceService.runQualityGateAssessment(payload, email, ip)));
    }

    @GetMapping("/research-governance/assessments")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchGovernanceAssessments(
            @RequestParam(required = false) String datasetVersion,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research governance assessments retrieved",
                researchGovernanceService.getAssessments(datasetVersion, pageable)));
    }

    @GetMapping("/research-governance/lineage")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchGovernanceLineage(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Research lineage retrieved",
                researchGovernanceService.getLineage(datasetVersion)));
    }

    @GetMapping("/research-governance/reproducibility")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchGovernanceReproducibility(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Reproducibility assessment retrieved",
                researchGovernanceService.getReproducibilityAssessment(datasetVersion)));
    }

    @GetMapping("/research-governance/remediation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchGovernanceRemediation(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Remediation recommendations retrieved",
                researchGovernanceService.getRemediationRecommendations(datasetVersion)));
    }

    // ==================== SPRINT 15: RESEARCH ANALYTICS & DECISION INTELLIGENCE ====================

    @GetMapping("/research-analytics/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsOverview(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate
    ) {
        return ResponseEntity.ok(ApiResponse.success("Research analytics overview retrieved",
                researchAnalyticsService.getOverview(startDate, endDate)));
    }

    @GetMapping("/research-analytics/datasets")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsDatasets(
            @RequestParam(required = false) String datasetVersion,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate
    ) {
        return ResponseEntity.ok(ApiResponse.success("Dataset analytics retrieved",
                researchAnalyticsService.getDatasetAnalytics(datasetVersion, startDate, endDate)));
    }

    @GetMapping("/research-analytics/experiments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsExperiments(
            @RequestParam(required = false) String datasetVersion,
            @RequestParam(required = false) String algorithm,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate
    ) {
        return ResponseEntity.ok(ApiResponse.success("Experiment analytics retrieved",
                researchAnalyticsService.getExperimentAnalytics(datasetVersion, algorithm, startDate, endDate)));
    }

    @GetMapping("/research-analytics/models")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsModels(
            @RequestParam(required = false) String lifecycleStatus
    ) {
        return ResponseEntity.ok(ApiResponse.success("Model research analytics retrieved",
                researchAnalyticsService.getModelAnalytics(lifecycleStatus)));
    }

    @GetMapping("/research-analytics/governance")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsGovernance(
            @RequestParam(required = false) String decisionStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate
    ) {
        return ResponseEntity.ok(ApiResponse.success("Governance analytics retrieved",
                researchAnalyticsService.getGovernanceAnalytics(decisionStatus, startDate, endDate)));
    }

    @GetMapping("/research-analytics/reproducibility")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsReproducibility(
            @RequestParam(required = false) String datasetVersion
    ) {
        return ResponseEntity.ok(ApiResponse.success("Reproducibility analytics retrieved",
                researchAnalyticsService.getReproducibilityAnalytics(datasetVersion)));
    }

    @GetMapping("/research-analytics/monitoring")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsMonitoring(
            @RequestParam(required = false) String alertStatus,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate
    ) {
        return ResponseEntity.ok(ApiResponse.success("Monitoring analytics retrieved",
                researchAnalyticsService.getMonitoringAnalytics(alertStatus, startDate, endDate)));
    }

    @GetMapping("/research-analytics/activity")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchAnalyticsActivity(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String datasetVersion,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research activity timeline retrieved",
                researchAnalyticsService.getActivityTimeline(category, datasetVersion, startDate, endDate, pageable)));
    }

    @GetMapping("/research-analytics/trends")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchAnalyticsTrends(
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate
    ) {
        return ResponseEntity.ok(ApiResponse.success("Research trend summary retrieved",
                researchAnalyticsService.getTrends(startDate, endDate)));
    }

    // ==================== SPRINT 16: RESEARCH INSIGHTS ENGINE ====================

    @PostMapping("/research-insights/generate")
    public ResponseEntity<ApiResponse<Map<String, Object>>> generateResearchInsights(
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Research insights evaluated",
                researchInsightService.generateInsights(email, ip)));
    }

    @GetMapping("/research-insights")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchInsights(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String status,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research insights retrieved",
                researchInsightService.getInsights(category, severity, status, search, pageable)));
    }

    @GetMapping("/research-insights/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchInsightsOverview() {
        return ResponseEntity.ok(ApiResponse.success("Research insights overview retrieved",
                researchInsightService.getOverview()));
    }

    @GetMapping("/research-insights/rules")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getResearchInsightRules() {
        return ResponseEntity.ok(ApiResponse.success("Research insight rules retrieved",
                researchInsightService.getRules()));
    }

    @GetMapping("/research-insights/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchInsightHistory(
            @RequestParam(required = false) String insightId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Research insight history retrieved",
                researchInsightService.getHistory(insightId, pageable)));
    }

    @GetMapping("/research-insights/{insightId}")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchInsightDetail(@PathVariable String insightId) {
        return ResponseEntity.ok(ApiResponse.success("Research insight detail retrieved",
                researchInsightService.getInsightDetail(insightId)));
    }

    @PostMapping("/research-insights/{insightId}/acknowledge")
    public ResponseEntity<ApiResponse<Map<String, Object>>> acknowledgeResearchInsight(
            @PathVariable String insightId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : null;
        return ResponseEntity.ok(ApiResponse.success("Research insight acknowledged",
                researchInsightService.acknowledgeInsight(insightId, reason, email, ip)));
    }

    @PostMapping("/research-insights/{insightId}/resolve")
    public ResponseEntity<ApiResponse<Map<String, Object>>> resolveResearchInsight(
            @PathVariable String insightId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : null;
        return ResponseEntity.ok(ApiResponse.success("Research insight resolved",
                researchInsightService.resolveInsight(insightId, reason, email, ip)));
    }

    @PostMapping("/research-insights/{insightId}/dismiss")
    public ResponseEntity<ApiResponse<Map<String, Object>>> dismissResearchInsight(
            @PathVariable String insightId,
            @RequestBody(required = false) Map<String, Object> payload,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        String reason = payload != null && payload.get("reason") != null ? String.valueOf(payload.get("reason")) : null;
        return ResponseEntity.ok(ApiResponse.success("Research insight dismissed",
                researchInsightService.dismissInsight(insightId, reason, email, ip)));
    }

    // ==================== SPRINT 17: PLATFORM HEALTH, INTEGRITY & PERFORMANCE ====================

    @GetMapping("/platform-health/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchPlatformHealthOverview() {
        return ResponseEntity.ok(ApiResponse.success("Research platform health retrieved",
                platformHealthService.getPlatformHealthOverview()));
    }

    @PostMapping("/platform-health/integrity/run")
    public ResponseEntity<ApiResponse<Map<String, Object>>> runResearchIntegrityValidation(
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        return ResponseEntity.ok(ApiResponse.success("Read-only integrity validation completed",
                platformHealthService.runReadOnlyIntegrityValidation(email, ip)));
    }

    @GetMapping("/platform-health/integrity/runs")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchIntegrityRuns(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "15") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Integrity runs retrieved",
                platformHealthService.getIntegrityRuns(pageable)));
    }

    @GetMapping("/platform-health/integrity/findings")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchIntegrityFindings(
            @RequestParam(required = false) String runId,
            @RequestParam(required = false) String severity,
            @RequestParam(required = false) String resolutionStatus,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Integrity findings retrieved",
                platformHealthService.getIntegrityFindings(runId, severity, resolutionStatus, pageable)));
    }

    @GetMapping("/platform-health/performance")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchPlatformPerformance() {
        return ResponseEntity.ok(ApiResponse.success("Research platform performance retrieved",
                platformHealthService.getPerformanceOverview()));
    }

    @GetMapping(value = "/platform-health/integrity/export", produces = "application/json")
    public ResponseEntity<String> exportResearchIntegrityFindings(
            @RequestParam(required = false) String runId,
            @AuthenticationPrincipal User admin,
            HttpServletRequest request
    ) {
        String email = admin != null ? admin.getEmail() : resolveAuthName();
        String ip = request != null ? request.getRemoteAddr() : null;
        String json = platformHealthService.exportIntegrityFindingsJson(runId, email, ip);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"research-integrity-findings.json\"")
                .contentType(MediaType.APPLICATION_JSON)
                .body(json);
    }

    // ==================== SPRINT 18: RESEARCH SECURITY CENTER ====================

    @GetMapping("/security-center/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getResearchSecurityOverview() {
        return ResponseEntity.ok(ApiResponse.success("Research security overview retrieved",
                researchSecurityService.getSecurityOverview()));
    }

    @GetMapping("/security-center/events")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getResearchSecurityEvents(
            @RequestParam(required = false) String category,
            @RequestParam(required = false) String outcome,
            @RequestParam(required = false) String resourceType,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant startDate,
            @RequestParam(required = false) @DateTimeFormat(iso = DateTimeFormat.ISO.DATE_TIME) Instant endDate,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size
    ) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Security events retrieved",
                researchSecurityService.getSecurityEvents(category, outcome, resourceType, startDate, endDate, pageable)));
    }

    @GetMapping("/security-center/audit-findings")
    public ResponseEntity<ApiResponse<List<Map<String, Object>>>> getResearchSecurityAuditFindings() {
        return ResponseEntity.ok(ApiResponse.success("Security audit findings retrieved",
                researchSecurityService.getSecurityAuditFindings()));
    }

    // ==================== SPRINT 19: OPERATIONS & RECOVERY CENTER ====================

    @GetMapping("/operations/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getOperationsOverview() {
        return ResponseEntity.ok(ApiResponse.success("Operations overview retrieved",
                operationalResilienceService.getOperationsOverview()));
    }

    @GetMapping("/operations/readiness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getOperationalReadiness() {
        return ResponseEntity.ok(ApiResponse.success("Operational readiness retrieved",
                operationalResilienceService.getReadinessOverview()));
    }

    @PostMapping("/operations/detect-stale-experiments")
    public ResponseEntity<ApiResponse<Map<String, Object>>> detectStaleExperiments(
            @AuthenticationPrincipal User user,
            HttpServletRequest request) {
        String email = user != null ? user.getEmail() : "ADMIN";
        String ip = request.getRemoteAddr();
        return ResponseEntity.ok(ApiResponse.success("Stale experiment detection completed",
                operationalResilienceService.detectAndMarkStaleExperiments(email, ip)));
    }

    @GetMapping("/operations/recovery-records")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getRecoveryRecords(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Recovery records retrieved",
                operationalResilienceService.getRecoveryRecords(pageable)));
    }

    @GetMapping("/operations/retry-statistics")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getRetryStatistics() {
        return ResponseEntity.ok(ApiResponse.success("Retry statistics retrieved",
                operationalResilienceService.getRetryStatistics()));
    }

    @PostMapping("/operations/validate-artifact-integrity")
    public ResponseEntity<ApiResponse<Map<String, Object>>> validateArtifactIntegrity(
            @AuthenticationPrincipal User user,
            HttpServletRequest request) {
        String email = user != null ? user.getEmail() : "ADMIN";
        String ip = request.getRemoteAddr();
        return ResponseEntity.ok(ApiResponse.success("Artifact integrity validation completed",
                operationalResilienceService.validateArtifactIntegrity(email, ip)));
    }

    @GetMapping("/operations/artifact-integrity-history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getArtifactIntegrityHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Artifact integrity history retrieved",
                operationalResilienceService.getArtifactIntegrityHistory(pageable)));
    }

    @GetMapping("/operations/database-recovery-readiness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDatabaseRecoveryReadiness() {
        return ResponseEntity.ok(ApiResponse.success("Database recovery readiness retrieved",
                operationalResilienceService.getDatabaseRecoveryReadiness()));
    }

    @GetMapping("/operations/backup-validation")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getBackupValidationStatus() {
        return ResponseEntity.ok(ApiResponse.success("Backup validation status retrieved",
                operationalResilienceService.getBackupValidationStatus()));
    }

    @PostMapping("/operations/backup-validation/verify-metadata")
    public ResponseEntity<ApiResponse<Map<String, Object>>> verifyBackupMetadata(
            @RequestBody Map<String, Object> payload,
            @AuthenticationPrincipal User user,
            HttpServletRequest request) {
        String email = user != null ? user.getEmail() : "ADMIN";
        String ip = request.getRemoteAddr();
        return ResponseEntity.ok(ApiResponse.success("Backup metadata validated safely",
                operationalResilienceService.validateBackupMetadata(payload, email, ip)));
    }

    @GetMapping("/operations/restore-test-readiness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getRestoreTestReadiness() {
        return ResponseEntity.ok(ApiResponse.success("Restore test readiness retrieved",
                operationalResilienceService.getRestoreTestReadiness()));
    }

    @GetMapping("/operations/timeline")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getOperationalTimeline(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "30") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Operational timeline retrieved",
                operationalResilienceService.getOperationalTimeline(pageable)));
    }

    @GetMapping("/operations/recovery-recommendations")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getRecoveryRecommendations(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Recovery recommendations retrieved",
                operationalResilienceService.getRecoveryRecommendations(pageable)));
    }

    @GetMapping("/operations/ml-safety-status")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMlSafetyStatus() {
        return ResponseEntity.ok(ApiResponse.success("ML safety status retrieved",
                operationalResilienceService.getMlSafetyStatus()));
    }

    // ==================== SPRINT 20: DEPLOYMENT READINESS & CONFIG GOVERNANCE ====================

    @GetMapping("/deployment-readiness/overview")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDeploymentReadinessOverview() {
        return ResponseEntity.ok(ApiResponse.success("Deployment readiness overview retrieved",
                deploymentReadinessService.getOverview()));
    }

    @PostMapping("/deployment-readiness/assess")
    public ResponseEntity<ApiResponse<Map<String, Object>>> runDeploymentReadinessAssessment(
            @AuthenticationPrincipal User user,
            HttpServletRequest request) {
        String email = user != null ? user.getEmail() : "ADMIN";
        String ip = request.getRemoteAddr();
        return ResponseEntity.ok(ApiResponse.success("Deployment readiness assessment completed",
                deploymentReadinessService.runAssessment(email, ip)));
    }

    @GetMapping("/deployment-readiness/history")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getDeploymentReadinessHistory(
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "10") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 50)));
        return ResponseEntity.ok(ApiResponse.success("Deployment readiness history retrieved",
                deploymentReadinessService.getAssessmentHistory(pageable)));
    }

    @GetMapping("/deployment-readiness/config-inventory")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getConfigInventory() {
        return ResponseEntity.ok(ApiResponse.success("Configuration inventory retrieved",
                deploymentReadinessService.getConfigurationInventory()));
    }

    @GetMapping("/deployment-readiness/config-drift")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getConfigDrift() {
        return ResponseEntity.ok(ApiResponse.success("Configuration drift analysis retrieved",
                deploymentReadinessService.detectConfigurationDrift()));
    }

    @GetMapping("/deployment-readiness/security-readiness")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getSecurityReadiness() {
        return ResponseEntity.ok(ApiResponse.success("Security readiness retrieved",
                deploymentReadinessService.getSecurityReadiness()));
    }

    @GetMapping("/deployment-readiness/dependencies")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getDependencyCompatibility() {
        return ResponseEntity.ok(ApiResponse.success("Dependency compatibility retrieved",
                deploymentReadinessService.getDependencyCompatibility()));
    }

    @GetMapping("/deployment-readiness/migrations")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getMigrationReadiness() {
        return ResponseEntity.ok(ApiResponse.success("Database migration readiness retrieved",
                deploymentReadinessService.getMigrationReadiness()));
    }

    @GetMapping("/deployment-readiness/api-compatibility")
    public ResponseEntity<ApiResponse<Map<String, Object>>> getApiCompatibility() {
        return ResponseEntity.ok(ApiResponse.success("API compatibility retrieved",
                deploymentReadinessService.getApiCompatibility()));
    }

    @GetMapping("/deployment-readiness/risk-findings")
    public ResponseEntity<ApiResponse<Page<Map<String, Object>>>> getReleaseRiskFindings(
            @RequestParam(required = false) String assessmentId,
            @RequestParam(defaultValue = "0") int page,
            @RequestParam(defaultValue = "20") int size) {
        Pageable pageable = PageRequest.of(Math.max(0, page), Math.max(1, Math.min(size, 100)));
        return ResponseEntity.ok(ApiResponse.success("Release risk findings retrieved",
                deploymentReadinessService.getRiskFindings(assessmentId, pageable)));
    }

    @GetMapping("/deployment-readiness/evidence/{assessmentId}/export")
    public ResponseEntity<ApiResponse<Map<String, Object>>> exportReleaseReadinessEvidence(
            @PathVariable String assessmentId,
            @AuthenticationPrincipal User user,
            HttpServletRequest request) {
        String email = user != null ? user.getEmail() : "ADMIN";
        String ip = request.getRemoteAddr();
        return ResponseEntity.ok(ApiResponse.success("Release readiness evidence exported",
                deploymentReadinessService.exportReleaseEvidence(assessmentId, email, ip)));
    }
}
