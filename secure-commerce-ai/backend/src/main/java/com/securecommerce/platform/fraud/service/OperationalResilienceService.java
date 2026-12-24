package com.securecommerce.platform.fraud.service;

import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;

import java.util.Map;

/**
 * Sprint 19 — Operational Readiness, Disaster Recovery, Backup Validation & Resilience.
 *
 * <p>All operations are read-only advisory only. No destructive recovery is performed automatically.
 * Recovery marking (e.g. INTERRUPTED) is a metadata annotation, not a rerun trigger.</p>
 */
public interface OperationalResilienceService {

    // ── Phase B: Health & Readiness ──────────────────────────────────────────
    Map<String, Object> getReadinessOverview();

    // ── Phase C: Experiment Interruption & Recovery ──────────────────────────
    Map<String, Object> detectAndMarkStaleExperiments(String adminEmail, String ipAddress);
    Page<Map<String, Object>> getRecoveryRecords(Pageable pageable);

    // ── Phase D: Retry Framework ─────────────────────────────────────────────
    Map<String, Object> getRetryStatistics();

    // ── Phase E: Artifact Integrity ───────────────────────────────────────────
    Map<String, Object> validateArtifactIntegrity(String adminEmail, String ipAddress);
    Page<Map<String, Object>> getArtifactIntegrityHistory(Pageable pageable);

    // ── Phase F: Database Recovery Readiness ─────────────────────────────────
    Map<String, Object> getDatabaseRecoveryReadiness();

    // ── Phase G: Backup Validation ────────────────────────────────────────────
    Map<String, Object> getBackupValidationStatus();
    Map<String, Object> validateBackupMetadata(Map<String, Object> payload, String adminEmail, String ipAddress);

    // ── Phase H: Restore Testing ──────────────────────────────────────────────
    Map<String, Object> getRestoreTestReadiness();

    // ── Phase J: Observability ────────────────────────────────────────────────
    Page<Map<String, Object>> getOperationalTimeline(Pageable pageable);

    // ── Recovery Recommendations ──────────────────────────────────────────────
    Page<Map<String, Object>> getRecoveryRecommendations(Pageable pageable);

    // ── ML Safety Status ─────────────────────────────────────────────────────
    Map<String, Object> getMlSafetyStatus();

    // ── Full Operations Overview (Tab 20 primary feed) ───────────────────────
    Map<String, Object> getOperationsOverview();
}
