package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.repository.OrderRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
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
public class DatasetOperationsServiceImpl implements DatasetOperationsService {

    private static final String SCHEMA_VERSION = "1.0.0";
    private static final String MANIFEST_VERSION = "1.0.0";
    private static final int MAX_EXPORT_ROWS = 10_000;
    private static final Set<String> ALLOWED_MATURITIES = Set.of(
            "NOT_REVIEWED", "REVIEW_PENDING", "REVIEWED", "FINALIZED", "REOPENED"
    );

    private final FraudRiskScoreRepository riskScoreRepository;
    private final FraudAlertRepository alertRepository;
    private final FraudShadowEvaluationRepository shadowRepository;
    private final FraudRiskExplanationRepository explanationRepository;
    private final FraudAdjudicationHistoryRepository adjudicationHistoryRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final OrderRepository orderRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Page<Map<String, Object>> getAdjudicationQueue(
            String outcome, String riskLevel, Boolean disagreement,
            Boolean mlFailure, String labelMaturity, String search, Pageable pageable
    ) {
        return getAdjudicationQueue(outcome, riskLevel, disagreement, mlFailure, labelMaturity,
                search, null, null, null, null, "evaluatedAt", pageable);
    }

    @Override
    public Page<Map<String, Object>> getAdjudicationQueue(
            String outcome, String riskLevel, Boolean disagreement,
            Boolean mlFailure, String labelMaturity, String search,
            Boolean evidenceComplete, String reviewPriority,
            Instant startDate, Instant endDate, String sortBy, Pageable pageable
    ) {
        List<FraudRiskScore> scores = riskScoreRepository.findRecentEvaluations(
                org.springframework.data.domain.PageRequest.of(0, 500)
        );
        Map<Long, FraudAlert> alertByOrder = mapLatestAlertByOrder();
        Map<Long, FraudShadowEvaluation> shadowByOrder = mapLatestShadowByOrder();
        Instant staleCutoff = Instant.now().minusSeconds(24L * 3600L);

        List<Map<String, Object>> filtered = new ArrayList<>();
        for (FraudRiskScore s : scores) {
            Order o = s.getOrder();
            if (o == null) continue;
            if (startDate != null && s.getEvaluatedAt() != null && s.getEvaluatedAt().isBefore(startDate)) continue;
            if (endDate != null && s.getEvaluatedAt() != null && s.getEvaluatedAt().isAfter(endDate)) continue;

            FraudAlert alert = alertByOrder.get(o.getId());
            FraudShadowEvaluation shadow = shadowByOrder.get(o.getId());

            String effOutcome = alert != null ? alert.getAdjudicationOutcome().name() : FraudAdjudicationOutcome.UNVERIFIED.name();
            String effMaturity = alert != null && alert.getLabelMaturity() != null ? alert.getLabelMaturity() : "NOT_REVIEWED";
            String effLevel = s.getRiskLevel() != null ? s.getRiskLevel().name() : "LOW";
            String evRef = alert != null ? alert.getEvidenceReference() : null;
            boolean hasEvidence = evRef != null && !evRef.isBlank();

            if (outcome != null && !outcome.isBlank() && !effOutcome.equalsIgnoreCase(outcome.trim())) continue;
            if (riskLevel != null && !riskLevel.isBlank() && !effLevel.equalsIgnoreCase(riskLevel.trim())) continue;
            if (labelMaturity != null && !labelMaturity.isBlank() && !effMaturity.equalsIgnoreCase(labelMaturity.trim())) continue;
            if (evidenceComplete != null && evidenceComplete.booleanValue() != hasEvidence) continue;
            if (Boolean.TRUE.equals(disagreement) && (shadow == null || !Boolean.FALSE.equals(shadow.getAgreement()))) continue;
            if (Boolean.TRUE.equals(mlFailure) && (shadow == null || shadow.getEvaluationStatus() == ShadowEvaluationStatus.COMPLETED)) continue;
            if (search != null && !search.isBlank()) {
                String q = search.trim().toLowerCase(Locale.ROOT);
                String ref = o.getOrderReference() != null ? o.getOrderReference().toLowerCase(Locale.ROOT) : "";
                if (!ref.contains(q) && !String.valueOf(o.getId()).equals(q)) continue;
            }

            // Transparent Review Workflow Priority (operational review urgency, NOT a fraud prediction)
            String calcPriority;
            String priorityReason;
            int priorityRank;
            if ("REOPENED".equalsIgnoreCase(effMaturity)) {
                calcPriority = "PRIORITY";
                priorityReason = "Reopened label requires re-verification";
                priorityRank = 3;
            } else if ("INSUFFICIENT_EVIDENCE".equalsIgnoreCase(effOutcome)) {
                calcPriority = "PRIORITY";
                priorityReason = "Insufficient evidence needs follow-up";
                priorityRank = 3;
            } else if (!"UNVERIFIED".equalsIgnoreCase(effOutcome) && !hasEvidence) {
                calcPriority = "PRIORITY";
                priorityReason = "Adjudicated record missing evidence reference";
                priorityRank = 3;
            } else if ("UNVERIFIED".equalsIgnoreCase(effOutcome) && s.getEvaluatedAt() != null && s.getEvaluatedAt().isBefore(staleCutoff)) {
                calcPriority = "PRIORITY";
                priorityReason = "Unresolved case older than 24h";
                priorityRank = 3;
            } else if ("FINALIZED".equalsIgnoreCase(effMaturity) && hasEvidence) {
                calcPriority = "LOW_PRIORITY";
                priorityReason = "Finalized with evidence reference";
                priorityRank = 1;
            } else {
                calcPriority = "NORMAL";
                priorityReason = "Standard review workflow item";
                priorityRank = 2;
            }

            if (reviewPriority != null && !reviewPriority.isBlank() && !calcPriority.equalsIgnoreCase(reviewPriority.trim())) {
                continue;
            }

            Map<String, Object> row = new LinkedHashMap<>();
            row.put("orderId", o.getId());
            row.put("orderReference", o.getOrderReference());
            row.put("riskScore", s.getRiskScore());
            row.put("riskLevel", effLevel);
            row.put("adjudicationOutcome", effOutcome);
            row.put("labelMaturity", effMaturity);
            row.put("adjudicatedAt", alert != null ? alert.getAdjudicatedAt() : null);
            row.put("adjudicatedBy", alert != null && alert.getAdjudicatedBy() != null ? hashEmail(alert.getAdjudicatedBy().getEmail()) : null);
            row.put("evidenceReference", evRef);
            row.put("evidenceComplete", hasEvidence);
            row.put("reviewPriority", calcPriority);
            row.put("priorityReason", priorityReason);
            row.put("reviewPriorityOnly", true);
            row.put("priorityRank", priorityRank);
            row.put("shadowPrediction", shadow != null ? shadow.getMlPrediction() : null);
            row.put("shadowProbability", shadow != null ? shadow.getMlProbability() : null);
            row.put("shadowModelVersion", shadow != null ? shadow.getModelVersion() : null);
            row.put("shadowStatus", shadow != null && shadow.getEvaluationStatus() != null ? shadow.getEvaluationStatus().name() : null);
            row.put("evaluatedAt", s.getEvaluatedAt());
            filtered.add(row);
        }

        if ("priority".equalsIgnoreCase(sortBy)) {
            filtered.sort(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.getOrDefault("priorityRank", 0)).reversed()
                    .thenComparing(m -> (Instant) m.getOrDefault("evaluatedAt", Instant.EPOCH), Comparator.reverseOrder()));
        } else if ("riskScore".equalsIgnoreCase(sortBy)) {
            filtered.sort(Comparator.comparingInt((Map<String, Object> m) -> (Integer) m.getOrDefault("riskScore", 0)).reversed());
        } else {
            filtered.sort(Comparator.comparing(m -> (Instant) m.getOrDefault("evaluatedAt", Instant.EPOCH), Comparator.reverseOrder()));
        }

        int start = (int) pageable.getOffset();
        int end = Math.min(start + pageable.getPageSize(), filtered.size());
        List<Map<String, Object>> pageContent = start >= filtered.size() ? List.of() : filtered.subList(start, end);
        return new PageImpl<>(pageContent, pageable, filtered.size());
    }

    @Override
    public Map<String, Object> getAdjudicationDetail(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found: " + orderId));
        FraudRiskScore score = riskScoreRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(orderId).orElse(null);
        FraudAlert alert = alertRepository.findFirstByOrderIdOrderByCreatedAtDesc(orderId).orElse(null);
        List<FraudAdjudicationHistory> history = adjudicationHistoryRepository
                .findByOrderIdOrderByAdjudicatedAtDesc(orderId, Pageable.unpaged()).getContent();

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("orderId", order.getId());
        m.put("orderReference", order.getOrderReference());
        m.put("riskScore", score != null ? score.getRiskScore() : null);
        m.put("riskLevel", score != null && score.getRiskLevel() != null ? score.getRiskLevel().name() : null);
        m.put("adjudicationOutcome", alert != null ? alert.getAdjudicationOutcome().name() : "UNVERIFIED");
        m.put("labelMaturity", alert != null ? alert.getLabelMaturity() : "NOT_REVIEWED");
        m.put("evidenceReference", alert != null ? alert.getEvidenceReference() : null);
        m.put("adjudicationNotes", alert != null ? alert.getAdjudicationNotes() : null);
        m.put("adjudicatedAt", alert != null ? alert.getAdjudicatedAt() : null);
        m.put("history", history.stream().map(this::toHistoryDto).toList());
        return m;
    }

    @Override
    public Page<Map<String, Object>> getAdjudicationHistory(Long orderId, Pageable pageable) {
        if (orderId != null) {
            return adjudicationHistoryRepository.findByOrderIdOrderByAdjudicatedAtDesc(orderId, pageable)
                    .map(this::toHistoryDto);
        }
        return adjudicationHistoryRepository.findAllByOrderByAdjudicatedAtDesc(pageable)
                .map(this::toHistoryDto);
    }

    @Override
    @Transactional
    public Map<String, Object> adjudicateOrder(Long orderId, Map<String, Object> payload, String adminEmail, String ipAddress) {
        if (adminEmail == null || adminEmail.isBlank()) {
            throw new ResponseStatusException(HttpStatus.UNAUTHORIZED, "Admin authentication required.");
        }
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found: " + orderId));

        String outcomeRaw = payload != null && payload.get("outcome") != null ? String.valueOf(payload.get("outcome")).trim().toUpperCase(Locale.ROOT) : "";
        FraudAdjudicationOutcome newOutcome;
        try {
            newOutcome = FraudAdjudicationOutcome.valueOf(outcomeRaw);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid adjudication outcome: " + outcomeRaw);
        }

        String maturity = payload.get("labelMaturity") != null
                ? String.valueOf(payload.get("labelMaturity")).trim().toUpperCase(Locale.ROOT)
                : "REVIEWED";
        if (!ALLOWED_MATURITIES.contains(maturity)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid labelMaturity: " + maturity);
        }
        String evidenceRef = payload.get("evidenceReference") != null ? String.valueOf(payload.get("evidenceReference")).trim() : null;
        if (evidenceRef != null && evidenceRef.isBlank()) {
            evidenceRef = null;
        }
        String reason = payload.get("reason") != null ? String.valueOf(payload.get("reason")).trim() : "";

        if (("FINALIZED".equals(maturity) || newOutcome == FraudAdjudicationOutcome.CONFIRMED_FRAUD) && reason.length() < 5) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Review notes (reason >= 5 chars) are required when finalizing or confirming fraud.");
        }
        if ("FINALIZED".equals(maturity) && newOutcome == FraudAdjudicationOutcome.CONFIRMED_FRAUD && evidenceRef == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "Evidence reference is required when finalizing CONFIRMED_FRAUD.");
        }

        FraudAlert alert = alertRepository.findFirstByOrderIdOrderByCreatedAtDesc(orderId).orElse(null);
        String previousOutcome = alert != null ? alert.getAdjudicationOutcome().name() : null;
        String previousMaturity = alert != null ? alert.getLabelMaturity() : null;

        if (alert != null
                && Objects.equals(previousOutcome, newOutcome.name())
                && Objects.equals(previousMaturity, maturity)
                && Objects.equals(alert.getEvidenceReference(), evidenceRef)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Duplicate adjudication rejected: outcome, maturity, and evidence reference are unchanged.");
        }

        if (alert != null) {
            if ("FINALIZED".equalsIgnoreCase(alert.getLabelMaturity()) && !Objects.equals(previousOutcome, newOutcome.name())) {
                maturity = "REOPENED";
            }
            alert.setAdjudicationOutcome(newOutcome);
            alert.setAdjudicatedAt(Instant.now());
            alert.setAdjudicationNotes(reason);
            alert.setLabelMaturity(maturity);
            alert.setEvidenceReference(evidenceRef);
            alertRepository.save(alert);
        }

        FraudAdjudicationHistory hist = FraudAdjudicationHistory.builder()
                .order(order)
                .alert(alert)
                .previousOutcome(previousOutcome)
                .newOutcome(newOutcome.name())
                .labelMaturity(maturity)
                .evidenceReference(evidenceRef)
                .reason(reason)
                .adjudicatedBy(adminEmail)
                .build();
        adjudicationHistoryRepository.save(hist);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("ORDER_ADJUDICATED")
                .performedBy(adminEmail)
                .ipAddress(ipAddress)
                .details(String.format("Order #%d adjudicated: %s -> %s (maturity=%s)",
                        orderId, previousOutcome, newOutcome.name(), maturity))
                .build());

        return toHistoryDto(hist);
    }

    @Override
    public Map<String, Object> getDatasetEligibilityOverview() {
        EligibilityReport report = evaluateEligibilityInternal();
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("totalEvaluations", report.totalRecords);
        m.put("eligibleCount", report.eligibleCount);
        m.put("excludedCount", report.excludedCount);
        m.put("fraudCount", report.fraudCount);
        m.put("legitimateCount", report.legitimateCount);
        m.put("unverifiedCount", report.unverifiedCount);
        m.put("insufficientEvidenceCount", report.insufficientEvidenceCount);
        m.put("labelCoveragePct", report.labelCoveragePct);
        m.put("exclusionReasons", report.exclusionReasons);
        Map<String, String> explanations = new LinkedHashMap<>();
        report.exclusionReasons.forEach((k, v) -> explanations.put(k, explainExclusionReason(k)));
        m.put("exclusionExplanations", explanations);
        m.put("warnings", report.warnings);
        return m;
    }

    private static String explainExclusionReason(String reason) {
        if (reason == null) return "Excluded: unknown reason";
        return switch (reason) {
            case "UNVERIFIED" -> "Excluded: label not yet adjudicated (UNVERIFIED)";
            case "INSUFFICIENT_EVIDENCE" -> "Excluded: insufficient evidence for ground-truth label";
            case "DUPLICATE_ORDER_ID" -> "Excluded: duplicate order reference";
            case "MISSING_FEATURE_SNAPSHOT" -> "Excluded: missing required feature snapshot";
            default -> "Excluded: " + reason.toLowerCase(Locale.ROOT).replace('_', ' ');
        };
    }

    @Override
    public Map<String, Object> getDatasetQualityOverview() {
        EligibilityReport report = evaluateEligibilityInternal();
        long historyCount = adjudicationHistoryRepository.count();

        Map<String, Long> maturityCounts = new LinkedHashMap<>();
        for (String mat : ALLOWED_MATURITIES) maturityCounts.put(mat, 0L);
        for (Object[] row : alertRepository.countByLabelMaturityGrouped()) {
            String mat = row[0] != null ? String.valueOf(row[0]) : "NOT_REVIEWED";
            long cnt = row[1] instanceof Number n ? n.longValue() : 0L;
            maturityCounts.merge(mat, cnt, Long::sum);
        }

        String status = report.eligibleCount == 0 ? "NO_ELIGIBLE_DATA"
                : (report.eligibleCount < 30 || report.fraudCount < 5 ? "INSUFFICIENT_FOR_TRAINING" : "READY_FOR_EVALUATION");

        Map<String, Object> m = new LinkedHashMap<>();
        m.put("qualityStatus", status);
        m.put("totalShadowEvaluations", shadowRepository.count());
        m.put("totalRiskScores", riskScoreRepository.count());
        m.put("eligibleCount", report.eligibleCount);
        m.put("excludedCount", report.excludedCount);
        m.put("fraudCount", report.fraudCount);
        m.put("legitimateCount", report.legitimateCount);
        m.put("unverifiedCount", report.unverifiedCount);
        m.put("insufficientEvidenceCount", report.insufficientEvidenceCount);
        m.put("labelCoveragePct", report.labelCoveragePct);
        m.put("duplicateCount", report.duplicateCount);
        m.put("schemaMismatchCount", report.schemaMismatchCount);
        m.put("invalidProbabilityCount", report.invalidProbabilityCount);
        m.put("labelChangesCount", historyCount);
        m.put("maturityDistribution", maturityCounts);
        m.put("exclusionReasons", report.exclusionReasons);
        Map<String, String> explanations = new LinkedHashMap<>();
        report.exclusionReasons.forEach((k, v) -> explanations.put(k, explainExclusionReason(k)));
        m.put("exclusionExplanations", explanations);
        m.put("warnings", report.warnings);
        return m;
    }

    @Override
    public Map<String, Object> getFeatureManifest() {
        List<Map<String, Object>> allowed = List.of(
                feat("order_amount", "DECIMAL", "Current order currency value", "Order.totalAmount", "PRE_EVALUATION"),
                feat("total_item_count", "INTEGER", "Total units in order", "OrderItems", "PRE_EVALUATION"),
                feat("account_age_hours", "BIGINT", "Account age in hours at evaluation", "User.createdAt", "PRE_EVALUATION"),
                feat("total_orders_count", "BIGINT", "Prior non-cancelled orders", "OrderRepository", "PRE_EVALUATION"),
                feat("historical_total_spend", "DECIMAL", "Prior cumulative spend", "OrderRepository", "PRE_EVALUATION"),
                feat("average_order_value", "DECIMAL", "Historical average order value", "OrderRepository", "PRE_EVALUATION"),
                feat("amount_deviation_ratio", "DOUBLE", "Order amount / AOV", "FraudFeatureExtractor", "PRE_EVALUATION"),
                feat("amount_z_score", "DOUBLE", "Z-score vs historical spend", "FraudFeatureExtractor", "PRE_EVALUATION"),
                feat("orders_in_last_10_minutes", "BIGINT", "10m order velocity", "OrderRepository", "PRE_EVALUATION"),
                feat("orders_in_last_60_minutes", "BIGINT", "60m order velocity", "OrderRepository", "PRE_EVALUATION"),
                feat("orders_in_last_24_hours", "BIGINT", "24h order velocity", "OrderRepository", "PRE_EVALUATION"),
                feat("distinct_ips_last_30_days", "BIGINT", "Distinct login IPs in 30d", "UserLoginEvent", "PRE_EVALUATION"),
                feat("failed_logins_last_24_hours", "BIGINT", "Failed logins in 24h", "UserLoginEvent", "PRE_EVALUATION"),
                feat("payment_failures_last_24_hours", "BIGINT", "Failed payments in 24h", "PaymentRepository", "PRE_EVALUATION"),
                feat("payment_failure_rate", "DOUBLE", "Lifetime payment failure ratio", "PaymentRepository", "PRE_EVALUATION"),
                feat("has_impossible_travel", "BOOLEAN", "Geo velocity > 800 km/h", "UserLoginEvent", "PRE_EVALUATION")
        );
        List<Map<String, Object>> excluded = List.of(
                excl("order_id", "Identifier", "Prevent ID memorization"),
                excl("customer_email", "PII", "Strict privacy policy — never exported"),
                excl("customer_hash", "Pseudonymous PII", "Prevent customer leakage"),
                excl("rule_risk_score", "System Leakage", "Computed by rule engine being evaluated"),
                excl("rule_risk_level", "System Leakage", "Derived from rule_risk_score"),
                excl("adjudication_outcome", "Target Leakage", "Post-hoc admin decision"),
                excl("is_fraud_label", "Target Variable", "Label column only"),
                excl("evaluated_at", "Timestamp Metadata", "Prevent temporal leakage")
        );
        return Map.of(
                "manifestVersion", MANIFEST_VERSION,
                "schemaVersion", SCHEMA_VERSION,
                "allowedFeatures", allowed,
                "excludedColumns", excluded
        );
    }

    @Override
    public Page<Map<String, Object>> getDatasetVersions(Pageable pageable) {
        return datasetVersionRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toVersionDto);
    }

    @Override
    public Map<String, Object> getDatasetVersionDetail(String datasetVersion) {
        FraudDatasetVersion ver = datasetVersionRepository.findByDatasetVersion(datasetVersion)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion));
        return toVersionDto(ver);
    }

    @Override
    @Transactional
    public Map<String, Object> createDatasetVersion(Map<String, Object> payload, String adminEmail, String ipAddress) {
        String versionTag = payload != null && payload.get("datasetVersion") != null
                ? String.valueOf(payload.get("datasetVersion")).trim()
                : "ds-" + Instant.now().toEpochMilli();
        if (datasetVersionRepository.existsByDatasetVersion(versionTag)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Dataset version already exists (immutable): " + versionTag);
        }

        EligibilityReport report = evaluateEligibilityInternal();
        String csv = buildCsv(true);
        String checksum = sha256Hex(csv);

        FraudDatasetVersion entity = FraudDatasetVersion.builder()
                .datasetVersion(versionTag)
                .schemaVersion(SCHEMA_VERSION)
                .featureManifestVersion(MANIFEST_VERSION)
                .eligibleCount(report.eligibleCount)
                .excludedCount(report.excludedCount)
                .fraudCount(report.fraudCount)
                .legitimateCount(report.legitimateCount)
                .labelCoveragePct(report.labelCoveragePct)
                .classDistributionJson(writeJson(Map.of("fraud", report.fraudCount, "legitimate", report.legitimateCount)))
                .exclusionSummaryJson(writeJson(report.exclusionReasons))
                .dataQualityJson(writeJson(Map.of("warnings", report.warnings, "duplicates", report.duplicateCount)))
                .exportChecksum(checksum)
                .exportFormat("CSV")
                .methodology("Adjudicated ground-truth mapping (CONFIRMED_FRAUD=1, LEGITIMATE_TRANSACTION/FALSE_POSITIVE_ALERT=0); UNVERIFIED/INSUFFICIENT_EVIDENCE excluded; PII stripped; CSV formula injection neutralized.")
                .createdBy(adminEmail != null ? adminEmail : "ADMIN")
                .build();
        datasetVersionRepository.save(entity);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("DATASET_VERSION_CREATED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details(String.format("Created immutable dataset version '%s' (eligible=%d, sha256=%s)",
                        versionTag, report.eligibleCount, checksum.substring(0, 12)))
                .build());

        return toVersionDto(entity);
    }

    @Override
    @Transactional
    public String exportPrivacySafeCsv(boolean eligibleOnly, String adminEmail, String ipAddress) {
        String csv = buildCsv(eligibleOnly);
        String checksum = sha256Hex(csv);
        auditLogRepository.save(FraudAuditLog.builder()
                .action("DATASET_EXPORT_SPRINT5")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .ipAddress(ipAddress)
                .details(String.format("Exported privacy-safe CSV (eligibleOnly=%s, sha256=%s)", eligibleOnly, checksum.substring(0, 12)))
                .build());
        return csv;
    }

    private String buildCsv(boolean eligibleOnly) {
        List<FraudRiskScore> scores = riskScoreRepository.findRecentEvaluations(
                org.springframework.data.domain.PageRequest.of(0, MAX_EXPORT_ROWS)
        );
        Map<Long, FraudAlert> alertByOrder = mapLatestAlertByOrder();
        Map<Long, Map<String, Object>> snapByOrder = mapSnapshotsByOrder();

        StringBuilder sb = new StringBuilder();
        sb.append("# schema_version=").append(SCHEMA_VERSION)
                .append(",manifest_version=").append(MANIFEST_VERSION)
                .append(",generated_at=").append(Instant.now()).append("\n");
        sb.append(String.join(",",
                "order_ref_hash", "order_amount", "total_item_count", "account_age_hours",
                "total_orders_count", "historical_total_spend", "average_order_value",
                "amount_deviation_ratio", "amount_z_score", "orders_in_last_10_minutes",
                "orders_in_last_60_minutes", "orders_in_last_24_hours", "distinct_ips_last_30_days",
                "failed_logins_last_24_hours", "payment_failures_last_24_hours", "payment_failure_rate",
                "has_impossible_travel", "adjudication_outcome", "is_fraud_label"
        )).append("\n");

        int count = 0;
        for (FraudRiskScore s : scores) {
            if (count >= MAX_EXPORT_ROWS) break;
            Order o = s.getOrder();
            if (o == null) continue;
            FraudAlert alert = alertByOrder.get(o.getId());
            FraudAdjudicationOutcome outcome = alert != null ? alert.getAdjudicationOutcome() : FraudAdjudicationOutcome.UNVERIFIED;

            Integer label;
            if (outcome == FraudAdjudicationOutcome.CONFIRMED_FRAUD) label = 1;
            else if (outcome == FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION || outcome == FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT) label = 0;
            else {
                if (eligibleOnly) continue;
                label = -1;
            }

            Map<String, Object> snap = snapByOrder.getOrDefault(o.getId(), Map.of());
            String refHash = "ord_" + sha256Hex(String.valueOf(o.getId())).substring(0, 12);

            sb.append(sanitizeCsvCell(refHash)).append(",")
                    .append(snap.getOrDefault("currentOrderAmount", o.getTotalAmount() != null ? o.getTotalAmount() : 0)).append(",")
                    .append(snap.getOrDefault("totalItemCount", 1)).append(",")
                    .append(snap.getOrDefault("accountAgeHours", 0)).append(",")
                    .append(snap.getOrDefault("totalOrdersCount", 1)).append(",")
                    .append(snap.getOrDefault("historicalTotalSpend", 0)).append(",")
                    .append(snap.getOrDefault("averageOrderValue", 0)).append(",")
                    .append(snap.getOrDefault("amountDeviationRatio", 1.0)).append(",")
                    .append(snap.getOrDefault("amountZScore", "")).append(",")
                    .append(snap.getOrDefault("ordersInLast10Minutes", 0)).append(",")
                    .append(snap.getOrDefault("ordersInLast60Minutes", 0)).append(",")
                    .append(snap.getOrDefault("ordersInLast24Hours", 0)).append(",")
                    .append(snap.getOrDefault("distinctIpsLast30Days", 1)).append(",")
                    .append(snap.getOrDefault("failedLoginsLast24Hours", 0)).append(",")
                    .append(snap.getOrDefault("paymentFailuresLast24Hours", 0)).append(",")
                    .append(snap.getOrDefault("paymentFailureRate", 0.0)).append(",")
                    .append(snap.getOrDefault("hasImpossibleTravel", false)).append(",")
                    .append(sanitizeCsvCell(outcome.name())).append(",")
                    .append(label).append("\n");
            count++;
        }
        return sb.toString();
    }

    /**
     * Neutralizes spreadsheet formula injection (=, +, -, @, tab, CR).
     */
    public static String sanitizeCsvCell(String raw) {
        if (raw == null) return "";
        String val = raw.replace("\"", "\"\"");
        if (!val.isEmpty()) {
            char first = val.charAt(0);
            if (first == '=' || first == '+' || first == '-' || first == '@' || first == '\t' || first == '\r') {
                val = "'" + val;
            }
        }
        return val.contains(",") ? "\"" + val + "\"" : val;
    }

    private EligibilityReport evaluateEligibilityInternal() {
        EligibilityReport r = new EligibilityReport();
        List<FraudRiskScore> scores = riskScoreRepository.findRecentEvaluations(
                org.springframework.data.domain.PageRequest.of(0, MAX_EXPORT_ROWS)
        );
        Map<Long, FraudAlert> alertByOrder = mapLatestAlertByOrder();
        Map<Long, FraudShadowEvaluation> shadowByOrder = mapLatestShadowByOrder();
        Set<Long> seenOrders = new HashSet<>();

        r.totalRecords = scores.size();
        for (FraudRiskScore s : scores) {
            Order o = s.getOrder();
            if (o == null) {
                r.excludedCount++;
                r.exclusionReasons.merge("missing_order", 1, Integer::sum);
                continue;
            }
            if (!seenOrders.add(o.getId())) {
                r.duplicateCount++;
                r.excludedCount++;
                r.exclusionReasons.merge("duplicate_order", 1, Integer::sum);
                continue;
            }
            FraudShadowEvaluation sh = shadowByOrder.get(o.getId());
            if (sh != null) {
                if (sh.getFeatureSchemaVersion() != null && !SCHEMA_VERSION.equals(sh.getFeatureSchemaVersion())) {
                    r.schemaMismatchCount++;
                }
                if (sh.getMlProbability() != null && (!Double.isFinite(sh.getMlProbability()) || sh.getMlProbability() < 0.0 || sh.getMlProbability() > 1.0)) {
                    r.invalidProbabilityCount++;
                }
            }

            FraudAlert a = alertByOrder.get(o.getId());
            FraudAdjudicationOutcome out = a != null ? a.getAdjudicationOutcome() : FraudAdjudicationOutcome.UNVERIFIED;
            if (out == FraudAdjudicationOutcome.CONFIRMED_FRAUD) {
                r.eligibleCount++;
                r.fraudCount++;
            } else if (out == FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION || out == FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT) {
                r.eligibleCount++;
                r.legitimateCount++;
            } else if (out == FraudAdjudicationOutcome.INSUFFICIENT_EVIDENCE) {
                r.excludedCount++;
                r.insufficientEvidenceCount++;
                r.exclusionReasons.merge("insufficient_evidence", 1, Integer::sum);
            } else {
                r.excludedCount++;
                r.unverifiedCount++;
                r.exclusionReasons.merge("unverified_adjudication", 1, Integer::sum);
            }
        }

        if (r.totalRecords > 0) {
            r.labelCoveragePct = Math.round((double) r.eligibleCount / r.totalRecords * 1000.0) / 10.0;
        }
        if (r.eligibleCount < 30) r.warnings.add("Small eligible dataset (n=" + r.eligibleCount + " < 30).");
        if (r.fraudCount < 5) r.warnings.add("Insufficient confirmed fraud records (" + r.fraudCount + " < 5).");
        if (r.legitimateCount < 5) r.warnings.add("Insufficient legitimate records (" + r.legitimateCount + " < 5).");
        if (r.unverifiedCount > 0) r.warnings.add(r.unverifiedCount + " unverified records excluded from supervised dataset.");
        if (r.labelCoveragePct < 50.0) r.warnings.add("Label coverage (" + r.labelCoveragePct + "%) is below 50% target.");
        return r;
    }

    private Map<Long, FraudAlert> mapLatestAlertByOrder() {
        Map<Long, FraudAlert> map = new HashMap<>();
        var page = org.springframework.data.domain.PageRequest.of(
                0, MAX_EXPORT_ROWS, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "createdAt"));
        for (FraudAlert a : alertRepository.findAll(page).getContent()) {
            if (a.getOrder() != null) map.putIfAbsent(a.getOrder().getId(), a);
        }
        return map;
    }

    private Map<Long, FraudShadowEvaluation> mapLatestShadowByOrder() {
        Map<Long, FraudShadowEvaluation> map = new HashMap<>();
        var page = org.springframework.data.domain.PageRequest.of(
                0, MAX_EXPORT_ROWS, org.springframework.data.domain.Sort.by(org.springframework.data.domain.Sort.Direction.DESC, "evaluatedAt"));
        for (FraudShadowEvaluation s : shadowRepository.findAll(page).getContent()) {
            if (s.getOrder() != null) map.putIfAbsent(s.getOrder().getId(), s);
        }
        return map;
    }

    private Map<Long, Map<String, Object>> mapSnapshotsByOrder() {
        Map<Long, Map<String, Object>> map = new HashMap<>();
        var page = org.springframework.data.domain.PageRequest.of(0, MAX_EXPORT_ROWS);
        for (FraudRiskExplanation e : explanationRepository.findAll(page).getContent()) {
            try {
                if (e.getOrder() != null && e.getFeatureSnapshot() != null) {
                    map.putIfAbsent(e.getOrder().getId(), objectMapper.readValue(e.getFeatureSnapshot(), new TypeReference<>() {}));
                }
            } catch (Exception ignored) {}
        }
        return map;
    }

    private Map<String, Object> toHistoryDto(FraudAdjudicationHistory h) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("id", h.getId());
        m.put("orderId", h.getOrder() != null ? h.getOrder().getId() : null);
        m.put("previousOutcome", h.getPreviousOutcome());
        m.put("newOutcome", h.getNewOutcome());
        m.put("labelMaturity", h.getLabelMaturity());
        m.put("evidenceReference", h.getEvidenceReference());
        m.put("reason", h.getReason());
        m.put("adjudicatedBy", hashEmail(h.getAdjudicatedBy()));
        m.put("adjudicatedAt", h.getAdjudicatedAt());
        return m;
    }

    private Map<String, Object> toVersionDto(FraudDatasetVersion v) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("datasetVersion", v.getDatasetVersion());
        m.put("schemaVersion", v.getSchemaVersion());
        m.put("featureManifestVersion", v.getFeatureManifestVersion());
        m.put("eligibleCount", v.getEligibleCount());
        m.put("excludedCount", v.getExcludedCount());
        m.put("fraudCount", v.getFraudCount());
        m.put("legitimateCount", v.getLegitimateCount());
        m.put("labelCoveragePct", v.getLabelCoveragePct());
        m.put("exportChecksum", v.getExportChecksum());
        m.put("exportFormat", v.getExportFormat());
        m.put("methodology", v.getMethodology());
        m.put("createdBy", hashEmail(v.getCreatedBy()));
        m.put("createdAt", v.getCreatedAt());
        return m;
    }

    private static Map<String, Object> feat(String n, String t, String d, String s, String a) {
        return Map.of("name", n, "dataType", t, "description", d, "source", s, "availability", a, "allowed", true, "schemaVersion", SCHEMA_VERSION);
    }

    private static Map<String, Object> excl(String n, String cat, String reason) {
        return Map.of("name", n, "category", cat, "exclusionReason", reason, "allowed", false, "schemaVersion", SCHEMA_VERSION);
    }

    private String writeJson(Object obj) {
        try { return objectMapper.writeValueAsString(obj); } catch (Exception e) { return "{}"; }
    }

    private static String hashEmail(String email) {
        if (email == null) return "admin_unknown";
        return "adm_" + sha256Hex(email).substring(0, 8);
    }

    private static String sha256Hex(String input) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] b = md.digest(input.getBytes(StandardCharsets.UTF_8));
            StringBuilder hex = new StringBuilder();
            for (byte x : b) hex.append(String.format("%02x", x));
            return hex.toString();
        } catch (Exception e) {
            return "0";
        }
    }

    private static class EligibilityReport {
        int totalRecords, eligibleCount, excludedCount, fraudCount, legitimateCount, unverifiedCount, insufficientEvidenceCount;
        int duplicateCount, schemaMismatchCount, invalidProbabilityCount;
        double labelCoveragePct;
        Map<String, Integer> exclusionReasons = new LinkedHashMap<>();
        List<String> warnings = new ArrayList<>();
    }
}
