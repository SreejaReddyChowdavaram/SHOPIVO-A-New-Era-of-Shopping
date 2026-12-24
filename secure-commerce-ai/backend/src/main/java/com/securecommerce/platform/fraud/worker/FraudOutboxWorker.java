package com.securecommerce.platform.fraud.worker;

import com.securecommerce.platform.fraud.service.FraudEvaluationOutboxService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.context.event.ApplicationReadyEvent;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * Dedicated background worker for asynchronous fraud evaluation outbox processing.
 *
 * Guarantees:
 * 1. Post-restart recovery: picks up all pending or interrupted evaluations on startup.
 * 2. Continuous polling: processes outbox records on a periodic schedule.
 * 3. Bounded concurrency: dispatches tasks through the bounded fraudEvaluationExecutor.
 * 4. Zero checkout impact: runs strictly in background threads, completely detached from customer checkout.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FraudOutboxWorker {

    private final FraudEvaluationOutboxService outboxService;

    @Value("${shopivo.fraud.outbox.batch-size:25}")
    private int batchSize = 25;

    @Value("${shopivo.fraud.outbox.enabled:true}")
    private boolean outboxEnabled = true;

    /**
     * Immediate recovery on application startup.
     */
    @EventListener(ApplicationReadyEvent.class)
    public void onApplicationReady() {
        if (!outboxEnabled) {
            log.info("FraudOutboxWorker is disabled by configuration.");
            return;
        }
        log.info("FraudOutboxWorker started: initiating post-restart recovery scan for pending fraud evaluations.");
        try {
            int recovered = outboxService.processPendingOutboxBatch(batchSize);
            if (recovered > 0) {
                log.info("Recovered and submitted {} pending fraud evaluation outbox task(s) on application startup.", recovered);
            }
        } catch (Exception ex) {
            log.error("Error during startup recovery scan in FraudOutboxWorker: {}", ex.getMessage(), ex);
        }
    }

    /**
     * Periodic poller for pending or retryable outbox records.
     */
    @Scheduled(fixedDelayString = "${shopivo.fraud.outbox.poll-interval-ms:3000}", initialDelay = 5000)
    public void pollAndProcessPendingOutbox() {
        if (!outboxEnabled) return;

        try {
            int processed = outboxService.processPendingOutboxBatch(batchSize);
            if (processed > 0) {
                log.debug("FraudOutboxWorker poller dispatched {} outbox tasks to executor.", processed);
            }
        } catch (Exception ex) {
            log.error("Error in FraudOutboxWorker polling cycle: {}", ex.getMessage(), ex);
        }
    }
}
