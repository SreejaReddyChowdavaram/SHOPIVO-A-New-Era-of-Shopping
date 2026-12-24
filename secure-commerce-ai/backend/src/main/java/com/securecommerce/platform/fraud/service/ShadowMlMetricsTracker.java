package com.securecommerce.platform.fraud.service;

import org.springframework.stereotype.Component;

import java.util.Map;
import java.util.concurrent.atomic.AtomicLong;

/**
 * Bounded, in-memory operational metrics for shadow-mode ML inference.
 * Note: Counters are per-JVM instance and reset on restart.
 */
@Component
public class ShadowMlMetricsTracker {

    private final AtomicLong mlInferenceRequests = new AtomicLong(0);
    private final AtomicLong successfulPredictions = new AtomicLong(0);
    private final AtomicLong failedPredictions = new AtomicLong(0);
    private final AtomicLong timeoutCount = new AtomicLong(0);
    private final AtomicLong invalidResponses = new AtomicLong(0);
    private final AtomicLong schemaMismatches = new AtomicLong(0);
    private final AtomicLong executorSaturatedCount = new AtomicLong(0);
    private final AtomicLong shadowRecordFailures = new AtomicLong(0);

    public void recordRequest() {
        mlInferenceRequests.incrementAndGet();
    }

    public void recordSuccess() {
        successfulPredictions.incrementAndGet();
    }

    public void recordFailure() {
        failedPredictions.incrementAndGet();
    }

    public void recordTimeout() {
        timeoutCount.incrementAndGet();
        failedPredictions.incrementAndGet();
    }

    public void recordInvalidResponse() {
        invalidResponses.incrementAndGet();
        failedPredictions.incrementAndGet();
    }

    public void recordSchemaMismatch() {
        schemaMismatches.incrementAndGet();
        failedPredictions.incrementAndGet();
    }

    public void recordExecutorSaturation() {
        executorSaturatedCount.incrementAndGet();
    }

    public void recordShadowRecordFailure() {
        shadowRecordFailures.incrementAndGet();
    }

    public Map<String, Long> snapshot() {
        return Map.of(
                "mlInferenceRequests", mlInferenceRequests.get(),
                "successfulPredictions", successfulPredictions.get(),
                "failedPredictions", failedPredictions.get(),
                "timeoutCount", timeoutCount.get(),
                "invalidResponses", invalidResponses.get(),
                "schemaMismatches", schemaMismatches.get(),
                "executorSaturatedCount", executorSaturatedCount.get(),
                "shadowRecordFailures", shadowRecordFailures.get()
        );
    }
}
