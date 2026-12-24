package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.event.entity.UserLoginEvent;
import com.securecommerce.platform.event.repository.UserLoginEventRepository;
import com.securecommerce.platform.fraud.entity.FraudAlert;
import com.securecommerce.platform.fraud.entity.FraudRiskExplanation;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskExplanationRepository;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderItem;
import com.securecommerce.platform.payment.entity.Payment;
import com.securecommerce.platform.payment.repository.PaymentRepository;
import com.securecommerce.platform.user.entity.User;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.PageRequest;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;

/**
 * Read-only projection service that builds structured, provenance-tagged fraud
 * evidence graphs directly from live application records (FraudAlert, FraudRiskExplanation,
 * Order, Payment, and UserLoginEvent) without mutating or mixing with SYNTHETIC_DEMO data.
 */
@Service
@RequiredArgsConstructor
public class LiveFraudEvidenceProjectionService {

    public static final String DATA_SOURCE_LIVE = "LIVE_APPLICATION_EVIDENCE";
    public static final String PROVENANCE_OBSERVED = "OBSERVED_APPLICATION_EVENT";
    public static final String PROVENANCE_INFERRED = "INFERRED_RULE_SIGNAL";

    private static final String DISCLAIMER =
            "Read-only projection from live application fraud alerts, orders, payments, and login events. " +
            "Observed events and inferred rule signals are advisory investigation aids only and never trigger automatic blocking.";

    private final FraudAlertRepository fraudAlertRepository;
    private final FraudRiskExplanationRepository explanationRepository;
    private final PaymentRepository paymentRepository;
    private final UserLoginEventRepository userLoginEventRepository;

    public record EvidenceNode(
            String id,
            String type,
            String label,
            String provenance,
            Map<String, Object> metadata
    ) {}

    public record EvidenceEdge(
            String id,
            String source,
            String target,
            String relationshipType,
            String provenance,
            Instant timestamp,
            String evidenceSummary
    ) {}

    public record AlertEvidenceSummary(
            Long alertId,
            Long orderId,
            String orderReference,
            Long customerId,
            Long primarySellerId,
            String alertType,
            String severity,
            String status,
            String adjudicationOutcome,
            Integer riskScore,
            String explanationSummary,
            List<String> observedSignals,
            List<String> inferredSignals,
            Instant createdAt
    ) {}

    public record LiveFraudEvidenceProjectionResponse(
            String dataSource,
            String disclaimer,
            int alertCount,
            int nodeCount,
            int edgeCount,
            List<EvidenceNode> nodes,
            List<EvidenceEdge> edges,
            List<AlertEvidenceSummary> alerts,
            Instant generatedAt
    ) {}

    @Transactional(readOnly = true)
    public LiveFraudEvidenceProjectionResponse projectRecentEvidence(Integer limit) {
        int capped = limit == null ? 25 : Math.max(1, Math.min(limit, 100));
        List<FraudAlert> alerts = fraudAlertRepository.findFiltered(null, null, PageRequest.of(0, capped)).getContent();
        return buildProjection(alerts);
    }

    @Transactional(readOnly = true)
    public LiveFraudEvidenceProjectionResponse projectAlertEvidence(Long alertId) {
        if (alertId == null || alertId <= 0) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid alertId");
        }
        FraudAlert alert = fraudAlertRepository.findWithDetailsById(alertId);
        if (alert == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Fraud alert not found: " + alertId);
        }
        return buildProjection(List.of(alert));
    }

    private LiveFraudEvidenceProjectionResponse buildProjection(List<FraudAlert> alerts) {
        Map<String, EvidenceNode> nodeMap = new LinkedHashMap<>();
        List<EvidenceEdge> edges = new ArrayList<>();
        List<AlertEvidenceSummary> alertSummaries = new ArrayList<>();
        int edgeSeq = 0;

        for (FraudAlert alert : alerts) {
            User customer = alert.getUser();
            Order order = alert.getOrder();
            List<String> observedSignals = new ArrayList<>();
            List<String> inferredSignals = new ArrayList<>();

            String userNodeId = null;
            if (customer != null) {
                userNodeId = "USER-" + customer.getId();
                nodeMap.putIfAbsent(userNodeId, new EvidenceNode(
                        userNodeId, "user", "Customer #" + customer.getId() + " (" + maskEmail(customer.getEmail()) + ")",
                        PROVENANCE_OBSERVED,
                        Map.of("role", customer.getRole().name(), "accountCreatedAt", String.valueOf(customer.getCreatedAt()))
                ));
            }

            Long primarySellerId = null;
            String orderNodeId = null;
            Integer riskScore = null;
            String explanationSummary = alert.getDescription();

            if (order != null) {
                orderNodeId = "ORDER-" + order.getId();
                nodeMap.putIfAbsent(orderNodeId, new EvidenceNode(
                        orderNodeId, "order", order.getOrderReference() != null ? order.getOrderReference() : orderNodeId,
                        PROVENANCE_OBSERVED,
                        Map.of("status", order.getStatus().name(), "totalAmount", String.valueOf(order.getTotalAmount()))
                ));
                observedSignals.add("Order " + order.getOrderReference() + " (status=" + order.getStatus() + ", amount=" + order.getTotalAmount() + ")");

                if (userNodeId != null) {
                    edges.add(new EvidenceEdge(
                            "EV-E-" + (++edgeSeq), userNodeId, orderNodeId, "placed",
                            PROVENANCE_OBSERVED, order.getCreatedAt(), "Customer placed order"
                    ));
                }

                if (order.getItems() != null && !order.getItems().isEmpty()) {
                    OrderItem firstItem = order.getItems().get(0);
                    User seller = firstItem.getSeller();
                    if (seller != null) {
                        primarySellerId = seller.getId();
                        String sellerNodeId = "SELLER-" + seller.getId();
                        nodeMap.putIfAbsent(sellerNodeId, new EvidenceNode(
                                sellerNodeId, "seller", "Seller #" + seller.getId() + " (" + maskEmail(seller.getEmail()) + ")",
                                PROVENANCE_OBSERVED,
                                Map.of("role", seller.getRole().name())
                        ));
                        edges.add(new EvidenceEdge(
                                "EV-E-" + (++edgeSeq), sellerNodeId, orderNodeId, "owns",
                                PROVENANCE_OBSERVED, order.getCreatedAt(), "Seller fulfilled/owned order item"
                        ));
                    }
                }

                List<Payment> payments = paymentRepository.findAllByOrderIdOrderByCreatedAtDesc(order.getId());
                for (Payment p : payments) {
                    String payNodeId = "PAYMENT-" + p.getId();
                    nodeMap.putIfAbsent(payNodeId, new EvidenceNode(
                            payNodeId, "payment", "Payment #" + p.getId() + " (" + p.getPaymentMethod() + "/" + p.getPaymentStatus() + ")",
                            PROVENANCE_OBSERVED,
                            Map.of("method", p.getPaymentMethod().name(), "status", p.getPaymentStatus().name())
                    ));
                    edges.add(new EvidenceEdge(
                            "EV-E-" + (++edgeSeq), orderNodeId, payNodeId, "paid_by",
                            PROVENANCE_OBSERVED, p.getCreatedAt(), "Payment attempt status=" + p.getPaymentStatus()
                    ));
                    observedSignals.add("Payment #" + p.getId() + " (" + p.getPaymentMethod() + " " + p.getPaymentStatus() + ")");
                }

                Optional<FraudRiskExplanation> expOpt = explanationRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(order.getId());
                if (expOpt.isPresent()) {
                    FraudRiskExplanation exp = expOpt.get();
                    riskScore = exp.getScore();
                    explanationSummary = exp.getExplanationSummary();
                    inferredSignals.add("Engine v" + exp.getEngineVersion() + " score=" + exp.getScore() + " (" + exp.getRiskLevel() + ")");
                }
            }

            if (customer != null && customer.getEmail() != null) {
                List<UserLoginEvent> logins = userLoginEventRepository.findTop10ByUserEmailIgnoreCaseOrderByLoginTimestampDesc(customer.getEmail());
                Set<String> seenIps = new HashSet<>();
                Set<String> seenDevices = new HashSet<>();
                for (UserLoginEvent evt : logins) {
                    if (evt.getIpAddress() != null && !evt.getIpAddress().isBlank() && seenIps.add(evt.getIpAddress())) {
                        String ipNodeId = "IP-" + evt.getIpAddress();
                        nodeMap.putIfAbsent(ipNodeId, new EvidenceNode(
                                ipNodeId, "ip", evt.getIpAddress(), PROVENANCE_OBSERVED,
                                Map.of("country", evt.getCountry() != null ? evt.getCountry() : "UNKNOWN")
                        ));
                        edges.add(new EvidenceEdge(
                                "EV-E-" + (++edgeSeq), userNodeId, ipNodeId, "uses_ip",
                                PROVENANCE_OBSERVED, evt.getLoginTimestamp(), "Login result=" + evt.getLoginResult()
                        ));
                        observedSignals.add("Login IP " + evt.getIpAddress() + " (" + evt.getLoginResult() + ")");
                    }
                    if (evt.getDeviceType() != null && evt.getOperatingSystem() != null && evt.getBrowser() != null) {
                        String devSig = evt.getDeviceType() + ":" + evt.getOperatingSystem() + ":" + evt.getBrowser();
                        if (seenDevices.add(devSig)) {
                            String devNodeId = "DEVICE-" + devSig;
                            nodeMap.putIfAbsent(devNodeId, new EvidenceNode(
                                    devNodeId, "device", devSig, PROVENANCE_OBSERVED,
                                    Map.of("coarseUserAgent", true)
                            ));
                            edges.add(new EvidenceEdge(
                                    "EV-E-" + (++edgeSeq), userNodeId, devNodeId, "uses_device",
                                    PROVENANCE_OBSERVED, evt.getLoginTimestamp(), "Observed client device/browser class"
                            ));
                        }
                    }
                }
            }

            String alertNodeId = "ALERT-" + alert.getId();
            nodeMap.putIfAbsent(alertNodeId, new EvidenceNode(
                    alertNodeId, "alert", "Alert #" + alert.getId() + " (" + alert.getAlertType() + ")",
                    PROVENANCE_INFERRED,
                    Map.of("severity", alert.getSeverity().name(), "status", alert.getStatus().name())
            ));
            if (orderNodeId != null) {
                edges.add(new EvidenceEdge(
                        "EV-E-" + (++edgeSeq), orderNodeId, alertNodeId, "flagged_by",
                        PROVENANCE_INFERRED, alert.getCreatedAt(), alert.getAlertType() + " (" + alert.getSeverity() + ")"
                ));
            }
            inferredSignals.add("Alert #" + alert.getId() + ": " + alert.getAlertType() + " [" + alert.getSeverity() + "]");

            alertSummaries.add(new AlertEvidenceSummary(
                    alert.getId(),
                    order != null ? order.getId() : null,
                    order != null ? order.getOrderReference() : null,
                    customer != null ? customer.getId() : null,
                    primarySellerId,
                    alert.getAlertType(),
                    alert.getSeverity().name(),
                    alert.getStatus().name(),
                    alert.getAdjudicationOutcome().name(),
                    riskScore,
                    explanationSummary,
                    observedSignals,
                    inferredSignals,
                    alert.getCreatedAt()
            ));
        }

        return new LiveFraudEvidenceProjectionResponse(
                DATA_SOURCE_LIVE,
                DISCLAIMER,
                alertSummaries.size(),
                nodeMap.size(),
                edges.size(),
                new ArrayList<>(nodeMap.values()),
                edges,
                alertSummaries,
                Instant.now()
        );
    }

    private String maskEmail(String email) {
        if (email == null || !email.contains("@")) return "***";
        int at = email.indexOf('@');
        if (at <= 1) return "***" + email.substring(at);
        return email.charAt(0) + "***" + email.substring(at);
    }
}
