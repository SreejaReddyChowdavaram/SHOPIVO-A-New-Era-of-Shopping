package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.entity.FraudEvaluationOutbox;
import com.securecommerce.platform.fraud.entity.FraudOutboxStatus;
import com.securecommerce.platform.fraud.repository.FraudEvaluationOutboxRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
import jakarta.annotation.PreDestroy;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicBoolean;

@Slf4j
@Service
public class FraudEvaluationOutboxServiceImpl implements FraudEvaluationOutboxService {

    private final FraudEvaluationOutboxRepository outboxRepository;
    private final FraudRiskScoreRepository fraudRiskScoreRepository;
    private final FraudDetectionService fraudDetectionService;
    private final Executor fraudEvaluationExecutor;

    @org.springframework.context.annotation.Lazy
    @org.springframework.beans.factory.annotation.Autowired
    private FraudEvaluationOutboxService self;

    private final ScheduledExecutorService heartbeatScheduler = Executors.newSingleThreadScheduledExecutor(r -> {
        Thread t = new Thread(r, "fraud-heartbeat");
        t.setDaemon(true);
        return t;
    });

    @PreDestroy
    public void shutdownHeartbeatScheduler() {
        heartbeatScheduler.shutdownNow();
    }

    public FraudEvaluationOutboxServiceImpl(
            FraudEvaluationOutboxRepository outboxRepository,
            FraudRiskScoreRepository fraudRiskScoreRepository,
            FraudDetectionService fraudDetectionService,
            @Qualifier("fraudEvaluationExecutor") Executor fraudEvaluationExecutor
    ) {
        this.outboxRepository = outboxRepository;
        this.fraudRiskScoreRepository = fraudRiskScoreRepository;
        this.fraudDetectionService = fraudDetectionService;
        this.fraudEvaluationExecutor = fraudEvaluationExecutor;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRED)
    public FraudEvaluationOutbox scheduleEvaluation(Long orderId, Long customerId) {
        if (orderId == null || customerId == null) {
            log.warn("Cannot schedule fraud evaluation outbox for null orderId or customerId");
            return null;
        }

        Optional<FraudEvaluationOutbox> existing = outboxRepository.findByOrderId(orderId);
        if (existing.isPresent()) {
            log.info("Fraud evaluation outbox already exists for order #{}. Skipping duplicate creation.", orderId);
            return existing.get();
        }

        FraudEvaluationOutbox outbox = FraudEvaluationOutbox.builder()
                .orderId(orderId)
                .customerId(customerId)
                .status(FraudOutboxStatus.PENDING)
                .attemptCount(0)
                .maxAttempts(3)
                .nextAttemptAt(Instant.now())
                .idempotencyKey("order-eval-" + orderId)
                .createdAt(Instant.now())
                .build();

        FraudEvaluationOutbox saved = outboxRepository.save(outbox);
        log.debug("Enqueued fraud evaluation outbox record #{} for order #{}", saved.getId(), orderId);
        return saved;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean claimTask(Long outboxId, String workerId, long leaseSeconds) {
        if (outboxId == null) return false;
        Instant now = Instant.now();
        Instant leaseExpiresAt = now.plusSeconds(Math.max(30L, leaseSeconds));
        String effectiveWorkerId = workerId != null ? workerId : "worker-" + UUID.randomUUID().toString().substring(0, 8);

        int updated = outboxRepository.claimTaskAtomically(outboxId, now, leaseExpiresAt, effectiveWorkerId);
        if (updated == 1) {
            log.debug("Successfully claimed outbox record #{} for worker '{}' with lease until {}",
                    outboxId, effectiveWorkerId, leaseExpiresAt);
            return true;
        }
        return false;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean renewLease(Long outboxId, String workerId, long extensionSeconds) {
        if (outboxId == null || workerId == null) return false;
        Instant newLeaseExpiresAt = Instant.now().plusSeconds(Math.max(10L, extensionSeconds));
        int updated = outboxRepository.renewLeaseAtomically(outboxId, workerId, newLeaseExpiresAt);
        if (updated == 1) {
            log.debug("Successfully renewed lease for outbox #{} by worker '{}' until {}", outboxId, workerId, newLeaseExpiresAt);
            return true;
        }
        log.warn("Failed to renew lease for outbox #{}: ownership lost or record not in PROCESSING (worker '{}')", outboxId, workerId);
        return false;
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public boolean completeTask(Long outboxId, String workerId) {
        if (outboxId == null || workerId == null) return false;
        int updated = outboxRepository.completeTaskAtomically(outboxId, workerId, Instant.now());
        return updated == 1;
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void executeClaimedEvaluation(Long outboxId) {
        if (outboxId == null) return;
        FraudEvaluationOutbox outbox = outboxRepository.findById(outboxId).orElse(null);
        if (outbox == null || outbox.getStatus() == FraudOutboxStatus.COMPLETED) return;

        String workerId = outbox.getClaimedBy();
        if (workerId == null || outbox.getStatus() == FraudOutboxStatus.PENDING) {
            workerId = "recovery-" + UUID.randomUUID().toString().substring(0, 8);
            boolean claimed = (self != null ? self : this).claimTask(outboxId, workerId, 300L);
            if (!claimed) return;
        }

        try {
            (self != null ? self : this).executeClaimedEvaluation(outboxId, workerId);
        } catch (Exception ex) {
            (self != null ? self : this).handleEvaluationFailure(outboxId, workerId, ex);
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void executeClaimedEvaluation(Long outboxId, String workerId) {
        if (outboxId == null) return;

        FraudEvaluationOutbox outbox = outboxRepository.findById(outboxId).orElse(null);
        if (outbox == null) {
            log.warn("Outbox record #{} not found for execution", outboxId);
            return;
        }

        // Idempotency: skip if already completed
        if (outbox.getStatus() == FraudOutboxStatus.COMPLETED) {
            log.debug("Outbox record #{} for order #{} is already COMPLETED. Skipping duplicate execution.",
                    outboxId, outbox.getOrderId());
            return;
        }

        // Strict ownership check: Must be in PROCESSING status
        if (outbox.getStatus() != FraudOutboxStatus.PROCESSING) {
            log.warn("Outbox record #{} cannot be completed: not in PROCESSING status (current: {})", outboxId, outbox.getStatus());
            throw new IllegalStateException("Record #" + outboxId + " is not in PROCESSING status (status: " + outbox.getStatus() + ")");
        }

        // Strict ownership check: Must be owned by workerId
        if (workerId == null || outbox.getClaimedBy() == null || !workerId.equals(outbox.getClaimedBy())) {
            log.error("Worker '{}' attempted to execute outbox #{} which is claimed by '{}'. Aborting with rollback.",
                    workerId, outboxId, outbox.getClaimedBy());
            throw new IllegalStateException("Lease ownership lost: Worker '" + workerId + "' attempted to execute outbox #" + outboxId + " which is claimed by '" + outbox.getClaimedBy() + "'");
        }

        String effectiveWorkerId = workerId;

        // 1. Setup automatic periodic lease renewal heartbeat
        AtomicBoolean ownershipLost = new AtomicBoolean(false);
        ScheduledFuture<?> renewalFuture = null;
        try {
            renewalFuture = heartbeatScheduler.scheduleAtFixedRate(() -> {
                try {
                    boolean renewed = (self != null ? self : this).renewLease(outboxId, effectiveWorkerId, 300L);
                    if (!renewed) {
                        ownershipLost.set(true);
                        log.warn("Automatic heartbeat failed: Worker '{}' lost lease for outbox #{}", effectiveWorkerId, outboxId);
                    }
                } catch (Exception e) {
                    log.warn("Heartbeat renewal error for outbox #{}: {}", outboxId, e.getMessage());
                }
            }, 30, 30, TimeUnit.SECONDS);

            log.debug("Executing fraud evaluation for outbox record #{} (order #{}, attempt {}/{}, worker '{}')",
                    outbox.getId(), outbox.getOrderId(), outbox.getAttemptCount(), outbox.getMaxAttempts(), effectiveWorkerId);

            if (outbox.getOrderId() == null || outbox.getOrderId() < 0) {
                throw new IllegalArgumentException("Invalid order ID in outbox record: " + outbox.getOrderId());
            }

            // 2. Run fraud evaluation (persists FraudRiskScore and FraudAlert within this same transaction)
            fraudDetectionService.evaluateOrderById(outbox.getOrderId(), outbox.getCustomerId());

            // Check if worker lost ownership during evaluation
            if (ownershipLost.get()) {
                throw new IllegalStateException("Lease ownership lost during evaluation for outbox record #" + outbox.getId() + " by worker '" + effectiveWorkerId + "'");
            }

            // 3. Verify risk score was persisted before completing outbox
            boolean scorePersisted = fraudRiskScoreRepository.findFirstByOrderIdOrderByEvaluatedAtDesc(outbox.getOrderId()).isPresent();
            if (!scorePersisted) {
                throw new IllegalStateException("Evaluation failed to persist FraudRiskScore for order #" + outbox.getOrderId());
            }

            // 4. Complete atomically with STRICT worker ownership verification (no fallback to PENDING)
            int completed = outboxRepository.completeTaskAtomically(outbox.getId(), effectiveWorkerId, Instant.now());
            if (completed == 0) {
                log.error("Worker '{}' lost lease ownership of outbox record #{} (order #{}). Rolling back evaluation transaction.",
                        effectiveWorkerId, outbox.getId(), outbox.getOrderId());
                throw new IllegalStateException("Lease ownership lost for outbox record #" + outbox.getId() + " by worker '" + effectiveWorkerId + "'");
            }

            log.info("Fraud evaluation outbox record #{} for order #{} COMPLETED successfully by worker '{}' on attempt {}.",
                    outbox.getId(), outbox.getOrderId(), effectiveWorkerId, outbox.getAttemptCount());

        } finally {
            if (renewalFuture != null) {
                renewalFuture.cancel(false);
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void handleEvaluationFailure(Long outboxId, String workerId, Exception ex) {
        if (outboxId == null) return;
        if (ex != null && ex.getMessage() != null && ex.getMessage().contains("Lease ownership lost")) {
            log.warn("Outbox record #{} evaluation aborted due to lost ownership. Record will be handled by the new owner.", outboxId);
            return;
        }

        FraudEvaluationOutbox outbox = outboxRepository.findById(outboxId).orElse(null);
        if (outbox == null || outbox.getStatus() == FraudOutboxStatus.COMPLETED) {
            return;
        }

        String effectiveWorkerId = workerId != null ? workerId : (outbox.getClaimedBy() != null ? outbox.getClaimedBy() : "worker-direct");
        String errorMsg = ex != null && ex.getMessage() != null ? ex.getMessage() : (ex != null ? ex.getClass().getSimpleName() : "Unknown error");

        if (outbox.getAttemptCount() >= outbox.getMaxAttempts()) {
            outboxRepository.recordFailureAtomically(outbox.getId(), effectiveWorkerId, errorMsg);
            log.error("Outbox record #{} for order #{} permanently FAILED after reaching maximum attempts ({})",
                    outbox.getId(), outbox.getOrderId(), outbox.getMaxAttempts());
        } else {
            long backoffSeconds = (long) Math.pow(2, outbox.getAttemptCount()) * 5L; // 10s, 20s
            Instant nextAttemptAt = Instant.now().plusSeconds(backoffSeconds);
            outboxRepository.recordRetryAtomically(outbox.getId(), effectiveWorkerId, errorMsg, nextAttemptAt);
            log.info("Scheduled retry for outbox record #{} (order #{}) in {} seconds (nextAttemptAt: {})",
                    outbox.getId(), outbox.getOrderId(), backoffSeconds, nextAttemptAt);
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void processOutboxRecord(Long outboxId) {
        if (outboxId == null) return;
        String workerId = "direct-" + Thread.currentThread().getName();
        boolean claimed = (self != null ? self : this).claimTask(outboxId, workerId, 300L);
        if (claimed) {
            try {
                (self != null ? self : this).executeClaimedEvaluation(outboxId, workerId);
            } catch (Exception ex) {
                (self != null ? self : this).handleEvaluationFailure(outboxId, workerId, ex);
            }
        } else {
            // Already claimed or completed by another worker
            FraudEvaluationOutbox current = outboxRepository.findById(outboxId).orElse(null);
            if (current != null && current.getStatus() == FraudOutboxStatus.COMPLETED) {
                log.debug("Outbox record #{} is already COMPLETED. Skipping duplicate process call.", outboxId);
            } else {
                log.debug("Outbox record #{} could not be claimed (currently locked or leased). Skipping.", outboxId);
            }
        }
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public void processOrderOutbox(Long orderId) {
        if (orderId == null) return;
        outboxRepository.findByOrderId(orderId).ifPresent(outbox -> processOutboxRecord(outbox.getId()));
    }

    @Override
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public int claimAndDispatchBatch(int maxBatchSize, String workerId, long leaseSeconds) {
        List<Long> candidateIds = outboxRepository.findCandidateTaskIds(
                Instant.now(), PageRequest.of(0, Math.max(1, maxBatchSize))
        );

        if (candidateIds.isEmpty()) {
            return 0;
        }

        int claimedCount = 0;
        for (Long taskId : candidateIds) {
            boolean claimed = (self != null ? self : this).claimTask(taskId, workerId, leaseSeconds);
            if (claimed) {
                claimedCount++;
                try {
                    fraudEvaluationExecutor.execute(() -> {
                        try {
                            (self != null ? self : this).executeClaimedEvaluation(taskId, workerId);
                        } catch (Exception e) {
                            (self != null ? self : this).handleEvaluationFailure(taskId, workerId, e);
                        }
                    });
                } catch (RejectedExecutionException ree) {
                    log.warn("Task #{} claimed by worker '{}' but executor saturated. Lease will expire and allow recovery.", taskId, workerId);
                    // Do not increment further if queue is full
                    break;
                } catch (Exception ex) {
                    log.error("Failed to submit claimed task #{} to executor: {}", taskId, ex.getMessage(), ex);
                }
            }
        }

        return claimedCount;
    }

    @Override
    public int processPendingOutboxBatch(int maxBatchSize) {
        String workerId = "poller-" + UUID.randomUUID().toString().substring(0, 8);
        return claimAndDispatchBatch(maxBatchSize, workerId, 300L);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FraudEvaluationOutbox> getOutboxByOrderId(Long orderId) {
        if (orderId == null) return Optional.empty();
        return outboxRepository.findByOrderId(orderId);
    }

    @Override
    @Transactional(readOnly = true)
    public Optional<FraudEvaluationOutbox> getOutboxById(Long outboxId) {
        if (outboxId == null) return Optional.empty();
        return outboxRepository.findById(outboxId);
    }
}
