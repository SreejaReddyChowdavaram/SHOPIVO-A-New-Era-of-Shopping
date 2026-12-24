package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.entity.FraudAuditLog;
import com.securecommerce.platform.fraud.entity.FraudModelEvaluation;
import com.securecommerce.platform.fraud.repository.FraudAuditLogRepository;
import com.securecommerce.platform.fraud.repository.FraudModelEvaluationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class ModelEvaluationServiceImpl implements ModelEvaluationService {

    private final FraudModelEvaluationRepository evaluationRepository;
    private final FraudAuditLogRepository auditLogRepository;
    private final ObjectMapper objectMapper;

    @Override
    @Transactional
    @SuppressWarnings("unchecked")
    public Map<String, Object> saveEvaluationReport(Map<String, Object> payload, String adminEmail) {
        if (payload == null) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Evaluation payload is required.");
        }
        String evaluationId = strVal(payload.get("evaluation_id"));
        String modelId = strVal(payload.get("model_id"));
        String modelName = strVal(payload.get("model_name"));
        String modelVersion = strVal(payload.get("model_version"));
        if (evaluationId.isBlank() || modelId.isBlank() || modelName.isBlank() || modelVersion.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST,
                    "evaluation_id, model_id, model_name, and model_version are required.");
        }
        if (evaluationRepository.existsByEvaluationId(evaluationId)) {
            throw new ResponseStatusException(HttpStatus.CONFLICT,
                    "Evaluation report already exists with id: " + evaluationId);
        }

        Map<String, Object> dq = asMap(payload.get("dataset_quality"));
        Map<String, Object> comp = asMap(payload.get("comparison"));
        Map<String, Object> thr = asMap(payload.get("thresholds"));
        Map<String, Object> cal = asMap(payload.get("calibration"));
        Object lim = payload.get("limitations") != null ? payload.get("limitations") : List.of();

        int sampleSize = intVal(dq.get("eligible_records"));
        int fraudCount = intVal(dq.get("fraud_count"));
        int legitCount = intVal(dq.get("legitimate_count"));
        double coverage = doubleVal(dq.get("label_coverage_percentage"));
        boolean sufficient = Boolean.TRUE.equals(comp.get("sufficient_sample"));

        Instant evaluatedAt = Instant.now();
        if (payload.get("evaluated_at") != null) {
            try {
                evaluatedAt = Instant.parse(strVal(payload.get("evaluated_at")));
            } catch (Exception ignored) {}
        }

        FraudModelEvaluation entity = FraudModelEvaluation.builder()
                .evaluationId(evaluationId)
                .evaluationVersion(strOrDefault(payload.get("evaluation_version"), "1.0.0"))
                .modelId(modelId)
                .modelName(modelName)
                .modelVersion(modelVersion)
                .modelChecksum(strVal(payload.get("model_checksum")))
                .featureSchemaVersion(strOrDefault(payload.get("feature_schema_version"), "1.0.0"))
                .datasetVersion(strOrDefault(payload.get("dataset_version"), "shadow-v1"))
                .sampleSize(sampleSize)
                .fraudCount(fraudCount)
                .legitimateCount(legitCount)
                .labelCoveragePct(coverage)
                .sufficientSample(sufficient)
                .datasetQualityJson(writeJson(dq))
                .comparisonJson(writeJson(comp))
                .thresholdsJson(writeJson(thr))
                .calibrationJson(writeJson(cal))
                .limitationsJson(writeJson(lim))
                .evaluatedAt(evaluatedAt)
                .build();

        evaluationRepository.save(entity);

        auditLogRepository.save(FraudAuditLog.builder()
                .action("MODEL_EVALUATION_RECORDED")
                .performedBy(adminEmail != null ? adminEmail : "ADMIN")
                .details(String.format("Recorded shadow evaluation '%s' for %s@%s (n=%d)",
                        evaluationId, modelId, modelVersion, sampleSize))
                .build());

        return toSummaryDto(entity);
    }

    @Override
    public Map<String, Object> getLatestEvaluationSummary() {
        return evaluationRepository.findFirstByOrderByEvaluatedAtDesc()
                .map(this::toFullDto)
                .orElse(Map.of(
                        "available", false,
                        "message", "NO EVALUATION DATA AVAILABLE"
                ));
    }

    @Override
    public Page<Map<String, Object>> getEvaluationHistory(Pageable pageable) {
        return evaluationRepository.findAllByOrderByEvaluatedAtDesc(pageable)
                .map(this::toSummaryDto);
    }

    @Override
    public Map<String, Object> getEvaluationDetail(String evaluationId) {
        return toFullDto(findOrThrow(evaluationId));
    }

    @Override
    public Map<String, Object> getEvaluationThresholds(String evaluationId) {
        FraudModelEvaluation e = findOrThrow(evaluationId);
        return Map.of(
                "evaluation_id", e.getEvaluationId(),
                "model_version", e.getModelVersion(),
                "thresholds", readJson(e.getThresholdsJson())
        );
    }

    @Override
    public Map<String, Object> getEvaluationCalibration(String evaluationId) {
        FraudModelEvaluation e = findOrThrow(evaluationId);
        return Map.of(
                "evaluation_id", e.getEvaluationId(),
                "model_version", e.getModelVersion(),
                "calibration", readJson(e.getCalibrationJson())
        );
    }

    @Override
    public Map<String, Object> getEvaluationComparison(String evaluationId) {
        FraudModelEvaluation e = findOrThrow(evaluationId);
        return Map.of(
                "evaluation_id", e.getEvaluationId(),
                "model_version", e.getModelVersion(),
                "comparison", readJson(e.getComparisonJson())
        );
    }

    @Override
    public Map<String, Object> getEvaluationDatasetQuality(String evaluationId) {
        FraudModelEvaluation e = findOrThrow(evaluationId);
        return Map.of(
                "evaluation_id", e.getEvaluationId(),
                "model_version", e.getModelVersion(),
                "dataset_quality", readJson(e.getDatasetQualityJson())
        );
    }

    private FraudModelEvaluation findOrThrow(String evaluationId) {
        if (evaluationId == null || evaluationId.isBlank() || evaluationId.length() > 64) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid evaluationId.");
        }
        return evaluationRepository.findByEvaluationId(evaluationId)
                .orElseThrow(() -> new ResponseStatusException(
                        HttpStatus.NOT_FOUND, "Evaluation not found: " + evaluationId));
    }

    private Map<String, Object> toSummaryDto(FraudModelEvaluation e) {
        Map<String, Object> map = new LinkedHashMap<>();
        map.put("available", true);
        map.put("evaluation_id", e.getEvaluationId());
        map.put("evaluation_version", e.getEvaluationVersion());
        map.put("model_id", e.getModelId());
        map.put("model_name", e.getModelName());
        map.put("model_version", e.getModelVersion());
        map.put("feature_schema_version", e.getFeatureSchemaVersion());
        map.put("dataset_version", e.getDatasetVersion());
        map.put("sample_size", e.getSampleSize());
        map.put("fraud_count", e.getFraudCount());
        map.put("legitimate_count", e.getLegitimateCount());
        map.put("label_coverage_pct", e.getLabelCoveragePct());
        map.put("sufficient_sample", e.isSufficientSample());
        map.put("evaluated_at", e.getEvaluatedAt());
        return map;
    }

    private Map<String, Object> toFullDto(FraudModelEvaluation e) {
        Map<String, Object> map = toSummaryDto(e);
        map.put("model_checksum", e.getModelChecksum());
        map.put("dataset_quality", readJson(e.getDatasetQualityJson()));
        map.put("comparison", readJson(e.getComparisonJson()));
        map.put("thresholds", readJson(e.getThresholdsJson()));
        map.put("calibration", readJson(e.getCalibrationJson()));
        map.put("limitations", readJsonAny(e.getLimitationsJson()));
        return map;
    }

    private String writeJson(Object obj) {
        try {
            return objectMapper.writeValueAsString(obj);
        } catch (Exception e) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid JSON structure in evaluation report.");
        }
    }

    private Map<String, Object> readJson(String raw) {
        try {
            return objectMapper.readValue(raw, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            return Map.of();
        }
    }

    private Object readJsonAny(String raw) {
        try {
            return objectMapper.readValue(raw, Object.class);
        } catch (Exception e) {
            return List.of();
        }
    }

    @SuppressWarnings("unchecked")
    private Map<String, Object> asMap(Object obj) {
        return obj instanceof Map<?, ?> m ? (Map<String, Object>) m : Map.of();
    }

    private static String strVal(Object o) {
        return o == null ? "" : String.valueOf(o).trim();
    }

    private static String strOrDefault(Object o, String def) {
        String s = strVal(o);
        return s.isBlank() ? def : s;
    }

    private static int intVal(Object o) {
        return o instanceof Number n ? n.intValue() : 0;
    }

    private static double doubleVal(Object o) {
        return o instanceof Number n ? n.doubleValue() : 0.0;
    }
}
