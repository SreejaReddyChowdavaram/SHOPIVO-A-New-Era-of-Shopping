package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.event.dto.EventResponse;
import com.securecommerce.platform.event.dto.LoginEventResponse;
import com.securecommerce.platform.event.entity.UserEvent;
import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserEventRepository;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.dto.*;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.event.FraudRuleEvaluatedEvent;
import com.securecommerce.platform.fraud.repository.FraudAdjudicationHistoryRepository;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskExplanationRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional
public class FraudDetectionServiceImpl implements FraudDetectionService {

    private static final String ENGINE_VERSION = "2.0";
    private static final int ALERT_THRESHOLD = 50;

    private final FraudFeatureExtractor featureExtractor;
    private final FraudRuleEngine fraudRuleEngine;
    private final BehaviouralAnomalyEvaluator anomalyEvaluator;
    private final FraudRiskScoreRepository fraudRiskScoreRepository;
    private final FraudAlertRepository fraudAlertRepository;
    private final FraudAdjudicationHistoryRepository fraudAdjudicationHistoryRepository;
    private final FraudRiskExplanationRepository fraudRiskExplanationRepository;
    private final ShadowEvaluationService shadowEvaluationService;
    private final OrderRepository orderRepository;
    private final PaymentRepository paymentRepository;
    private final UserRepository userRepository;
    private final UserLoginEventRepository userLoginEventRepository;
    private final UserEventRepository userEventRepository;
    private final ApplicationEventPublisher eventPublisher;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    public FraudEvaluationResult evaluateOrder(Order order, User customer) {
        try {
            if (order == null || customer == null) {
                return new FraudEvaluationResult(0, RiskLevel.LOW, FraudDecision.ALLOW, Collections.emptyList(), Instant.now(), ENGINE_VERSION);
            }

            // 1. Feature Extraction Layer
            FraudFeatures features = featureExtractor.extractFeatures(order, customer);

            // 2. Hybrid Evaluation: Rule-Based Engine + Statistical Behavioural Anomaly Engine
            List<RiskFactor> factors = new ArrayList<>();
            factors.addAll(fraudRuleEngine.evaluateRules(features));
            factors.addAll(anomalyEvaluator.evaluateAnomalies(features));

            // 3. Aggregate Risk Score: points x weight, guarded against negative or non-finite values
            int rawScore = (int) Math.round(factors.stream()
                    .mapToDouble(f -> {
                        if (f.points() <= 0) return 0.0;
                        double w = f.weight();
                        if (!Double.isFinite(w) || w <= 0.0 || w > 5.0) {
                            log.warn("CONFIGURATION_WARNING: Invalid weight {} configured for risk factor {}. Clamping weight to 1.0 to prevent unintended risk decisions.",
                                    w, f.code());
                            w = 1.0;
                        }
                        return f.points() * w;
                    })
                    .sum());
            int score = Math.max(0, Math.min(100, rawScore));
            RiskLevel level = RiskLevel.fromScore(score);

            // 4. Advisory Decision Mapping (Advisory only — NEVER blocks checkout)
            FraudDecision decision;
            if (score >= 75) {
                decision = FraudDecision.PRIORITY_REVIEW;
            } else if (score >= 50) {
                decision = FraudDecision.REVIEW;
            } else if (score >= 30) {
                decision = FraudDecision.MONITOR;
            } else {
                decision = FraudDecision.ALLOW;
            }

            // 5. Serialize factors for persistent audit
            String factorsJson = "[]";
            try {
                factorsJson = objectMapper.writeValueAsString(factors);
            } catch (JsonProcessingException e) {
                log.warn("Failed to serialize fraud risk factors for order {}: {}", order.getId(), e.getMessage());
            }

            // 6. Save or update FraudRiskScore & 7. Alert Management
            // Defense-in-depth idempotent evaluation & alert management:
            // 1. Process-level synchronization prevents races between concurrent threads in the same node/JVM.
            // 2. Database partial unique index (V33) and DataIntegrityViolationException handle cross-node races in clustered deployments.
            synchronized (("order-eval-lock-" + order.getId()).intern()) {
                FraudRiskScore riskScore = fraudRiskScoreRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(order.getId())
                        .orElse(FraudRiskScore.builder()
                                .order(order)
                                .user(customer)
                                .build());

                riskScore.setRiskScore(score);
                riskScore.setRiskLevel(level);
                riskScore.setRiskFactors(factorsJson);
                riskScore.setDecision(decision);
                riskScore.setEngineVersion(ENGINE_VERSION);
                fraudRiskScoreRepository.save(riskScore);

                // Save or update explainable factor breakdown & feature snapshot
                saveExplanationSnapshot(order, riskScore, score, level, factors, features);

                // Safe Shadow Mode: publish AFTER_COMMIT event so ML HTTP inference never holds DB locks
                eventPublisher.publishEvent(new FraudRuleEvaluatedEvent(order.getId(), score, level, features));

                // 7. Alert Management with Idempotent Deduplication and Concurrency Protection
                if (score >= ALERT_THRESHOLD) {
                    AlertSeverity severity = score >= 75 ? AlertSeverity.CRITICAL : AlertSeverity.HIGH;
                    String primaryType = factors.isEmpty() ? "SUSPICIOUS_ACTIVITY" : factors.get(0).code();

                    StringBuilder descBuilder = new StringBuilder();
                    descBuilder.append(String.format("Order %s flagged with %s risk (Score: %d/100, Engine v%s). ",
                            order.getOrderReference() != null ? order.getOrderReference() : "#" + order.getId(),
                            level, score, ENGINE_VERSION));

                    for (RiskFactor factor : factors) {
                        descBuilder.append(String.format("[%s: %s (Weight: %.1f)] ",
                                factor.title(), factor.evidence(), factor.weight()));
                    }

                    try {
                        Optional<FraudAlert> activeAlertOpt = fraudAlertRepository.findFirstByOrderIdAndStatusIn(
                                order.getId(), List.of(AlertStatus.OPEN, AlertStatus.INVESTIGATING)
                        );

                        if (activeAlertOpt.isPresent()) {
                            FraudAlert alert = activeAlertOpt.get();
                            if (severity.ordinal() > alert.getSeverity().ordinal()) {
                                alert.setSeverity(severity);
                            }
                            alert.setDescription(descBuilder.toString().trim());
                            fraudAlertRepository.save(alert);
                            log.info("Updated existing active fraud alert #{} for order {}", alert.getId(), order.getId());
                        } else {
                            // Check if order was already resolved or marked false positive by administrator
                            Optional<FraudAlert> resolvedOpt = fraudAlertRepository.findFirstByOrderIdAndStatusIn(
                                    order.getId(), List.of(AlertStatus.RESOLVED, AlertStatus.FALSE_POSITIVE)
                            );

                            if (resolvedOpt.isPresent()) {
                                FraudAlert resolved = resolvedOpt.get();
                                log.info("Order #{} alert #{} already resolved as {} (adjudication: {}). Preserving resolution; alert not reopened.",
                                        order.getId(), resolved.getId(), resolved.getStatus(), resolved.getAdjudicationOutcome());
                            } else {
                                FraudAlert alert = FraudAlert.builder()
                                        .user(customer)
                                        .order(order)
                                        .alertType(primaryType)
                                        .severity(severity)
                                        .description(descBuilder.toString().trim())
                                        .status(AlertStatus.OPEN)
                                        .adjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED)
                                        .build();
                                fraudAlertRepository.saveAndFlush(alert);
                                log.warn("HYBRID FRAUD ALERT CREATED (Monitoring Mode): alertId={}, orderRef={}, user={}, score={}, level={}",
                                        alert.getId(), order.getOrderReference(), customer.getEmail(), score, level);
                            }
                        }
                    } catch (org.springframework.dao.DataIntegrityViolationException dive) {
                        // Gracefully handle database uniqueness conflict from concurrent inserts across clustered nodes
                        log.warn("Database unique constraint prevented duplicate active fraud alert for order #{}. Conflict resolution triggered: {}",
                                order.getId(), dive.getMessage());
                        fraudAlertRepository.findFirstByOrderIdAndStatusIn(order.getId(), List.of(AlertStatus.OPEN, AlertStatus.INVESTIGATING))
                                .ifPresent(active -> {
                                    if (severity.ordinal() > active.getSeverity().ordinal()) {
                                        active.setSeverity(severity);
                                    }
                                    active.setDescription(descBuilder.toString().trim());
                                    fraudAlertRepository.save(active);
                                    log.info("Merged concurrent evaluation into existing active alert #{} for order #{}", active.getId(), order.getId());
                                });
                    }
                } else {
                    log.info("Hybrid fraud evaluation completed (Monitoring Mode): orderRef={}, user={}, score={}, level={}, decision={}",
                            order.getOrderReference(), customer.getEmail(), score, level, decision);
                }
            }

            return new FraudEvaluationResult(score, level, decision, factors, Instant.now(), ENGINE_VERSION);

        } catch (Exception e) {
            // CRITICAL SAFEGUARD: Evaluation errors must NEVER break checkout or throw to customer!
            log.error("Safe fallback triggered in FraudDetectionService.evaluateOrder for order {}: {}",
                    order != null ? order.getId() : "null", e.getMessage(), e);
            return new FraudEvaluationResult(0, RiskLevel.LOW, FraudDecision.ALLOW, Collections.emptyList(), Instant.now(), ENGINE_VERSION);
        }
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FraudAlertResponse> getAlerts(AlertStatus status, AlertSeverity severity, Pageable pageable) {
        return fraudAlertRepository.findFiltered(status, severity, pageable)
                .map(FraudAlertResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public Page<FraudAlertResponse> getAlertsAdvanced(AlertStatus status, AlertSeverity severity, Instant startDate, Instant endDate, Pageable pageable) {
        return fraudAlertRepository.findFilteredAdvanced(status, severity, startDate, endDate, pageable)
                .map(FraudAlertResponse::from);
    }

    @Override
    @Transactional(readOnly = true)
    public FraudAlertResponse getAlertById(Long alertId) {
        FraudAlert alert = fraudAlertRepository.findWithDetailsById(alertId);
        if (alert == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud alert not found: " + alertId);
        }
        return FraudAlertResponse.from(alert);
    }

    @Override
    @Transactional
    public FraudEvaluationResult evaluateOrderById(Long orderId, Long customerId) {
        if (orderId == null || customerId == null) {
            log.warn("Cannot evaluate fraud for null orderId or customerId");
            return new FraudEvaluationResult(0, RiskLevel.LOW, FraudDecision.ALLOW, Collections.emptyList(), Instant.now(), ENGINE_VERSION);
        }
        Order order = orderRepository.findById(orderId).orElse(null);
        User customer = userRepository.findById(customerId).orElse(null);
        if (order == null || customer == null) {
            log.warn("Cannot evaluate fraud: order #{} or customer #{} not found in database", orderId, customerId);
            return new FraudEvaluationResult(0, RiskLevel.LOW, FraudDecision.ALLOW, Collections.emptyList(), Instant.now(), ENGINE_VERSION);
        }
        return evaluateOrder(order, customer);
    }

    @Override
    @Transactional
    public FraudAlertResponse resolveAlert(Long alertId, FraudResolveAlertRequest request, User admin) {
        FraudAlert alert = fraudAlertRepository.findById(alertId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud alert not found: " + alertId));

        alert.setStatus(request.status());
        alert.setResolutionNote(request.resolutionNote());
        alert.setResolvedBy(admin);
        alert.setResolvedAt(Instant.now());

        if (request.adjudicationOutcome() != null) {
            alert.setAdjudicationOutcome(request.adjudicationOutcome());
            alert.setAdjudicatedBy(admin);
            alert.setAdjudicatedAt(Instant.now());
            alert.setAdjudicationNotes(request.resolutionNote());
        }

        FraudAlert saved = fraudAlertRepository.save(alert);
        log.info("Fraud alert #{} resolved to status {} (adjudication: {}) by admin {}",
                alertId, request.status(), saved.getAdjudicationOutcome(), admin.getEmail());
        return FraudAlertResponse.from(saved);
    }

    @Override
    @Transactional
    public FraudAlertResponse adjudicateAlert(Long alertId, FraudAdjudicateRequest request, User admin) {
        FraudAlert alert = fraudAlertRepository.findById(alertId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud alert not found: " + alertId));

        String previousOutcome = alert.getAdjudicationOutcome() != null ? alert.getAdjudicationOutcome().name() : null;
        String nextMaturity = "FINALIZED".equalsIgnoreCase(alert.getLabelMaturity()) ? "REOPENED" : "REVIEWED";

        alert.setAdjudicationOutcome(request.outcome());
        alert.setAdjudicatedBy(admin);
        alert.setAdjudicatedAt(Instant.now());
        alert.setAdjudicationNotes(request.notes());
        alert.setLabelMaturity(nextMaturity);

        // Workflow status remains strictly decoupled from adjudication outcome unless explicitly requested
        if (request.status() != null) {
            alert.setStatus(request.status());
            if (alert.getResolvedAt() == null && (request.status() == AlertStatus.RESOLVED || request.status() == AlertStatus.FALSE_POSITIVE)) {
                alert.setResolvedBy(admin);
                alert.setResolvedAt(Instant.now());
                alert.setResolutionNote(request.notes());
            }
        }

        FraudAlert saved = fraudAlertRepository.save(alert);
        if (saved.getOrder() != null) {
            fraudAdjudicationHistoryRepository.save(FraudAdjudicationHistory.builder()
                    .order(saved.getOrder())
                    .alert(saved)
                    .previousOutcome(previousOutcome)
                    .newOutcome(request.outcome().name())
                    .labelMaturity(nextMaturity)
                    .reason(request.notes())
                    .adjudicatedBy(admin != null ? admin.getEmail() : "ADMIN")
                    .build());
        }
        log.info("Fraud alert #{} adjudicated as outcome {} by admin {}", alertId, request.outcome(), admin.getEmail());
        return FraudAlertResponse.from(saved);
    }

    @Override
    @Transactional(readOnly = true)
    public FraudRiskScoreResponse getRiskScoreForOrder(Long orderId) {
        FraudRiskScore score = fraudRiskScoreRepository.findWithDetailsByOrderId(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No risk score found for order: " + orderId));
        return FraudRiskScoreResponse.from(score);
    }

    @Override
    @Transactional(readOnly = true)
    public FraudInvestigationResponse getInvestigationProfile(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found: " + userId));

        long totalOrders = orderRepository.countByCustomerId(userId);
        long openAlerts = fraudAlertRepository.countByUserIdAndStatus(userId, AlertStatus.OPEN);

        List<FraudRiskScore> riskHistory = fraudRiskScoreRepository.findByUserIdOrderByEvaluatedAtDesc(userId, PageRequest.of(0, 10));
        List<FraudRiskScoreResponse> riskResponses = riskHistory.stream()
                .map(FraudRiskScoreResponse::from)
                .toList();

        List<FraudAlert> alerts = fraudAlertRepository.findByUserIdOrderByCreatedAtDesc(userId, PageRequest.of(0, 10));
        List<FraudAlertResponse> alertResponses = alerts.stream()
                .map(FraudAlertResponse::from)
                .toList();

        // Calculate dynamic trust score (0 - 100)
        TrustScoreResponse trustInfo = computeTrustScore(user, totalOrders, openAlerts, riskHistory);

        // Recent logins and user events
        List<UserLoginEvent> logins = userLoginEventRepository.findTop10ByUserEmailIgnoreCaseOrderByLoginTimestampDesc(user.getEmail());
        List<LoginEventResponse> loginResponses = logins.stream()
                .map(LoginEventResponse::from)
                .toList();

        List<UserEvent> events = userEventRepository.findByUserIdOrderByEventTimestampDesc(userId);
        List<EventResponse> eventResponses = events.stream()
                .limit(20)
                .map(EventResponse::from)
                .toList();

        List<Order> customerOrders = orderRepository.findByCustomerIdOrderByCreatedAtDesc(userId);
        java.math.BigDecimal totalSpent = java.math.BigDecimal.ZERO;
        long cancelledOrders = 0;
        for (Order o : customerOrders) {
            if (o.getStatus() == com.securecommerce.platform.order.entity.OrderStatus.CANCELLED) {
                cancelledOrders++;
            } else if (o.getTotalAmount() != null) {
                totalSpent = totalSpent.add(o.getTotalAmount());
            }
        }

        Instant twentyFourHoursAgo = Instant.now().minus(24, java.time.temporal.ChronoUnit.HOURS);
        long failedPaymentsLast24h = 0;
        try {
            failedPaymentsLast24h = paymentRepository.countByCustomerIdAndPaymentStatusAndCreatedAtAfter(
                    userId, com.securecommerce.platform.payment.entity.PaymentStatus.FAILED, twentyFourHoursAgo
            );
        } catch (Exception ignored) {
        }

        return new FraudInvestigationResponse(
                user.getId(),
                user.getEmail(),
                user.getFullName(),
                user.getRole().name(),
                user.isEnabled(),
                user.getCreatedAt(),
                trustInfo.trustScore(),
                trustInfo.trustGrade(),
                totalOrders,
                totalSpent,
                cancelledOrders,
                failedPaymentsLast24h,
                openAlerts,
                riskResponses,
                alertResponses,
                loginResponses,
                eventResponses
        );
    }

    @Override
    @Transactional(readOnly = true)
    public List<TrustScoreResponse> getTrustScores(Pageable pageable) {
        Page<User> users = userRepository.findAll(pageable);
        List<TrustScoreResponse> responses = new ArrayList<>();

        for (User u : users) {
            long totalOrders = orderRepository.countByCustomerId(u.getId());
            long openAlerts = fraudAlertRepository.countByUserIdAndStatus(u.getId(), AlertStatus.OPEN);
            List<FraudRiskScore> riskHistory = fraudRiskScoreRepository.findByUserIdOrderByEvaluatedAtDesc(u.getId(), PageRequest.of(0, 5));
            responses.add(computeTrustScore(u, totalOrders, openAlerts, riskHistory));
        }

        return responses;
    }

    @Override
    @Transactional(readOnly = true)
    public TrustScoreResponse getUserTrustScore(Long userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "User not found: " + userId));

        long totalOrders = orderRepository.countByCustomerId(userId);
        long openAlerts = fraudAlertRepository.countByUserIdAndStatus(userId, AlertStatus.OPEN);
        List<FraudRiskScore> riskHistory = fraudRiskScoreRepository.findByUserIdOrderByEvaluatedAtDesc(userId, PageRequest.of(0, 5));

        return computeTrustScore(user, totalOrders, openAlerts, riskHistory);
    }

    private TrustScoreResponse computeTrustScore(User u, long totalOrders, long openAlerts, List<FraudRiskScore> riskHistory) {
        int trustDeduction = 0;
        for (FraudRiskScore s : riskHistory) {
            if (s.getRiskScore() >= 75) trustDeduction += 25;
            else if (s.getRiskScore() >= 50) trustDeduction += 15;
            else if (s.getRiskScore() >= 30) trustDeduction += 5;
        }
        trustDeduction += (int) (openAlerts * 20);
        if (!u.isEnabled()) {
            trustDeduction += 40;
        }

        int trustScore = Math.max(10, Math.min(100, 100 - trustDeduction));
        String grade = trustScore >= 80 ? "A (High Trust)" : (trustScore >= 60 ? "B (Good)" : (trustScore >= 40 ? "C (Fair)" : "D (Elevated Risk)"));

        return new TrustScoreResponse(
                u.getId(),
                u.getEmail(),
                u.getFullName(),
                u.getRole().name(),
                trustScore,
                grade,
                totalOrders,
                totalOrders,
                openAlerts,
                u.getUpdatedAt() != null ? u.getUpdatedAt() : u.getCreatedAt()
        );
    }

    @Override
    @Transactional(readOnly = true)
    public FraudOverviewResponse getOverview() {
        long totalEvaluations = fraudRiskScoreRepository.count();
        long low = fraudRiskScoreRepository.countByRiskLevel(RiskLevel.LOW);
        long med = fraudRiskScoreRepository.countByRiskLevel(RiskLevel.MEDIUM);
        long high = fraudRiskScoreRepository.countByRiskLevel(RiskLevel.HIGH);
        long crit = fraudRiskScoreRepository.countByRiskLevel(RiskLevel.CRITICAL);

        long open = fraudAlertRepository.countByStatus(AlertStatus.OPEN);
        long investigating = fraudAlertRepository.countByStatus(AlertStatus.INVESTIGATING);
        long resolved = fraudAlertRepository.countByStatus(AlertStatus.RESOLVED);
        long falsePositive = fraudAlertRepository.countByStatus(AlertStatus.FALSE_POSITIVE);

        Double avg = fraudRiskScoreRepository.getAverageRiskScore();
        double avgScore = avg != null ? Math.round(avg * 10.0) / 10.0 : 0.0;

        Map<String, Long> alertDist = new HashMap<>();
        List<Object[]> rows = fraudAlertRepository.countByAlertTypeGrouped();
        for (Object[] row : rows) {
            String type = (String) row[0];
            Long count = (Long) row[1];
            alertDist.put(type, count);
        }

        // Top risk factors frequency aggregation
        Map<String, Long> topRiskFactors = new HashMap<>();
        List<FraudRiskScore> recentScores = fraudRiskScoreRepository.findRecentEvaluations(PageRequest.of(0, 50));
        for (FraudRiskScore s : recentScores) {
            if (s.getRiskFactors() != null && !s.getRiskFactors().isBlank()) {
                try {
                    List<RiskFactor> factors = objectMapper.readValue(s.getRiskFactors(), new TypeReference<List<RiskFactor>>() {});
                    for (RiskFactor rf : factors) {
                        topRiskFactors.merge(rf.title(), 1L, Long::sum);
                    }
                } catch (Exception ignored) {
                }
            }
        }

        long totalAlerts = open + investigating + resolved + falsePositive;
        double resolutionRate = totalAlerts > 0 ? Math.round(((double) resolved / totalAlerts) * 1000.0) / 10.0 : 0.0;
        double fpRate = (resolved + falsePositive) > 0 ? Math.round(((double) falsePositive / (resolved + falsePositive)) * 1000.0) / 10.0 : 0.0;

        // Ground-Truth Adjudication Breakdown
        long unverified = fraudAlertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.UNVERIFIED);
        long confirmedFraud = fraudAlertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.CONFIRMED_FRAUD);
        long legitimate = fraudAlertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.LEGITIMATE_TRANSACTION);
        long fpOutcome = fraudAlertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.FALSE_POSITIVE_ALERT);
        long insufficient = fraudAlertRepository.countByAdjudicationOutcome(FraudAdjudicationOutcome.INSUFFICIENT_EVIDENCE);

        return new FraudOverviewResponse(
                totalEvaluations,
                low,
                med,
                high,
                crit,
                open,
                investigating,
                resolved,
                falsePositive,
                high + crit,
                avgScore,
                resolutionRate,
                fpRate,
                alertDist,
                topRiskFactors,
                unverified,
                confirmedFraud,
                legitimate,
                fpOutcome,
                insufficient
        );
    }

    private void saveExplanationSnapshot(Order order, FraudRiskScore riskScore, int score, RiskLevel level,
                                         List<RiskFactor> factors, FraudFeatures features) {
        try {
            String ref = order.getOrderReference() != null ? order.getOrderReference() : "#" + order.getId();
            String summary;
            if (factors == null || factors.isEmpty()) {
                summary = String.format("Order %s evaluated with %s risk (Score: %d/100, Engine v%s). All transactional, behavioral, and device signals are within normal baseline thresholds.",
                        ref, level, score, ENGINE_VERSION);
            } else {
                List<String> topDrivers = factors.stream()
                        .map(f -> String.format("%s (+%.1f weighted)", f.title(), f.points() * f.weight()))
                        .toList();
                summary = String.format("Order %s flagged with %s risk (Score: %d/100, Engine v%s). Primary drivers: %s.",
                        ref, level, score, ENGINE_VERSION, String.join(", ", topDrivers));
            }

            List<RuleContributionDto> contributions = (factors != null ? factors : Collections.<RiskFactor>emptyList()).stream()
                    .map(f -> new RuleContributionDto(
                            f.code(),
                            f.title(),
                            f.points(),
                            f.weight(),
                            Math.round(f.points() * f.weight() * 100.0) / 100.0,
                            f.severity(),
                            f.evidence()
                    ))
                    .toList();

            Map<String, Object> featureSnapshotMap = new LinkedHashMap<>();
            if (features != null) {
                featureSnapshotMap.put("orderId", features.orderId());
                featureSnapshotMap.put("currentOrderAmount", features.currentOrderAmount());
                featureSnapshotMap.put("totalItemCount", features.totalItemCount());
                featureSnapshotMap.put("maxSingleItemQuantity", features.maxSingleItemQuantity());
                featureSnapshotMap.put("accountAgeHours", features.accountAgeHours());
                featureSnapshotMap.put("totalOrdersCount", features.totalOrdersCount());
                featureSnapshotMap.put("historicalTotalSpend", features.historicalTotalSpend());
                featureSnapshotMap.put("averageOrderValue", features.averageOrderValue());
                featureSnapshotMap.put("amountDeviationRatio", features.amountDeviationRatio());
                featureSnapshotMap.put("amountZScore", features.amountZScore());
                featureSnapshotMap.put("ordersInLast10Minutes", features.ordersInLast10Minutes());
                featureSnapshotMap.put("ordersInLast60Minutes", features.ordersInLast60Minutes());
                featureSnapshotMap.put("ordersInLast24Hours", features.ordersInLast24Hours());
                featureSnapshotMap.put("distinctIpsLast30Days", features.distinctIpsLast30Days());
                featureSnapshotMap.put("distinctIpsLast2Hours", features.distinctIpsLast2Hours());
                featureSnapshotMap.put("failedLoginsLast24Hours", features.failedLoginsLast24Hours());
                featureSnapshotMap.put("paymentFailuresLast15Minutes", features.paymentFailuresLast15Minutes());
                featureSnapshotMap.put("paymentFailuresLast24Hours", features.paymentFailuresLast24Hours());
                featureSnapshotMap.put("lifetimePaymentFailuresCount", features.lifetimePaymentFailuresCount());
                featureSnapshotMap.put("paymentFailureRate", features.paymentFailureRate());
                featureSnapshotMap.put("hasImpossibleTravel", features.hasImpossibleTravel());
            }

            String contributionsJson = objectMapper.writeValueAsString(contributions);
            String featureSnapshotJson = objectMapper.writeValueAsString(featureSnapshotMap);

            FraudRiskExplanation explanation = fraudRiskExplanationRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(order.getId())
                    .orElse(FraudRiskExplanation.builder()
                            .order(order)
                            .build());

            explanation.setRiskScore(riskScore);
            explanation.setScore(score);
            explanation.setRiskLevel(level);
            explanation.setEngineVersion(ENGINE_VERSION);
            explanation.setExplanationSummary(summary);
            explanation.setRuleContributions(contributionsJson);
            explanation.setFeatureSnapshot(featureSnapshotJson);
            fraudRiskExplanationRepository.save(explanation);
        } catch (Exception ex) {
            log.warn("Failed to generate or persist explainability snapshot for order {}: {}", order.getId(), ex.getMessage());
        }
    }

    @Override
    @Transactional(readOnly = true)
    public FraudRiskExplanationResponse getExplanationForOrder(Long orderId) {
        Order order = orderRepository.findById(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Order not found with id: " + orderId));

        Optional<FraudRiskExplanation> explOpt = fraudRiskExplanationRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(orderId);
        if (explOpt.isPresent()) {
            FraudRiskExplanation expl = explOpt.get();
            List<RuleContributionDto> contributions = Collections.emptyList();
            try {
                contributions = objectMapper.readValue(expl.getRuleContributions(), new TypeReference<List<RuleContributionDto>>() {});
            } catch (Exception e) {
                log.warn("Could not parse rule contributions for explanation #{}: {}", expl.getId(), e.getMessage());
            }

            Map<String, Object> featureSnapshot = Collections.emptyMap();
            try {
                featureSnapshot = objectMapper.readValue(expl.getFeatureSnapshot(), new TypeReference<Map<String, Object>>() {});
            } catch (Exception e) {
                log.warn("Could not parse feature snapshot for explanation #{}: {}", expl.getId(), e.getMessage());
            }

            return new FraudRiskExplanationResponse(
                    expl.getId(),
                    order.getId(),
                    order.getOrderReference(),
                    expl.getScore(),
                    expl.getRiskLevel(),
                    expl.getEngineVersion(),
                    expl.getExplanationSummary(),
                    contributions,
                    featureSnapshot,
                    expl.getEvaluatedAt()
            );
        }

        // Fallback for legacy scores without a dedicated explanation row
        FraudRiskScore score = fraudRiskScoreRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(orderId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "No risk score or explanation found for order id: " + orderId));

        List<RuleContributionDto> dynamicContributions = Collections.emptyList();
        try {
            List<RiskFactor> rawFactors = objectMapper.readValue(score.getRiskFactors(), new TypeReference<List<RiskFactor>>() {});
            dynamicContributions = rawFactors.stream()
                    .map(f -> new RuleContributionDto(f.code(), f.title(), f.points(), f.weight(), Math.round(f.points() * f.weight() * 100.0) / 100.0, f.severity(), f.evidence()))
                    .toList();
        } catch (Exception e) {
            log.warn("Failed to parse fallback risk factors for order {}: {}", orderId, e.getMessage());
        }

        String summary = String.format("Order %s evaluated with %s risk (Score: %d/100, Engine v%s).",
                order.getOrderReference() != null ? order.getOrderReference() : "#" + order.getId(),
                score.getRiskLevel(), score.getRiskScore(), score.getEngineVersion());

        return new FraudRiskExplanationResponse(
                null,
                order.getId(),
                order.getOrderReference(),
                score.getRiskScore(),
                score.getRiskLevel(),
                score.getEngineVersion(),
                summary,
                dynamicContributions,
                Collections.emptyMap(),
                score.getEvaluatedAt()
        );
    }
}
