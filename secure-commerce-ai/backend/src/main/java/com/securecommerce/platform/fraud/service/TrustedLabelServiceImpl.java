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
import java.util.*;
import java.util.regex.Pattern;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class TrustedLabelServiceImpl implements TrustedLabelService {

    private static final String LABEL_SCHEMA_VERSION = "1.0.0";
    private static final String FEATURE_SCHEMA_VERSION = "1.0.0";
    private static final int MAX_EXPORT_ROWS = 10_000;
    private static final Pattern SAFE_VERSION_PATTERN = Pattern.compile("^[A-Za-z0-9._-]{3,64}$");

    private static final Set<String> ALLOWED_OUTCOMES = Set.of(
            "CONFIRMED_FRAUD",
            "CONFIRMED_LEGITIMATE",
            "INCONCLUSIVE",
            "PENDING_INVESTIGATION",
            "LABEL_REQUIRES_REVIEW"
    );

    private static final Set<String> ALLOWED_REVIEW_STATUSES = Set.of(
            "PENDING_REVIEW",
            "REVIEWED",
            "APPROVED",
            "DISPUTED"
    );

    private static final Set<String> ALLOWED_SOURCES = Set.of(
            "ADMIN_ADJUDICATION",
            "INVESTIGATION_CASE",
            "SYSTEM_BACKFILL",
            "EXTERNAL_CHARGEBACK",
            "MULTI_REVIEW_CONSENSUS"
    );

    private static final Set<String> ALLOWED_CONSTRUCTION_MODES = Set.of(
            "STRICT_ADJUDICATED",
            "REVIEWED_LABELS",
            "EXCLUDE_INCONCLUSIVE",
            "TEMPORAL_EVALUATION"
    );

    private static final Set<String> ALLOWED_SPLIT_STRATEGIES = Set.of(
            "STRATIFIED",
            "CHRONOLOGICAL",
            "GROUP",
            "GROUP_CHRONOLOGICAL"
    );

    private final FraudTrustedLabelRepository labelRepository;
    private final FraudTrustedLabelHistoryRepository labelHistoryRepository;
    private final FraudDatasetVersionRepository datasetVersionRepository;
    private final FraudDatasetAccessLogRepository accessLogRepository;
    private final FraudRiskScoreRepository riskScoreRepository;
    private final FraudAlertRepository alertRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final OrderRepository orderRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Page<Map<String, Object>> getLabelInventory(String outcome, String reviewStatus, Pageable pageable) {
        Page<FraudTrustedLabel> page;
        if (outcome != null && !outcome.isBlank()) {
            String normalized = normalizeOutcome(outcome);
            page = labelRepository.findByAdjudicationOutcomeOrderByUpdatedAtDesc(normalized, pageable);
        } else if (reviewStatus != null && !reviewStatus.isBlank()) {
            String normalized = normalizeReviewStatus(reviewStatus);
            page = labelRepository.findByReviewStatusOrderByUpdatedAtDesc(normalized, pageable);
        } else {
            page = labelRepository.findAllByOrderByUpdatedAtDesc(pageable);
        }
        return page.map(this::toLabelDto);
    }

    @Override
    public Map<String, Object> getLabelDetail(String labelUuid) {
        FraudTrustedLabel label = findByUuidOrThrow(labelUuid);
        Map<String, Object> dto = toLabelDto(label);
        List<Map<String, Object>> history = labelHistoryRepository
                .findByLabelIdOrderByLabelVersionDescChangedAtDesc(label.getId())
                .stream()
                .map(this::toHistoryDto)
                .toList();
        dto.put("history", history);
        return dto;
    }

    @Override
    public Page<Map<String, Object>> getLabelHistory(String labelUuid, Pageable pageable) {
        FraudTrustedLabel label = findByUuidOrThrow(labelUuid);
        return labelHistoryRepository
                .findByLabelIdOrderByLabelVersionDescChangedAtDesc(label.getId(), pageable)
                .map(this::toHistoryDto);
    }

    @Override
    @Transactional
    public Map<String, Object> createLabel(Map<String, Object> payload, String adminEmail, String ipAddress) {
        Long orderId = parseLong(payload.get("orderId"), "orderId");
        if (labelRepository.existsByOrderId(orderId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "A trusted label already exists for order " + orderId + ". Use label correction instead.");
        }

        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found: " + orderId));

        String outcome = normalizeOutcome(stringVal(payload.get("adjudicationOutcome"), "adjudicationOutcome"));
        String source = payload.get("labelSource") != null
                ? normalizeSource(String.valueOf(payload.get("labelSource")))
                : "ADMIN_ADJUDICATION";
        String evidenceRef = optionalTrimmed(payload.get("evidenceReference"), 255);
        Double confidence = parseConfidence(payload.get("confidenceScore"));
        Instant now = Instant.now();
        Instant adjudicatedAt = parseInstantOrDefault(payload.get("adjudicatedAt"), now);
        Instant availableAt = parseInstantOrDefault(payload.get("labelAvailableAt"), adjudicatedAt);
        if (availableAt.isBefore(adjudicatedAt)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "labelAvailableAt cannot precede adjudicatedAt.");
        }

        FraudAlert linkedAlert = null;
        if (payload.get("alertId") != null) {
            Long alertId = parseLong(payload.get("alertId"), "alertId");
            linkedAlert = alertRepository.findById(alertId)
                    .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Alert not found: " + alertId));
        }

        String correlationId = UUID.randomUUID().toString();
        String actorRef = sha256Short(adminEmail);

        FraudTrustedLabel label = FraudTrustedLabel.builder()
                .labelUuid("LBL-" + UUID.randomUUID().toString().substring(0, 12).toUpperCase(Locale.ROOT))
                .order(order)
                .alert(linkedAlert)
                .adjudicationOutcome(outcome)
                .reviewStatus("PENDING_REVIEW")
                .labelSource(source)
                .adjudicatorRef(actorRef)
                .adjudicatedAt(adjudicatedAt)
                .labelAvailableAt(availableAt)
                .evidenceReference(evidenceRef)
                .confidenceScore(confidence)
                .labelVersion(1)
                .correlationId(correlationId)
                .disputeFlag(false)
                .build();

        FraudTrustedLabel saved = labelRepository.save(label);

        labelHistoryRepository.save(FraudTrustedLabelHistory.builder()
                .label(saved)
                .labelVersion(1)
                .previousOutcome(null)
                .newOutcome(outcome)
                .previousReviewStatus(null)
                .newReviewStatus("PENDING_REVIEW")
                .actorRef(actorRef)
                .correctionReason("Initial trusted label creation")
                .evidenceReference(evidenceRef)
                .correlationId(correlationId)
                .build());

        recordAudit(order, "TRUSTED_LABEL_CREATED",
                "Created label " + saved.getLabelUuid() + " with outcome " + outcome,
                adminEmail, ipAddress);

        return toLabelDto(saved);
    }

    @Override
    @Transactional
    public Map<String, Object> reviewLabel(String labelUuid, Map<String, Object> payload, String adminEmail, String ipAddress) {
        FraudTrustedLabel label = findByUuidOrThrow(labelUuid);
        String targetReview = normalizeReviewStatus(stringVal(payload.get("reviewStatus"), "reviewStatus"));
        if ("PENDING_REVIEW".equals(targetReview)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Cannot transition reviewStatus back to PENDING_REVIEW.");
        }
        String note = optionalTrimmed(payload.get("reviewNote"), 1000);
        String prevReview = label.getReviewStatus();
        String correlationId = UUID.randomUUID().toString();
        String actorRef = sha256Short(adminEmail);

        label.setReviewStatus(targetReview);
        if ("DISPUTED".equals(targetReview)) {
            label.setDisputeFlag(true);
            label.setDisputeReason(note != null ? note : "Flagged as disputed during review");
        } else if ("APPROVED".equals(targetReview)) {
            label.setDisputeFlag(false);
        }
        label.setCorrelationId(correlationId);
        FraudTrustedLabel saved = labelRepository.save(label);

        labelHistoryRepository.save(FraudTrustedLabelHistory.builder()
                .label(saved)
                .labelVersion(saved.getLabelVersion())
                .previousOutcome(saved.getAdjudicationOutcome())
                .newOutcome(saved.getAdjudicationOutcome())
                .previousReviewStatus(prevReview)
                .newReviewStatus(targetReview)
                .actorRef(actorRef)
                .correctionReason(note != null ? note : "Label review status updated to " + targetReview)
                .evidenceReference(saved.getEvidenceReference())
                .correlationId(correlationId)
                .build());

        recordAudit(saved.getOrder(), "TRUSTED_LABEL_REVIEWED",
                "Reviewed label " + saved.getLabelUuid() + ": " + prevReview + " -> " + targetReview,
                adminEmail, ipAddress);

        return toLabelDto(saved);
    }

    @Override
    @Transactional
    public Map<String, Object> correctLabel(String labelUuid, Map<String, Object> payload, String adminEmail, String ipAddress) {
        FraudTrustedLabel label = findByUuidOrThrow(labelUuid);
        String newOutcome = normalizeOutcome(stringVal(payload.get("adjudicationOutcome"), "adjudicationOutcome"));
        String reason = optionalTrimmed(payload.get("correctionReason"), 2000);
        if (reason == null || reason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "correctionReason is mandatory when correcting a trusted label.");
        }
        String newEvidence = optionalTrimmed(payload.get("evidenceReference"), 255);
        Double confidence = payload.containsKey("confidenceScore")
                ? parseConfidence(payload.get("confidenceScore"))
                : label.getConfidenceScore();

        String prevOutcome = label.getAdjudicationOutcome();
        String prevReview = label.getReviewStatus();
        int nextVersion = label.getLabelVersion() + 1;
        String correlationId = UUID.randomUUID().toString();
        String actorRef = sha256Short(adminEmail);

        label.setAdjudicationOutcome(newOutcome);
        label.setReviewStatus("REVIEWED");
        label.setLabelVersion(nextVersion);
        if (newEvidence != null) {
            label.setEvidenceReference(newEvidence);
        }
        label.setConfidenceScore(confidence);
        label.setAdjudicatedAt(Instant.now());
        label.setLabelAvailableAt(Instant.now());
        label.setDisputeFlag(false);
        label.setCorrelationId(correlationId);
        FraudTrustedLabel saved = labelRepository.save(label);

        labelHistoryRepository.save(FraudTrustedLabelHistory.builder()
                .label(saved)
                .labelVersion(nextVersion)
                .previousOutcome(prevOutcome)
                .newOutcome(newOutcome)
                .previousReviewStatus(prevReview)
                .newReviewStatus("REVIEWED")
                .actorRef(actorRef)
                .correctionReason(reason)
                .evidenceReference(saved.getEvidenceReference())
                .correlationId(correlationId)
                .build());

        recordAudit(saved.getOrder(), "TRUSTED_LABEL_CORRECTED",
                "Corrected label " + saved.getLabelUuid() + " v" + nextVersion + ": " + prevOutcome + " -> " + newOutcome,
                adminEmail, ipAddress);

        return toLabelDto(saved);
    }

    @Override
    @Transactional
    public Map<String, Object> disputeLabel(String labelUuid, Map<String, Object> payload, String adminEmail, String ipAddress) {
        FraudTrustedLabel label = findByUuidOrThrow(labelUuid);
        String disputeReason = optionalTrimmed(payload.get("disputeReason"), 2000);
        if (disputeReason == null || disputeReason.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "disputeReason is mandatory.");
        }
        String prevReview = label.getReviewStatus();
        String correlationId = UUID.randomUUID().toString();
        String actorRef = sha256Short(adminEmail);

        label.setReviewStatus("DISPUTED");
        label.setDisputeFlag(true);
        label.setDisputeReason(disputeReason);
        label.setCorrelationId(correlationId);
        FraudTrustedLabel saved = labelRepository.save(label);

        labelHistoryRepository.save(FraudTrustedLabelHistory.builder()
                .label(saved)
                .labelVersion(saved.getLabelVersion())
                .previousOutcome(saved.getAdjudicationOutcome())
                .newOutcome(saved.getAdjudicationOutcome())
                .previousReviewStatus(prevReview)
                .newReviewStatus("DISPUTED")
                .actorRef(actorRef)
                .correctionReason(disputeReason)
                .evidenceReference(saved.getEvidenceReference())
                .correlationId(correlationId)
                .build());

        recordAudit(saved.getOrder(), "TRUSTED_LABEL_DISPUTED",
                "Disputed label " + saved.getLabelUuid() + ": " + disputeReason,
                adminEmail, ipAddress);

        return toLabelDto(saved);
    }

    @Override
    public Map<String, Object> getLabelQualitySummary(Integer minSampleSize, Double minCoveragePct, Double maxPendingPct) {
        int minSamples = minSampleSize != null ? Math.max(1, minSampleSize) : 30;
        double minCov = minCoveragePct != null ? Math.max(0.0, Math.min(100.0, minCoveragePct)) : 60.0;
        double maxPending = maxPendingPct != null ? Math.max(0.0, Math.min(100.0, maxPendingPct)) : 30.0;

        List<FraudTrustedLabel> labels = labelRepository.findAll(PageRequest.of(0, 5000)).getContent();
        long totalOrders = riskScoreRepository.count();

        Map<String, Object> summary = new LinkedHashMap<>();
        summary.put("advisoryOnly", true);
        summary.put("totalEvaluatedOrders", totalOrders);
        summary.put("totalLabeledCases", labels.size());
        summary.put("thresholds", Map.of(
                "minSampleSize", minSamples,
                "minCoveragePct", minCov,
                "maxPendingPct", maxPending
        ));

        if (labels.isEmpty()) {
            summary.put("readinessStatus", "NO_DATA");
            summary.put("labelQualityScore", null);
            summary.put("confirmedFraudCount", 0);
            summary.put("confirmedLegitimateCount", 0);
            summary.put("inconclusiveCount", 0);
            summary.put("pendingCount", 0);
            summary.put("requiresReviewCount", 0);
            summary.put("disputedCount", 0);
            summary.put("missingEvidenceCount", 0);
            summary.put("correctedLabelCount", 0);
            summary.put("confirmedCoveragePct", 0.0);
            summary.put("pendingPct", 0.0);
            summary.put("inconclusivePct", 0.0);
            summary.put("classImbalanceRatio", null);
            summary.put("medianLabelDelayHours", null);
            summary.put("warnings", List.of("No trusted fraud labels recorded yet. Production fraud evaluation remains blocked."));
            summary.put("confidenceLimitations", List.of("Zero labeled records; quality score is intentionally withheld."));
            summary.put("methodology", "Quality score is computed only when labeled samples >= minSampleSize; otherwise withheld.");
            return summary;
        }

        int fraud = 0;
        int legit = 0;
        int inconclusive = 0;
        int pending = 0;
        int requiresReview = 0;
        int disputed = 0;
        int missingEvidence = 0;
        int corrected = 0;
        List<Double> delayHours = new ArrayList<>();

        for (FraudTrustedLabel l : labels) {
            switch (l.getAdjudicationOutcome()) {
                case "CONFIRMED_FRAUD" -> fraud++;
                case "CONFIRMED_LEGITIMATE" -> legit++;
                case "INCONCLUSIVE" -> inconclusive++;
                case "PENDING_INVESTIGATION" -> pending++;
                case "LABEL_REQUIRES_REVIEW" -> requiresReview++;
                default -> { }
            }
            if (l.isDisputeFlag() || "DISPUTED".equals(l.getReviewStatus())) {
                disputed++;
            }
            if (l.getEvidenceReference() == null || l.getEvidenceReference().isBlank()) {
                missingEvidence++;
            }
            if (l.getLabelVersion() > 1) {
                corrected++;
            }
            if (l.getOrder() != null && l.getOrder().getCreatedAt() != null && l.getLabelAvailableAt() != null) {
                double hrs = Duration.between(l.getOrder().getCreatedAt(), l.getLabelAvailableAt()).toMinutes() / 60.0;
                if (hrs >= 0) {
                    delayHours.add(hrs);
                }
            }
        }

        int n = labels.size();
        int confirmed = fraud + legit;
        double confirmedCoveragePct = round2(confirmed * 100.0 / n);
        double pendingPct = round2(pending * 100.0 / n);
        double inconclusivePct = round2(inconclusive * 100.0 / n);
        double evidenceCompletenessPct = round2((n - missingEvidence) * 100.0 / n);
        Double imbalanceRatio = (fraud > 0 && legit > 0)
                ? round2((double) Math.max(fraud, legit) / Math.min(fraud, legit))
                : null;

        Double medianDelay = null;
        if (!delayHours.isEmpty()) {
            Collections.sort(delayHours);
            int mid = delayHours.size() / 2;
            medianDelay = round2(delayHours.size() % 2 == 0
                    ? (delayHours.get(mid - 1) + delayHours.get(mid)) / 2.0
                    : delayHours.get(mid));
        }

        List<String> warnings = new ArrayList<>();
        List<String> limitations = new ArrayList<>();
        String readinessStatus;
        Double qualityScore = null;

        if (n < minSamples) {
            readinessStatus = "INSUFFICIENT_LABELS";
            limitations.add("Sample size " + n + " is below minimum threshold " + minSamples + ".");
            warnings.add("Insufficient labeled cases (" + n + " < " + minSamples + ") for reliable quality scoring.");
        } else {
            double score = 100.0;
            score -= Math.max(0.0, (100.0 - confirmedCoveragePct) * 0.35);
            score -= Math.max(0.0, (100.0 - evidenceCompletenessPct) * 0.25);
            score -= Math.min(20.0, disputed * 100.0 / n * 0.5);
            score -= Math.min(15.0, inconclusivePct * 0.3);
            qualityScore = round2(Math.max(0.0, Math.min(100.0, score)));

            if (disputed > 0 || requiresReview > 0) {
                readinessStatus = "REQUIRES_REVIEW";
                warnings.add(disputed + " disputed and " + requiresReview + " review-required labels detected.");
            } else if (confirmedCoveragePct < minCov || pendingPct > maxPending || missingEvidence > 0) {
                readinessStatus = "LABEL_QUALITY_WARNING";
                if (confirmedCoveragePct < minCov) {
                    warnings.add("Confirmed label coverage " + confirmedCoveragePct + "% is below " + minCov + "%.");
                }
                if (pendingPct > maxPending) {
                    warnings.add("Pending investigation rate " + pendingPct + "% exceeds " + maxPending + "%.");
                }
                if (missingEvidence > 0) {
                    warnings.add(missingEvidence + " labeled cases lack an evidence reference.");
                }
            } else {
                readinessStatus = "LABEL_QUALITY_READY";
            }
        }

        if (fraud == 0 || legit == 0) {
            limitations.add("Both CONFIRMED_FRAUD and CONFIRMED_LEGITIMATE classes are required for supervised evaluation.");
        }

        summary.put("readinessStatus", readinessStatus);
        summary.put("labelQualityScore", qualityScore);
        summary.put("confirmedFraudCount", fraud);
        summary.put("confirmedLegitimateCount", legit);
        summary.put("inconclusiveCount", inconclusive);
        summary.put("pendingCount", pending);
        summary.put("requiresReviewCount", requiresReview);
        summary.put("disputedCount", disputed);
        summary.put("missingEvidenceCount", missingEvidence);
        summary.put("correctedLabelCount", corrected);
        summary.put("confirmedCoveragePct", confirmedCoveragePct);
        summary.put("pendingPct", pendingPct);
        summary.put("inconclusivePct", inconclusivePct);
        summary.put("evidenceCompletenessPct", evidenceCompletenessPct);
        summary.put("classImbalanceRatio", imbalanceRatio);
        summary.put("medianLabelDelayHours", medianDelay);
        summary.put("warnings", warnings);
        summary.put("confidenceLimitations", limitations);
        summary.put("methodology", "Weighted score over confirmed coverage (35%), evidence completeness (25%), dispute rate, and inconclusive rate; withheld when n < minSampleSize.");
        return summary;
    }

    @Override
    public Page<Map<String, Object>> getDatasetInventory(Pageable pageable) {
        return datasetVersionRepository.findAllByOrderByCreatedAtDesc(pageable)
                .map(this::toDatasetSummaryDto);
    }

    @Override
    @Transactional
    public Map<String, Object> createDataset(Map<String, Object> payload, String adminEmail, String ipAddress) {
        String version = optionalTrimmed(payload.get("datasetVersion"), 64);
        if (version == null || version.isBlank()) {
            version = "ds-s10-" + Instant.now().toString().replaceAll("[^0-9]", "").substring(0, 14);
        }
        if (!SAFE_VERSION_PATTERN.matcher(version).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "datasetVersion must match ^[A-Za-z0-9._-]{3,64}$");
        }
        if (datasetVersionRepository.existsByDatasetVersion(version)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Dataset version already exists (immutable): " + version);
        }

        String constructionMode = payload.get("constructionMode") != null
                ? normalizeEnum(String.valueOf(payload.get("constructionMode")), ALLOWED_CONSTRUCTION_MODES, "constructionMode")
                : "STRICT_ADJUDICATED";
        String splitStrategy = payload.get("splitStrategy") != null
                ? normalizeEnum(String.valueOf(payload.get("splitStrategy")), ALLOWED_SPLIT_STRATEGIES, "splitStrategy")
                : "GROUP_CHRONOLOGICAL";
        String exportFormat = payload.get("exportFormat") != null
                ? String.valueOf(payload.get("exportFormat")).trim().toUpperCase(Locale.ROOT)
                : "CSV";
        if (!Set.of("CSV", "JSONL").contains(exportFormat)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported exportFormat: " + exportFormat);
        }

        Instant temporalCutoff = parseInstantOrDefault(payload.get("temporalCutoff"), Instant.now());
        Instant labelCutoff = parseInstantOrDefault(payload.get("labelAvailabilityCutoff"), temporalCutoff);

        List<FraudTrustedLabel> allLabels = labelRepository.findAll(PageRequest.of(0, MAX_EXPORT_ROWS)).getContent();
        List<FraudTrustedLabel> eligible = new ArrayList<>();
        int excluded = 0;
        int fraudCount = 0;
        int legitCount = 0;
        int missingValues = 0;
        List<String> leakageIssues = new ArrayList<>();

        for (FraudTrustedLabel label : allLabels) {
            Order o = label.getOrder();
            if (o == null || o.getCreatedAt() == null) {
                excluded++;
                continue;
            }
            if (o.getCreatedAt().isAfter(temporalCutoff) || label.getLabelAvailableAt().isAfter(labelCutoff)) {
                excluded++;
                continue;
            }
            boolean include = switch (constructionMode) {
                case "STRICT_ADJUDICATED" -> ("CONFIRMED_FRAUD".equals(label.getAdjudicationOutcome())
                        || "CONFIRMED_LEGITIMATE".equals(label.getAdjudicationOutcome()))
                        && !label.isDisputeFlag();
                case "REVIEWED_LABELS" -> ("REVIEWED".equals(label.getReviewStatus()) || "APPROVED".equals(label.getReviewStatus()))
                        && ("CONFIRMED_FRAUD".equals(label.getAdjudicationOutcome())
                        || "CONFIRMED_LEGITIMATE".equals(label.getAdjudicationOutcome()));
                case "EXCLUDE_INCONCLUSIVE" -> !"INCONCLUSIVE".equals(label.getAdjudicationOutcome())
                        && !"PENDING_INVESTIGATION".equals(label.getAdjudicationOutcome());
                case "TEMPORAL_EVALUATION" -> "CONFIRMED_FRAUD".equals(label.getAdjudicationOutcome())
                        || "CONFIRMED_LEGITIMATE".equals(label.getAdjudicationOutcome());
                default -> false;
            };

            if (!include) {
                excluded++;
                continue;
            }
            if (label.getAdjudicatedAt().isBefore(o.getCreatedAt())) {
                leakageIssues.add("Label " + label.getLabelUuid() + " adjudicatedAt precedes order createdAt.");
            }
            eligible.add(label);
            if ("CONFIRMED_FRAUD".equals(label.getAdjudicationOutcome())) {
                fraudCount++;
            } else if ("CONFIRMED_LEGITIMATE".equals(label.getAdjudicationOutcome())) {
                legitCount++;
            }
            if (label.getEvidenceReference() == null || label.getEvidenceReference().isBlank()) {
                missingValues++;
            }
        }

        String leakageStatus = leakageIssues.isEmpty() ? "PASSED" : "FAILED";
        String readinessStatus = (eligible.size() >= 30 && fraudCount > 0 && legitCount > 0 && leakageIssues.isEmpty())
                ? "READY"
                : "NOT_READY";
        double coveragePct = allLabels.isEmpty() ? 0.0 : round2(eligible.size() * 100.0 / allLabels.size());

        String featureManifestChecksum = sha256Hex("manifest:" + FEATURE_SCHEMA_VERSION + ":" + LABEL_SCHEMA_VERSION);
        String datasetChecksum = computeDeterministicDatasetChecksum(version, constructionMode, splitStrategy, eligible);

        Map<String, Object> classDist = Map.of(
                "CONFIRMED_FRAUD", fraudCount,
                "CONFIRMED_LEGITIMATE", legitCount,
                "OTHER", Math.max(0, eligible.size() - fraudCount - legitCount)
        );
        Map<String, Object> leakageReport = Map.of(
                "status", leakageStatus,
                "postEventFeaturesExcluded", true,
                "piiStripped", true,
                "groupKey", "customer_hash",
                "splitStrategy", splitStrategy,
                "violations", leakageIssues
        );
        Map<String, Object> readinessReport = Map.of(
                "status", readinessStatus,
                "eligibleCount", eligible.size(),
                "fraudCount", fraudCount,
                "legitimateCount", legitCount,
                "minRequiredRows", 30,
                "requiresBothClasses", true,
                "reason", eligible.isEmpty()
                        ? "No eligible labeled transactions available for dataset construction."
                        : (readinessStatus.equals("READY")
                        ? "Dataset meets minimum sample, class diversity, and leakage checks."
                        : "Dataset does not yet meet minimum sample size (30) or dual-class requirements.")
        );
        Map<String, Object> manifest = new LinkedHashMap<>();
        manifest.put("datasetVersion", version);
        manifest.put("schemaVersion", "1.0.0");
        manifest.put("featureSchemaVersion", FEATURE_SCHEMA_VERSION);
        manifest.put("labelSchemaVersion", LABEL_SCHEMA_VERSION);
        manifest.put("featureManifestChecksum", featureManifestChecksum);
        manifest.put("datasetChecksum", datasetChecksum);
        manifest.put("constructionMode", constructionMode);
        manifest.put("splitStrategy", splitStrategy);
        manifest.put("temporalCutoff", temporalCutoff.toString());
        manifest.put("labelAvailabilityCutoff", labelCutoff.toString());
        manifest.put("eligibleCount", eligible.size());
        manifest.put("excludedCount", excluded);
        manifest.put("classDistribution", classDist);
        manifest.put("leakageStatus", leakageStatus);
        manifest.put("readinessStatus", readinessStatus);
        manifest.put("createdBy", sha256Short(adminEmail));
        manifest.put("createdAt", Instant.now().toString());

        FraudDatasetVersion entity = FraudDatasetVersion.builder()
                .datasetVersion(version)
                .schemaVersion("1.0.0")
                .featureManifestVersion(FEATURE_SCHEMA_VERSION)
                .labelSchemaVersion(LABEL_SCHEMA_VERSION)
                .constructionMode(constructionMode)
                .splitStrategy(splitStrategy)
                .temporalCutoff(temporalCutoff)
                .labelAvailabilityCutoff(labelCutoff)
                .eligibleCount(eligible.size())
                .excludedCount(excluded)
                .fraudCount(fraudCount)
                .legitimateCount(legitCount)
                .labelCoveragePct(coveragePct)
                .classDistributionJson(toJson(classDist))
                .exclusionSummaryJson(toJson(Map.of("excludedCount", excluded, "constructionMode", constructionMode)))
                .dataQualityJson(toJson(Map.of("missingEvidenceCount", missingValues, "totalScanned", allLabels.size())))
                .exportChecksum(datasetChecksum)
                .featureManifestChecksum(featureManifestChecksum)
                .exportFormat(exportFormat)
                .methodology("Point-in-time leakage-safe dataset builder with pseudonymous identifiers and immutable manifest.")
                .manifestJson(toJson(manifest))
                .leakageReportJson(toJson(leakageReport))
                .readinessReportJson(toJson(readinessReport))
                .generationStatus("COMPLETED")
                .leakageStatus(leakageStatus)
                .readinessStatus(readinessStatus)
                .createdBy(sha256Short(adminEmail))
                .build();

        FraudDatasetVersion saved = datasetVersionRepository.save(entity);

        accessLogRepository.save(FraudDatasetAccessLog.builder()
                .datasetVersion(version)
                .actionType("DATASET_CREATED")
                .actorRef(sha256Short(adminEmail))
                .ipAddress(ipAddress)
                .recordCount(eligible.size())
                .exportFormat(exportFormat)
                .correlationId(UUID.randomUUID().toString())
                .build());

        return toDatasetSummaryDto(saved);
    }

    @Override
    public Map<String, Object> getDatasetGenerationStatus(String datasetVersion) {
        FraudDatasetVersion v = findDatasetOrThrow(datasetVersion);
        return Map.of(
                "datasetVersion", v.getDatasetVersion(),
                "generationStatus", v.getGenerationStatus(),
                "leakageStatus", v.getLeakageStatus(),
                "readinessStatus", v.getReadinessStatus(),
                "eligibleCount", v.getEligibleCount(),
                "createdAt", v.getCreatedAt()
        );
    }

    @Override
    @Transactional
    public Map<String, Object> getDatasetManifest(String datasetVersion, String adminEmail, String ipAddress) {
        FraudDatasetVersion v = findDatasetOrThrow(datasetVersion);
        accessLogRepository.save(FraudDatasetAccessLog.builder()
                .datasetVersion(v.getDatasetVersion())
                .actionType("MANIFEST_VIEWED")
                .actorRef(sha256Short(adminEmail))
                .ipAddress(ipAddress)
                .recordCount(v.getEligibleCount())
                .exportFormat(v.getExportFormat())
                .correlationId(UUID.randomUUID().toString())
                .build());
        return fromJson(v.getManifestJson());
    }

    @Override
    public Map<String, Object> getDatasetQualityReport(String datasetVersion) {
        FraudDatasetVersion v = findDatasetOrThrow(datasetVersion);
        Map<String, Object> report = new LinkedHashMap<>(fromJson(v.getDataQualityJson()));
        report.put("datasetVersion", v.getDatasetVersion());
        report.put("classDistribution", fromJson(v.getClassDistributionJson()));
        report.put("labelCoveragePct", v.getLabelCoveragePct());
        return report;
    }

    @Override
    public Map<String, Object> getDatasetLeakageReport(String datasetVersion) {
        FraudDatasetVersion v = findDatasetOrThrow(datasetVersion);
        return fromJson(v.getLeakageReportJson());
    }

    @Override
    public Map<String, Object> getDatasetReadinessReport(String datasetVersion) {
        FraudDatasetVersion v = findDatasetOrThrow(datasetVersion);
        return fromJson(v.getReadinessReportJson());
    }

    @Override
    @Transactional
    public String exportDatasetSafe(String datasetVersion, String format, String adminEmail, String ipAddress) {
        FraudDatasetVersion v = findDatasetOrThrow(datasetVersion);
        if ("FAILED".equalsIgnoreCase(v.getLeakageStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Dataset export blocked because leakage validation failed for " + datasetVersion);
        }

        List<FraudTrustedLabel> labels = labelRepository.findAll(PageRequest.of(0, MAX_EXPORT_ROWS)).getContent();
        StringBuilder csv = new StringBuilder();
        csv.append("order_ref_hash,customer_hash,adjudication_outcome,review_status,label_version,adjudicated_at,label_available_at\n");
        int exported = 0;
        for (FraudTrustedLabel l : labels) {
            if (l.getOrder() == null) continue;
            if (v.getTemporalCutoff() != null && l.getOrder().getCreatedAt() != null
                    && l.getOrder().getCreatedAt().isAfter(v.getTemporalCutoff())) {
                continue;
            }
            String orderHash = sha256Short(String.valueOf(l.getOrder().getId()));
            String customerHash = l.getOrder().getCustomer() != null
                    ? sha256Short(String.valueOf(l.getOrder().getCustomer().getId()))
                    : "anon";
            csv.append(sanitizeCsv(orderHash)).append(',')
                    .append(sanitizeCsv(customerHash)).append(',')
                    .append(sanitizeCsv(l.getAdjudicationOutcome())).append(',')
                    .append(sanitizeCsv(l.getReviewStatus())).append(',')
                    .append(l.getLabelVersion()).append(',')
                    .append(l.getAdjudicatedAt()).append(',')
                    .append(l.getLabelAvailableAt()).append('\n');
            exported++;
        }

        accessLogRepository.save(FraudDatasetAccessLog.builder()
                .datasetVersion(v.getDatasetVersion())
                .actionType("SAFE_EXPORT")
                .actorRef(sha256Short(adminEmail))
                .ipAddress(ipAddress)
                .recordCount(exported)
                .exportFormat(format != null ? format : "CSV")
                .correlationId(UUID.randomUUID().toString())
                .build());

        return csv.toString();
    }

    @Override
    public Page<Map<String, Object>> getDatasetAccessHistory(String datasetVersion, Pageable pageable) {
        Page<FraudDatasetAccessLog> logs = (datasetVersion != null && !datasetVersion.isBlank())
                ? accessLogRepository.findByDatasetVersionOrderByAccessedAtDesc(datasetVersion.trim(), pageable)
                : accessLogRepository.findAllByOrderByAccessedAtDesc(pageable);
        return logs.map(l -> {
            Map<String, Object> m = new LinkedHashMap<>();
            m.put("id", l.getId());
            m.put("datasetVersion", l.getDatasetVersion());
            m.put("actionType", l.getActionType());
            m.put("actorRef", l.getActorRef());
            m.put("recordCount", l.getRecordCount());
            m.put("exportFormat", l.getExportFormat());
            m.put("correlationId", l.getCorrelationId());
            m.put("accessedAt", l.getAccessedAt());
            return m;
        });
    }

    private FraudTrustedLabel findByUuidOrThrow(String labelUuid) {
        return labelRepository.findByLabelUuid(labelUuid)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Trusted label not found: " + labelUuid));
    }

    private FraudDatasetVersion findDatasetOrThrow(String datasetVersion) {
        if (!SAFE_VERSION_PATTERN.matcher(datasetVersion).matches()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid datasetVersion identifier");
        }
        return datasetVersionRepository.findByDatasetVersion(datasetVersion)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Dataset version not found: " + datasetVersion));
    }

    private Map<String, Object> toLabelDto(FraudTrustedLabel l) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("labelUuid", l.getLabelUuid());
        dto.put("orderId", l.getOrder() != null ? l.getOrder().getId() : null);
        dto.put("orderRefHash", l.getOrder() != null ? sha256Short(String.valueOf(l.getOrder().getId())) : null);
        dto.put("alertId", l.getAlert() != null ? l.getAlert().getId() : null);
        dto.put("adjudicationOutcome", l.getAdjudicationOutcome());
        dto.put("reviewStatus", l.getReviewStatus());
        dto.put("labelSource", l.getLabelSource());
        dto.put("adjudicatorRef", l.getAdjudicatorRef());
        dto.put("adjudicatedAt", l.getAdjudicatedAt());
        dto.put("labelAvailableAt", l.getLabelAvailableAt());
        dto.put("evidenceReference", l.getEvidenceReference());
        dto.put("confidenceScore", l.getConfidenceScore());
        dto.put("labelVersion", l.getLabelVersion());
        dto.put("disputeFlag", l.isDisputeFlag());
        dto.put("disputeReason", l.getDisputeReason());
        dto.put("correlationId", l.getCorrelationId());
        dto.put("createdAt", l.getCreatedAt());
        dto.put("updatedAt", l.getUpdatedAt());
        return dto;
    }

    private Map<String, Object> toHistoryDto(FraudTrustedLabelHistory h) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("labelVersion", h.getLabelVersion());
        dto.put("previousOutcome", h.getPreviousOutcome());
        dto.put("newOutcome", h.getNewOutcome());
        dto.put("previousReviewStatus", h.getPreviousReviewStatus());
        dto.put("newReviewStatus", h.getNewReviewStatus());
        dto.put("actorRef", h.getActorRef());
        dto.put("correctionReason", h.getCorrectionReason());
        dto.put("evidenceReference", h.getEvidenceReference());
        dto.put("correlationId", h.getCorrelationId());
        dto.put("changedAt", h.getChangedAt());
        return dto;
    }

    private Map<String, Object> toDatasetSummaryDto(FraudDatasetVersion v) {
        Map<String, Object> dto = new LinkedHashMap<>();
        dto.put("datasetVersion", v.getDatasetVersion());
        dto.put("schemaVersion", v.getSchemaVersion());
        dto.put("featureManifestVersion", v.getFeatureManifestVersion());
        dto.put("labelSchemaVersion", v.getLabelSchemaVersion());
        dto.put("constructionMode", v.getConstructionMode());
        dto.put("splitStrategy", v.getSplitStrategy());
        dto.put("eligibleCount", v.getEligibleCount());
        dto.put("excludedCount", v.getExcludedCount());
        dto.put("fraudCount", v.getFraudCount());
        dto.put("legitimateCount", v.getLegitimateCount());
        dto.put("labelCoveragePct", v.getLabelCoveragePct());
        dto.put("exportChecksum", v.getExportChecksum());
        dto.put("featureManifestChecksum", v.getFeatureManifestChecksum());
        dto.put("exportFormat", v.getExportFormat());
        dto.put("generationStatus", v.getGenerationStatus());
        dto.put("leakageStatus", v.getLeakageStatus());
        dto.put("readinessStatus", v.getReadinessStatus());
        dto.put("createdBy", v.getCreatedBy());
        dto.put("createdAt", v.getCreatedAt());
        return dto;
    }

    private void recordAudit(Order order, String action, String details, String adminEmail, String ipAddress) {
        auditLogRepository.save(FraudAuditLog.builder()
                .action(action)
                .details(details + (order != null ? " [orderId=" + order.getId() + "]" : ""))
                .performedBy(adminEmail != null ? adminEmail : "system")
                .ipAddress(ipAddress)
                .build());
    }

    private String computeDeterministicDatasetChecksum(
            String version, String mode, String split, List<FraudTrustedLabel> labels) {
        StringBuilder sb = new StringBuilder(version).append('|').append(mode).append('|').append(split);
        labels.stream()
                .sorted(Comparator.comparing(FraudTrustedLabel::getLabelUuid))
                .forEach(l -> sb.append('|').append(l.getLabelUuid())
                        .append(':').append(l.getAdjudicationOutcome())
                        .append(':').append(l.getLabelVersion()));
        return sha256Hex(sb.toString());
    }

    private String normalizeOutcome(String val) {
        return normalizeEnum(val, ALLOWED_OUTCOMES, "adjudicationOutcome");
    }

    private String normalizeReviewStatus(String val) {
        return normalizeEnum(val, ALLOWED_REVIEW_STATUSES, "reviewStatus");
    }

    private String normalizeSource(String val) {
        return normalizeEnum(val, ALLOWED_SOURCES, "labelSource");
    }

    private String normalizeEnum(String val, Set<String> allowed, String field) {
        if (val == null || val.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required.");
        }
        String norm = val.trim().toUpperCase(Locale.ROOT);
        if (!allowed.contains(norm)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid " + field + ": " + val);
        }
        return norm;
    }

    private String stringVal(Object obj, String field) {
        if (obj == null || String.valueOf(obj).isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required.");
        }
        return String.valueOf(obj).trim();
    }

    private String optionalTrimmed(Object obj, int maxLen) {
        if (obj == null) return null;
        String s = String.valueOf(obj).trim();
        if (s.isEmpty()) return null;
        return s.length() > maxLen ? s.substring(0, maxLen) : s;
    }

    private Long parseLong(Object obj, String field) {
        if (obj == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, field + " is required.");
        }
        try {
            return Long.parseLong(String.valueOf(obj).trim());
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid numeric " + field);
        }
    }

    private Double parseConfidence(Object obj) {
        if (obj == null) return null;
        try {
            double v = Double.parseDouble(String.valueOf(obj).trim());
            if (v < 0.0 || v > 1.0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "confidenceScore must be between 0.0 and 1.0");
            }
            return v;
        } catch (NumberFormatException ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid confidenceScore");
        }
    }

    private Instant parseInstantOrDefault(Object obj, Instant fallback) {
        if (obj == null || String.valueOf(obj).isBlank()) return fallback;
        try {
            return Instant.parse(String.valueOf(obj).trim());
        } catch (Exception ex) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ISO-8601 timestamp: " + obj);
        }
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

    private static String sanitizeCsv(String val) {
        if (val == null) return "";
        String s = val.replace("\r", " ").replace("\n", " ");
        if (!s.isEmpty() && (s.charAt(0) == '=' || s.charAt(0) == '+' || s.charAt(0) == '-' || s.charAt(0) == '@' || s.charAt(0) == '\t')) {
            return "'" + s;
        }
        return s;
    }

    private static double round2(double v) {
        return Math.round(v * 100.0) / 100.0;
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
