package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.*;
import com.securecommerce.platform.fraud.entity.AlertSeverity;
import com.securecommerce.platform.fraud.entity.AlertStatus;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.user.entity.User;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.time.Instant;
import java.util.List;

public interface FraudDetectionService {

    /**
     * Evaluates order risk in non-blocking Monitoring & Review mode.
     * Guaranteed never to throw or interrupt customer checkout.
     */
    FraudEvaluationResult evaluateOrder(Order order, User customer);

    /**
     * Evaluates order risk asynchronously in its own clean persistence context using entity IDs.
     * Avoids passing detached or open JPA sessions across threads.
     */
    FraudEvaluationResult evaluateOrderById(Long orderId, Long customerId);

    Page<FraudAlertResponse> getAlerts(AlertStatus status, AlertSeverity severity, Pageable pageable);

    Page<FraudAlertResponse> getAlertsAdvanced(AlertStatus status, AlertSeverity severity, Instant startDate, Instant endDate, Pageable pageable);

    FraudAlertResponse getAlertById(Long alertId);

    FraudAlertResponse resolveAlert(Long alertId, FraudResolveAlertRequest request, User admin);

    FraudAlertResponse adjudicateAlert(Long alertId, FraudAdjudicateRequest request, User admin);

    FraudRiskScoreResponse getRiskScoreForOrder(Long orderId);

    FraudInvestigationResponse getInvestigationProfile(Long userId);

    List<TrustScoreResponse> getTrustScores(Pageable pageable);

    TrustScoreResponse getUserTrustScore(Long userId);

    FraudOverviewResponse getOverview();

    FraudRiskExplanationResponse getExplanationForOrder(Long orderId);
}
