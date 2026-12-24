package com.securecommerce.platform.fraud.listener;

import com.securecommerce.platform.fraud.event.OrderPlacedForFraudEvaluationEvent;
import com.securecommerce.platform.fraud.service.FraudEvaluationOutboxService;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.util.concurrent.Executor;
import java.util.concurrent.RejectedExecutionException;

/**
 * Transaction-aware listener for asynchronous fraud evaluation.
 * Guarantees that the customer's order is fully committed before background evaluation commences.
 * Dispatches to the Transactional Fraud Evaluation Outbox.
 * If the background executor is saturated, task rejection is caught cleanly and deferred to the
 * persistent outbox poller worker without ever impacting customer checkout or running synchronously
 * on the checkout thread.
 */
@Slf4j
@Component
public class OrderFraudEventListener {

    private final FraudEvaluationOutboxService outboxService;
    private final Executor fraudEvaluationExecutor;

    public OrderFraudEventListener(
            FraudEvaluationOutboxService outboxService,
            @Qualifier("fraudEvaluationExecutor") Executor fraudEvaluationExecutor
    ) {
        this.outboxService = outboxService;
        this.fraudEvaluationExecutor = fraudEvaluationExecutor;
    }

    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT, fallbackExecution = true)
    public void onOrderPlaced(OrderPlacedForFraudEvaluationEvent event) {
        if (event == null || event.orderId() == null) {
            log.warn("Received empty OrderPlacedForFraudEvaluationEvent, skipping evaluation.");
            return;
        }

        log.debug("Order #{} committed successfully. Dispatching outbox task to fraudEvaluationExecutor.", event.orderId());

        try {
            fraudEvaluationExecutor.execute(() -> {
                try {
                    log.debug("Starting asynchronous fraud outbox evaluation for order #{} (customer #{}) in thread {}",
                            event.orderId(), event.customerId(), Thread.currentThread().getName());
                    outboxService.processOrderOutbox(event.orderId());
                } catch (Exception ex) {
                    // Safe boundary: background failures must never corrupt database or leak unhandled exceptions
                    log.error("Asynchronous fraud evaluation failed in background thread for order #{}: {}",
                            event.orderId(), ex.getMessage(), ex);
                }
            });
        } catch (RejectedExecutionException ree) {
            // Task rejected because queue is full or executor is saturated.
            // Safe guarantee: outbox record is already safely stored in DB and will be processed by FraudOutboxWorker!
            log.warn("FRAUD_EXECUTOR_SATURATED: Immediate execution skipped for order #{}. Outbox will process via background poller worker. Customer checkout was NOT affected. Reason: {}",
                    event.orderId(), ree.getMessage());
        } catch (Exception ex) {
            log.error("Unexpected error submitting order #{} to fraud evaluation executor: {}",
                    event.orderId(), ex.getMessage(), ex);
        }
    }
}
