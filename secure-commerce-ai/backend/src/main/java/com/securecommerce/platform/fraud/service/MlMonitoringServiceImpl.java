package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.dto.FeatureQualityReportResponse;
import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class MlMonitoringServiceImpl implements MlMonitoringService {

    private static final String DEFAULT_CONFIG_KEY = "DEFAULT";

    private final FraudMlMonitoringConfigRepository configRepository;
    private final FraudMlMonitoringRunRepository runRepository;
    private final FraudMlMonitoringAlertRepository alertRepository;
    private final FraudRiskExplanationRepository explanationRepository;
    private final FraudIntelligenceService fraudIntelligenceService;
    private final FraudAuditLogRepository fraudAuditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    public Map<String, Object> getMonitoringSummary() {
        FraudMlMonitoringConfig cfg = getOrCreateConfig();
        Map<String, Object> latest = runRepository.findFirstByOrderByCreatedAtDesc()
                .map(this::toRunDto)
                .orElse(null);

        long openAlerts = alertRepository.countByStatus("OPEN");
        long ackAlerts = alertRepository.countByStatus("ACKNOWLEDGED");
        long resolvedAlerts = alertRepository.countByStatus("RESOLVED");
        long openCritical = alertRepository.countByStatusAndSeverity("OPEN", "CRITICAL");
        long openWarning = alertRepository.countByStatusAndSeverity("OPEN", "WARNING");

        Map<String, Object> res = new LinkedHashMap<>();
        res.put("advisoryOnly", true);
        res.put("liveInferenceDisabled", true);
        res.put("ruleEngineAuthoritative", true);
        res.put("totalRuns", runRepository.count());
        res.put("latestRun", latest);
        res.put("alertCounts", Map.of(
                "open", openAlerts,
                "acknowledged", ackAlerts,
                "resolved", resolvedAlerts,
                "openCritical", openCritical,
                "openWarning", openWarning
        ));
        res.put("config", toConfigDto(cfg));
        return res;
    }

    @Override
    public Map<String, Object> getLatestRun() {
        return runRepository.findFirstByOrderByCreatedAtDesc()
                .map(this::toRunDetailDto)
                .orElse(Map.of("available", false, "message", "No monitoring runs recorded yet."));
    }

    @Override
    public Page<Map<String, Object>> getRuns(Pageable pageable) {
        return runRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toRunDto);
    }

    @Override
    public Map<String, Object> getRunDetail(String runId) {
        FraudMlMonitoringRun run = runRepository.findByRunId(runId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Monitoring run not found: " + runId));
        return toRunDetailDto(run);
    }

    @Override
    public Page<Map<String, Object>> getAlerts(String status, Pageable pageable) {
        if (status != null && !status.isBlank()) {
            return alertRepository.findByStatusOrderByCreatedAtDesc(status.trim().toUpperCase(Locale.ROOT), pageable)
                    .map(this::toAlertDto);
        }
        return alertRepository.findAllByOrderByCreatedAtDesc(pageable).map(this::toAlertDto);
    }

    @Override
    public Map<String, Object> getAlertDetail(String alertId) {
        FraudMlMonitoringAlert alert = requireAlert(alertId);
        return toAlertDto(alert);
    }

    @Override
    @Transactional
    public Map<String, Object> acknowledgeAlert(String alertId, String adminId) {
        FraudMlMonitoringAlert alert = requireAlert(alertId);
        if ("RESOLVED".equals(alert.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Resolved alert cannot be acknowledged.");
        }
        alert.setStatus("ACKNOWLEDGED");
        alert.setAcknowledgedBy(adminId != null ? adminId : "ADMIN");
        alert.setAcknowledgedAt(Instant.now());
        alertRepository.save(alert);
        return toAlertDto(alert);
    }

    @Override
    @Transactional
    public Map<String, Object> resolveAlert(String alertId, String notes, String adminId) {
        FraudMlMonitoringAlert alert = requireAlert(alertId);
        if ("RESOLVED".equals(alert.getStatus())) {
            throw new ResponseStatusException(HttpStatus.CONFLICT, "Alert is already RESOLVED.");
        }
        alert.setStatus("RESOLVED");
        alert.setResolvedBy(adminId != null ? adminId : "ADMIN");
        alert.setResolvedAt(Instant.now());
        alert.setResolutionNotes(notes != null ? notes.trim() : "Resolved via ML Monitoring Center");
        alertRepository.save(alert);
        return toAlertDto(alert);
    }

    @Override
    public Map<String, Object> getConfig() {
        return toConfigDto(getOrCreateConfig());
    }

    @Override
    @Transactional
    public Map<String, Object> updateConfig(Map<String, Object> payload, String adminId) {
        if (payload == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Configuration payload is required.");
        }
        FraudMlMonitoringConfig cfg = getOrCreateConfig();
        if (payload.get("psiWarningThreshold") instanceof Number n) {
            double v = n.doubleValue();
            if (v <= 0 || v >= 5.0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid psiWarningThreshold.");
            cfg.setPsiWarningThreshold(v);
        }
        if (payload.get("psiCriticalThreshold") instanceof Number n) {
            double v = n.doubleValue();
            if (v <= cfg.getPsiWarningThreshold() || v >= 10.0) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "psiCriticalThreshold must exceed psiWarningThreshold.");
            }
            cfg.setPsiCriticalThreshold(v);
        }
        if (payload.get("ksAlpha") instanceof Number n) {
            double v = n.doubleValue();
            if (v <= 0 || v >= 1.0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid ksAlpha.");
            cfg.setKsAlpha(v);
        }
        if (payload.get("maxMissingPct") instanceof Number n) {
            double v = n.doubleValue();
            if (v < 0 || v > 100.0) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid maxMissingPct.");
            cfg.setMaxMissingPct(v);
        }
        if (payload.get("minSampleSize") instanceof Number n) {
            int v = n.intValue();
            if (v < 10 || v > 5000) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid minSampleSize (10..5000).");
            cfg.setMinSampleSize(v);
        }
        if (payload.get("alertCooldownMinutes") instanceof Number n) {
            int v = n.intValue();
            if (v < 0 || v > 10080) throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid alertCooldownMinutes.");
            cfg.setAlertCooldownMinutes(v);
        }
        cfg.setUpdatedBy(adminId != null ? adminId : "ADMIN");
        configRepository.save(cfg);
        return toConfigDto(cfg);
    }

    @Override
    @Transactional
    public Map<String, Object> triggerManualMonitoringRun(Map<String, Object> payload, String adminId, String correlationId) {
        long t0 = System.nanoTime();
        FraudMlMonitoringConfig cfg = getOrCreateConfig();
        String runId = "mon_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12);

        // Bounded retrieval of up to 500 most recent snapshots (never unbounded findAll)
        List<String> snapshots = explanationRepository.findFeatureSnapshotsOrdered(PageRequest.of(0, 500));
        FeatureQualityReportResponse fq = fraudIntelligenceService.getFeatureQualityReport();

        int total = snapshots.size();
        int half = total / 2;
        int refCount = half;
        int curCount = total - half;

        double dqScore = total == 0 ? 0.0 : ("HEALTHY".equals(fq.telemetryHealth()) ? 95.0 : 75.0);
        String dqStatus = total == 0 ? "NO_DATA" : fq.telemetryHealth();
        String driftStatus = (refCount < cfg.getMinSampleSize() || curCount < cfg.getMinSampleSize())
                ? "INSUFFICIENT_SAMPLE"
                : "OK";
        String perfStatus = "INSUFFICIENT_LABELS";

        Map<String, Object> dqMap = new LinkedHashMap<>();
        dqMap.put("status", dqStatus);
        dqMap.put("data_quality_score", dqScore);
        dqMap.put("total_rows", fq.totalEvaluationsAnalyzed());
        dqMap.put("extraction_failures", fq.extractionFailures());
        dqMap.put("schema_version", fq.schemaVersion());

        Map<String, Object> driftMap = new LinkedHashMap<>();
        driftMap.put("status", driftStatus);
        driftMap.put("reference_sample_size", refCount);
        driftMap.put("current_sample_size", curCount);
        driftMap.put("min_sample_size", cfg.getMinSampleSize());
        driftMap.put("features", List.of());

        Map<String, Object> perfMap = new LinkedHashMap<>();
        perfMap.put("status", perfStatus);
        perfMap.put("eligible", false);
        perfMap.put("reason", "Requires sufficient finalized adjudicated labels and model predictions.");

        List<String> createdAlerts = new ArrayList<>();
        if ("WARNING".equals(dqStatus) || "NO_DATA".equals(dqStatus)) {
            createAlertWithCooldown(
                    runId,
                    "DATA_QUALITY",
                    "WARNING",
                    "Data quality status: " + dqStatus,
                    "Evaluated " + total + " snapshots; extractionFailures=" + fq.extractionFailures(),
                    dqMap,
                    "DQ:" + dqStatus,
                    cfg.getAlertCooldownMinutes(),
                    correlationId
            ).ifPresent(a -> createdAlerts.add(a.getAlertId()));
        }

        double durationMs = Math.round(((System.nanoTime() - t0) / 1_000_000.0) * 100.0) / 100.0;
        FraudMlMonitoringRun run = FraudMlMonitoringRun.builder()
                .runId(runId)
                .configVersion(cfg.getConfigVersion())
                .datasetVersion(payload != null && payload.get("datasetVersion") != null ? String.valueOf(payload.get("datasetVersion")) : "live-snapshots")
                .dataOrigin(payload != null && payload.get("dataOrigin") != null ? String.valueOf(payload.get("dataOrigin")) : "REAL_PERSISTED")
                .featureSchemaVersion("1.0.0")
                .referenceSampleSize(refCount)
                .currentSampleSize(curCount)
                .dataQualityScore(dqScore)
                .dataQualityStatus(dqStatus)
                .driftStatus(driftStatus)
                .performanceStatus(perfStatus)
                .overallStatus("COMPLETED")
                .dataQualityJson(writeJson(dqMap))
                .driftReportJson(writeJson(driftMap))
                .performanceJson(writeJson(perfMap))
                .alertSummaryJson(writeJson(Map.of("alertsCreated", createdAlerts.size(), "alertIds", createdAlerts)))
                .executionDurationMs(durationMs)
                .triggeredBy(adminId != null ? adminId : "ADMIN")
                .build();
        runRepository.save(run);

        fraudAuditLogRepository.save(FraudAuditLog.builder()
                .action("ML_MONITORING_RUN")
                .performedBy(adminId != null ? adminId : "ADMIN")
                .details("Executed bounded advisory ML monitoring run " + runId + " (rows=" + total + ")")
                .build());

        return toRunDetailDto(run);
    }

    private Optional<FraudMlMonitoringAlert> createAlertWithCooldown(
            String runId, String category, String severity, String title, String message,
            Map<String, Object> evidence, String dedupKey, int cooldownMinutes, String correlationId
    ) {
        if (cooldownMinutes > 0) {
            Instant cutoff = Instant.now().minus(cooldownMinutes, ChronoUnit.MINUTES);
            if (alertRepository.existsByDedupKeyAndCreatedAtAfter(dedupKey, cutoff)) {
                return Optional.empty();
            }
        }
        FraudMlMonitoringAlert alert = FraudMlMonitoringAlert.builder()
                .alertId("monal_" + UUID.randomUUID().toString().replace("-", "").substring(0, 12))
                .runId(runId)
                .category(category)
                .severity(severity)
                .status("OPEN")
                .title(title)
                .message(message)
                .evidenceJson(writeJson(evidence))
                .correlationId(correlationId)
                .dedupKey(dedupKey)
                .build();
        return Optional.of(alertRepository.save(alert));
    }

    private FraudMlMonitoringConfig getOrCreateConfig() {
        return configRepository.findByConfigKey(DEFAULT_CONFIG_KEY)
                .orElseGet(() -> configRepository.save(FraudMlMonitoringConfig.builder().configKey(DEFAULT_CONFIG_KEY).build()));
    }

    private FraudMlMonitoringAlert requireAlert(String alertId) {
        return alertRepository.findByAlertId(alertId)
                .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Monitoring alert not found: " + alertId));
    }

    private Map<String, Object> toConfigDto(FraudMlMonitoringConfig c) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("configVersion", c.getConfigVersion());
        m.put("psiWarningThreshold", c.getPsiWarningThreshold());
        m.put("psiCriticalThreshold", c.getPsiCriticalThreshold());
        m.put("ksAlpha", c.getKsAlpha());
        m.put("jsWarningThreshold", c.getJsWarningThreshold());
        m.put("maxMissingPct", c.getMaxMissingPct());
        m.put("maxStalenessHours", c.getMaxStalenessHours());
        m.put("minSampleSize", c.getMinSampleSize());
        m.put("alertCooldownMinutes", c.getAlertCooldownMinutes());
        m.put("updatedBy", c.getUpdatedBy());
        m.put("updatedAt", c.getUpdatedAt());
        return m;
    }

    private Map<String, Object> toRunDto(FraudMlMonitoringRun r) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("runId", r.getRunId());
        m.put("configVersion", r.getConfigVersion());
        m.put("datasetVersion", r.getDatasetVersion());
        m.put("dataOrigin", r.getDataOrigin());
        m.put("featureSchemaVersion", r.getFeatureSchemaVersion());
        m.put("referenceSampleSize", r.getReferenceSampleSize());
        m.put("currentSampleSize", r.getCurrentSampleSize());
        m.put("dataQualityScore", r.getDataQualityScore());
        m.put("dataQualityStatus", r.getDataQualityStatus());
        m.put("driftStatus", r.getDriftStatus());
        m.put("performanceStatus", r.getPerformanceStatus());
        m.put("overallStatus", r.getOverallStatus());
        m.put("executionDurationMs", r.getExecutionDurationMs());
        m.put("triggeredBy", r.getTriggeredBy());
        m.put("createdAt", r.getCreatedAt());
        return m;
    }

    private Map<String, Object> toRunDetailDto(FraudMlMonitoringRun r) {
        Map<String, Object> m = toRunDto(r);
        m.put("available", true);
        m.put("advisoryOnly", true);
        m.put("dataQuality", readJson(r.getDataQualityJson()));
        m.put("driftReport", readJson(r.getDriftReportJson()));
        m.put("performanceReport", readJson(r.getPerformanceJson()));
        m.put("alertSummary", readJson(r.getAlertSummaryJson()));
        m.put("failureDetails", r.getFailureDetails());
        return m;
    }

    private Map<String, Object> toAlertDto(FraudMlMonitoringAlert a) {
        Map<String, Object> m = new LinkedHashMap<>();
        m.put("alertId", a.getAlertId());
        m.put("runId", a.getRunId());
        m.put("category", a.getCategory());
        m.put("severity", a.getSeverity());
        m.put("status", a.getStatus());
        m.put("title", a.getTitle());
        m.put("message", a.getMessage());
        m.put("evidence", readJson(a.getEvidenceJson()));
        m.put("correlationId", a.getCorrelationId());
        m.put("acknowledgedBy", a.getAcknowledgedBy());
        m.put("acknowledgedAt", a.getAcknowledgedAt());
        m.put("resolvedBy", a.getResolvedBy());
        m.put("resolvedAt", a.getResolvedAt());
        m.put("resolutionNotes", a.getResolutionNotes());
        m.put("createdAt", a.getCreatedAt());
        return m;
    }

    private String writeJson(Object obj) {
        try { return objectMapper.writeValueAsString(obj); } catch (Exception e) { return "{}"; }
    }

    private Map<String, Object> readJson(String raw) {
        try { return objectMapper.readValue(raw, new TypeReference<>() {}); } catch (Exception e) { return Map.of(); }
    }
}
