package com.securecommerce.platform.fraud.listener;

import com.securecommerce.platform.fraud.config.FraudMlInferenceProperties;
import com.securecommerce.platform.fraud.event.FraudRuleEvaluatedEvent;
import com.securecommerce.platform.fraud.service.ShadowEvaluationService;
import com.securecommerce.platform.fraud.service.ShadowMlMetricsTracker;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Dispatches passive shadow ML evaluation AFTER rule evaluation and order are committed.
 * Never blocks checkout, never holds DB locks during HTTP inference, and isolates all failures.
 */
@Slf4j
@Component
public class ShadowEvaluationListener {

    private final FraudMlInferenceProperties properties;
    private final ShadowEvaluationService shadowEvaluationService;
    private final ShadowMlMetricsTracker metricsTracker;
    private final Executor fraudShadowExecutor;

    public ShadowEvaluationListener(
            FraudMlInferenceProperties properties,
            ShadowEvaluationService shadowEvaluationService,
            ShadowMlMetricsTracker metricsTracker,
            @Qualifier("fraudShadowExecutor") Executor fraudShadowExecutor
    ) {
        this.properties = properties;
        this.shadowEvaluationService = shadowEvaluationService;
        this.metricsTracker = metricsTracker;
        this.fraudShadowExecutor = fraudShadowExecutor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onRuleEvaluated(FraudRuleEvaluatedEvent event) {
        if (event == null || event.orderId() == null) {
            return;
        }
        if (!properties.isShadowEnabled() || !properties.isEnabled()) {
            return;
        }

        try {
            fraudShadowExecutor.execute(() -> {
                try {
                    shadowEvaluationService.executeAsyncShadowEvaluation(
                            event.orderId(),
                            event.ruleRiskScore(),
                            event.ruleRiskLevel(),
                            event.features()
                    );
                } catch (Exception ex) {
                    log.warn("Isolated shadow evaluation failed for order #{}: {}",
                            event.orderId(), ex.getMessage());
                }
            });
        } catch (RejectedExecutionException ree) {
            metricsTracker.recordExecutorSaturation();
            log.warn("FRAUD_SHADOW_EXECUTOR_SATURATED: Skipping shadow ML evaluation for order #{}. Checkout and rule engine unaffected.",
                    event.orderId());
        } catch (Exception ex) {
            log.warn("Unexpected error scheduling shadow ML evaluation for order #{}: {}",
                    event.orderId(), ex.getMessage());
        }
    }
}
