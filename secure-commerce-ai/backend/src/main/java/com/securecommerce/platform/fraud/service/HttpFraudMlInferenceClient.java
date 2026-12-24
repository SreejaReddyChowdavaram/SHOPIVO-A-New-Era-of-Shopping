package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.config.FraudMlInferenceProperties;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.MlInferenceRequest;
import com.securecommerce.platform.fraud.dto.MlInferenceResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;

/**
 * Isolated HTTP client for the Python FastAPI Fraud ML Inference Service.
 * Features:
 * - Configurable base URL, timeouts, and service auth header
 * - Schema compatibility validation
 * - Circuit-breaker state for resilience
 * - Fail-safe return of DISABLED/UNAVAILABLE responses without throwing into callers
 */
@Slf4j
@Service
public class HttpFraudMlInferenceClient implements FraudMlInferenceClient {

    private static final String PREDICT_PATH = "/api/v1/fraud/predict";

    private final FraudMlInferenceProperties properties;
    private final ObjectMapper objectMapper;
    private final HttpClient httpClient;

    private final AtomicInteger consecutiveFailures = new AtomicInteger(0);
    private final AtomicReference<Instant> circuitOpenUntil = new AtomicReference<>(null);

    @Autowired
    public HttpFraudMlInferenceClient(FraudMlInferenceProperties properties, ObjectMapper objectMapper) {
        this(
                properties,
                objectMapper,
                HttpClient.newBuilder()
                        .connectTimeout(Duration.ofMillis(Math.max(100L, properties.getConnectTimeoutMs())))
                        .build()
        );
    }

    // Package-private constructor for unit/integration testing with custom HttpClient
    HttpFraudMlInferenceClient(
            FraudMlInferenceProperties properties,
            ObjectMapper objectMapper,
            HttpClient httpClient
    ) {
        this.properties = properties;
        this.objectMapper = objectMapper;
        this.httpClient = httpClient;
    }

    @Override
    public MlInferenceResponse predict(FraudFeatures features, String orderReference) {
        String expectedSchema = properties.getExpectedFeatureSchemaVersion();

        if (!properties.isEnabled()) {
            return MlInferenceResponse.unavailable("DISABLED", expectedSchema);
        }

        if (isCircuitOpen()) {
            log.warn("ML inference circuit breaker OPEN; skipping call for orderRef={}", orderReference);
            return MlInferenceResponse.unavailable("CIRCUIT_OPEN", expectedSchema);
        }

        if (features == null) {
            return MlInferenceResponse.unavailable("INVALID_INPUT", expectedSchema);
        }

        try {
            MlInferenceRequest reqDto = MlInferenceRequest.from(features, orderReference, expectedSchema);
            String body = objectMapper.writeValueAsString(reqDto);

            String baseUrl = properties.getBaseUrl().endsWith("/")
                    ? properties.getBaseUrl().substring(0, properties.getBaseUrl().length() - 1)
                    : properties.getBaseUrl();

            HttpRequest.Builder reqBuilder = HttpRequest.newBuilder()
                    .uri(URI.create(baseUrl + PREDICT_PATH))
                    .timeout(Duration.ofMillis(Math.max(100L, properties.getReadTimeoutMs())))
                    .header("Content-Type", "application/json")
                    .POST(HttpRequest.BodyPublishers.ofString(body));

            if (properties.getApiToken() != null && !properties.getApiToken().isBlank()) {
                reqBuilder.header("X-Service-Token", properties.getApiToken());
            }

            HttpResponse<String> response = httpClient.send(reqBuilder.build(), HttpResponse.BodyHandlers.ofString());

            if (response.statusCode() < 200 || response.statusCode() >= 300) {
                recordFailure();
                log.warn("ML inference service returned HTTP {} for orderRef={}", response.statusCode(), orderReference);
                return MlInferenceResponse.unavailable("HTTP_" + response.statusCode(), expectedSchema);
            }

            MlInferenceResponse parsed = objectMapper.readValue(response.body(), MlInferenceResponse.class);
            if (parsed == null || parsed.status() == null) {
                recordFailure();
                return MlInferenceResponse.unavailable("INVALID_RESPONSE", expectedSchema);
            }

            if (parsed.featureSchemaVersion() != null
                    && !expectedSchema.equals(parsed.featureSchemaVersion())) {
                recordFailure();
                log.warn("ML inference schema mismatch: expected={}, actual={}",
                        expectedSchema, parsed.featureSchemaVersion());
                return MlInferenceResponse.unavailable("SCHEMA_MISMATCH", expectedSchema);
            }

            if ("SUCCESS".equalsIgnoreCase(parsed.status())) {
                Double prob = parsed.fraudProbability();
                Double thr = parsed.threshold();
                if (prob == null || !Double.isFinite(prob) || prob < 0.0 || prob > 1.0
                        || thr == null || !Double.isFinite(thr) || thr <= 0.0 || thr >= 1.0
                        || parsed.modelVersion() == null || parsed.modelVersion().isBlank()
                        || parsed.prediction() == null || parsed.prediction().isBlank()) {
                    recordFailure();
                    log.warn("ML inference returned invalid prediction payload for orderRef={}", orderReference);
                    return MlInferenceResponse.unavailable("INVALID_RESPONSE", expectedSchema);
                }
            }

            resetCircuit();
            log.info("ML inference response received: orderRef={}, status={}, model={}@{}, latencyMs={}",
                    orderReference, parsed.status(), parsed.modelName(), parsed.modelVersion(), parsed.latencyMs());
            return parsed;
        } catch (Exception e) {
            recordFailure();
            log.warn("ML inference call failed safely for orderRef={}: {}", orderReference, e.getClass().getSimpleName());
            return MlInferenceResponse.unavailable("UNAVAILABLE", expectedSchema);
        }
    }

    @Override
    public boolean isCircuitOpen() {
        Instant openUntil = circuitOpenUntil.get();
        if (openUntil == null) {
            return false;
        }
        if (Instant.now().isAfter(openUntil)) {
            circuitOpenUntil.set(null);
            consecutiveFailures.set(0);
            return false;
        }
        return true;
    }

    private void recordFailure() {
        int failures = consecutiveFailures.incrementAndGet();
        if (failures >= Math.max(1, properties.getFailureThreshold())) {
            circuitOpenUntil.set(Instant.now().plusSeconds(Math.max(5L, properties.getCooldownSeconds())));
        }
    }

    private void resetCircuit() {
        consecutiveFailures.set(0);
        circuitOpenUntil.set(null);
    }
}
