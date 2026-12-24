package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.entity.FraudEvaluationOutbox;

import java.util.Optional;

public interface FraudEvaluationOutboxService {

    /**
     * Schedules a fraud evaluation by persisting a record in the transactional outbox.
     * Must be called within the same database transaction as order placement.
     */
    FraudEvaluationOutbox scheduleEvaluation(Long orderId, Long customerId);

    /**
     * Atomically claims an outbox task using distributed row-level locking.
     * Transitions status from PENDING (or expired PROCESSING) to PROCESSING and sets lease expiration.
     * The claim transaction commits before evaluation starts.
     *
     * @return true if this worker successfully claimed the record; false if another worker claimed it
     */
    boolean claimTask(Long outboxId, String workerId, long leaseSeconds);

    /**
     * Executes fraud evaluation for an already-claimed outbox record in an isolated transaction.
     * Sets COMPLETED on success, or schedules backoff retry / marks FAILED on error.
     */
    void executeClaimedEvaluation(Long outboxId);

    /**
     * Executes fraud evaluation for an already-claimed outbox record with explicit worker identity verification.
     * Guarantees that stale workers losing ownership cannot mark records COMPLETED or clobber newer results.
     */
    void executeClaimedEvaluation(Long outboxId, String workerId);

    /**
     * Handles recording of evaluation retry or failure in an isolated transaction.
     */
    void handleEvaluationFailure(Long outboxId, String workerId, Exception ex);

    /**
     * Atomically extends lease expiration for an actively claimed record if and only if
     * the caller still holds valid ownership (claimedBy matches workerId).
     *
     * @param outboxId Outbox record ID
     * @param workerId Worker identity asserting ownership
     * @param extensionSeconds Additional lease seconds from now
     * @return true if renewed successfully; false if ownership was lost (reclaimed or completed)
     */
    boolean renewLease(Long outboxId, String workerId, long extensionSeconds);

    /**
     * Atomically completes an outbox evaluation if and only if the caller still holds ownership.
     *
     * @param outboxId Outbox record ID
     * @param workerId Worker identity asserting ownership
     * @return true if successfully completed; false if ownership was lost
     */
    boolean completeTask(Long outboxId, String workerId);

    /**
     * Atomically claims and dispatches a batch of eligible outbox records across distributed workers.
     *
     * @param maxBatchSize Maximum records to claim
     * @param workerId Unique identifier of claiming worker instance
     * @param leaseSeconds Lease expiration duration in seconds
     * @return Number of successfully claimed records
     */
    int claimAndDispatchBatch(int maxBatchSize, String workerId, long leaseSeconds);

    /**
     * Executes fraud evaluation for a specific outbox record in an isolated transaction.
     * Updates status to PROCESSING, invokes FraudDetectionService, and marks COMPLETED or
     * calculates retry backoff on failure.
     */
    void processOutboxRecord(Long outboxId);

    /**
     * Convenience method to process an outbox entry identified by orderId.
     */
    void processOrderOutbox(Long orderId);

    /**
     * Scans for eligible pending/stuck outbox records and submits them for processing.
     * Used by background worker and post-restart recovery.
     *
     * @param maxBatchSize Maximum records to fetch per batch
     * @return Number of records submitted
     */
    int processPendingOutboxBatch(int maxBatchSize);

    /**
     * Retrieves outbox state for an order.
     */
    Optional<FraudEvaluationOutbox> getOutboxByOrderId(Long orderId);

    /**
     * Retrieves outbox state by its primary key.
     */
    Optional<FraudEvaluationOutbox> getOutboxById(Long outboxId);
}
