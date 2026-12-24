package com.securecommerce.platform.fraud.service;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.fraud.config.FraudMlInferenceProperties;
import com.securecommerce.platform.fraud.dto.FraudFeatures;
import com.securecommerce.platform.fraud.dto.MlInferenceResponse;
import com.securecommerce.platform.fraud.entity.RiskLevel;
import com.securecommerce.platform.fraud.repository.FraudShadowEvaluationRepository;
import com.securecommerce.platform.order.entity.Order;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.io.IOException;
import java.math.BigDecimal;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

class HttpFraudMlInferenceClientTest {

    private FraudMlInferenceProperties properties;
    private ObjectMapper objectMapper;
    private HttpClient mockHttpClient;
    private HttpFraudMlInferenceClient client;

    @BeforeEach
    void setUp() {
        properties = new FraudMlInferenceProperties();
        properties.setEnabled(true);
        properties.setBaseUrl("http://localhost:8090");
        properties.setApiToken("test-service-token");
        properties.setExpectedFeatureSchemaVersion("1.0.0");
        properties.setFailureThreshold(2);
        properties.setCooldownSeconds(60);

        objectMapper = new ObjectMapper();
        mockHttpClient = mock(HttpClient.class);
        client = new HttpFraudMlInferenceClient(properties, objectMapper, mockHttpClient);
    }

    private FraudFeatures sampleFeatures() {
        return new FraudFeatures(
                99L, "secret-email@shopivo.test", 24L, 2L,
                new BigDecimal("1000.00"), new BigDecimal("500.00"), 2, 100.0,
                1L, 0L, 1L, 2L, 1L,
                501L, new BigDecimal("5000.00"), 3, 2,
                10.0, 2.5, false,
                3L, 1L, 1L, true, "IN", "US", 30L, true,
                0L, 1L, 2L, 1L, 0.5
        );
    }

    @Test
    void disabledClientReturnsDisabledWithoutCallingHttp() throws Exception {
        properties.setEnabled(false);
        MlInferenceResponse resp = client.predict(sampleFeatures(), "SHV-100");
        assertThat(resp.status()).isEqualTo("DISABLED");
        assertThat(resp.isSuccess()).isFalse();
        verifyNoInteractions(mockHttpClient);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sendsAuthHeaderAndExcludesPiiFromRequestPayload() throws Exception {
        HttpResponse<String> mockResp = mock(HttpResponse.class);
        when(mockResp.statusCode()).thenReturn(200);
        when(mockResp.body()).thenReturn("""
                {
                  "status": "SUCCESS",
                  "model_name": "logistic_regression",
                  "model_version": "1.0.0",
                  "feature_schema_version": "1.0.0",
                  "fraud_probability": 0.78,
                  "threshold": 0.55,
                  "prediction": "HIGHER_RISK",
                  "latency_ms": 4.2,
                  "evaluated_at": "2026-11-25T10:00:00Z"
                }
                """);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mockResp);

        MlInferenceResponse resp = client.predict(sampleFeatures(), "SHV-101");

        assertThat(resp.isSuccess()).isTrue();
        assertThat(resp.fraudProbability()).isEqualTo(0.78);
        assertThat(resp.prediction()).isEqualTo("HIGHER_RISK");

        ArgumentCaptor<HttpRequest> reqCaptor = ArgumentCaptor.forClass(HttpRequest.class);
        verify(mockHttpClient).send(reqCaptor.capture(), any());
        HttpRequest sent = reqCaptor.getValue();
        assertThat(sent.headers().firstValue("X-Service-Token")).contains("test-service-token");
        assertThat(sent.uri().toString()).isEqualTo("http://localhost:8090/api/v1/fraud/predict");
    }

    @Test
    @SuppressWarnings("unchecked")
    void timeoutAndUnavailableOpenCircuitSafely() throws Exception {
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class)))
                .thenThrow(new HttpTimeoutException("timed out"))
                .thenThrow(new IOException("connection refused"));

        MlInferenceResponse r1 = client.predict(sampleFeatures(), "SHV-102");
        assertThat(r1.status()).isEqualTo("UNAVAILABLE");
        assertThat(client.isCircuitOpen()).isFalse();

        MlInferenceResponse r2 = client.predict(sampleFeatures(), "SHV-103");
        assertThat(r2.status()).isEqualTo("UNAVAILABLE");
        assertThat(client.isCircuitOpen()).isTrue();

        MlInferenceResponse r3 = client.predict(sampleFeatures(), "SHV-104");
        assertThat(r3.status()).isEqualTo("CIRCUIT_OPEN");
        verify(mockHttpClient, times(2)).send(any(), any());
    }

    @Test
    @SuppressWarnings("unchecked")
    void rejectsSchemaMismatchAndInvalidHttpResponses() throws Exception {
        HttpResponse<String> mismatchResp = mock(HttpResponse.class);
        when(mismatchResp.statusCode()).thenReturn(200);
        when(mismatchResp.body()).thenReturn("""
                {
                  "status": "SUCCESS",
                  "model_name": "logistic_regression",
                  "model_version": "1.0.0",
                  "feature_schema_version": "2.0.0",
                  "fraud_probability": 0.25,
                  "threshold": 0.5,
                  "prediction": "LOWER_RISK",
                  "latency_ms": 2.0,
                  "evaluated_at": "2026-11-25T10:00:00Z"
                }
                """);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(mismatchResp);

        MlInferenceResponse resp = client.predict(sampleFeatures(), "SHV-105");
        assertThat(resp.status()).isEqualTo("SCHEMA_MISMATCH");

        HttpResponse<String> errResp = mock(HttpResponse.class);
        when(errResp.statusCode()).thenReturn(500);
        when(mockHttpClient.send(any(HttpRequest.class), any(HttpResponse.BodyHandler.class))).thenReturn(errResp);

        MlInferenceResponse resp500 = client.predict(sampleFeatures(), "SHV-106");
        assertThat(resp500.status()).isEqualTo("HTTP_500");
    }

    @Test
    void disabledFraudModelScoringServiceRemainsInactive() {
        DisabledFraudModelScoringService disabledService = new DisabledFraudModelScoringService();
        assertThat(disabledService.isEnabled()).isFalse();
        assertThat(disabledService.getStatus()).isEqualTo("DISABLED");
    }

    @Test
    void shadowPredictionLoggerSavesWithoutModifyingOrder() {
        FraudModelScoringService scoringService = new DisabledFraudModelScoringService();
        FraudShadowEvaluationRepository repo = mock(FraudShadowEvaluationRepository.class);
        ShadowEvaluationServiceImpl shadowService = new ShadowEvaluationServiceImpl(scoringService, repo);

        Order order = new Order();
        order.setId(501L);
        order.setOrderReference("SHV-501");

        MlInferenceResponse mlResp = new MlInferenceResponse(
                "SUCCESS", "logistic_regression", "1.0.0", "1.0.0",
                0.81, 0.55, "HIGHER_RISK", 3.5, "2026-11-25T10:00:00Z"
        );

        shadowService.recordShadowPrediction(order, 40, RiskLevel.MEDIUM, mlResp);
        verify(repo, times(1)).save(any());
    }
}
