package com.securecommerce.platform;

import com.securecommerce.platform.fraud.repository.FraudModelEvaluationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class ModelEvaluationIntegrationTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private FraudModelEvaluationRepository evaluationRepository;

    @BeforeEach
    void setUp() {
        evaluationRepository.deleteAll();
    }

    private String sampleReportJson(String evalId) {
        return """
                {
                  "evaluation_id": "%s",
                  "evaluation_version": "1.0.0",
                  "evaluated_at": "2026-11-25T11:20:00Z",
                  "model_id": "ml-logistic_regression-v1.0.0",
                  "model_name": "logistic_regression",
                  "model_version": "1.0.0",
                  "model_checksum": "abc123",
                  "feature_schema_version": "1.0.0",
                  "dataset_version": "shadow-v1",
                  "dataset_quality": {
                    "total_shadow_evaluations": 50,
                    "eligible_records": 40,
                    "excluded_records": 10,
                    "fraud_count": 10,
                    "legitimate_count": 30,
                    "label_coverage_percentage": 80.0
                  },
                  "comparison": {
                    "sufficient_sample": true,
                    "rule_metrics": {"precision": 0.70, "recall": 0.70, "f1": 0.70},
                    "ml_metrics": {"precision": 0.80, "recall": 0.80, "f1": 0.80, "roc_auc": 0.90},
                    "metric_deltas": {"precision_delta": 0.10, "recall_delta": 0.10, "f1_delta": 0.10},
                    "agreement": {"agreement_rate": 85.0}
                  },
                  "thresholds": {
                    "registered_threshold": 0.5,
                    "advisory_only": true,
                    "sweep": []
                  },
                  "calibration": {
                    "brier_score": 0.12,
                    "expected_calibration_error": 0.05,
                    "bins": []
                  },
                  "limitations": ["Observational shadow evaluation only."]
                }
                """.formatted(evalId);
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessModelEvaluationEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/model-evaluation/summary"))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/model-evaluation/history"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void emptyStateAndMissingEvaluationHandledCleanly() throws Exception {
        mockMvc.perform(get("/admin/fraud/model-evaluation/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(false))
                .andExpect(jsonPath("$.data.message").value("NO EVALUATION DATA AVAILABLE"));

        mockMvc.perform(get("/admin/fraud/model-evaluation/nonexistent-id"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(roles = "ADMIN")
    void adminCanPublishAndQueryVersionedEvaluationSubresources() throws Exception {
        mockMvc.perform(post("/admin/fraud/model-evaluation")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(sampleReportJson("eval_test_001")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.evaluation_id").value("eval_test_001"))
                .andExpect(jsonPath("$.data.sample_size").value(40));

        mockMvc.perform(get("/admin/fraud/model-evaluation/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.available").value(true))
                .andExpect(jsonPath("$.data.evaluation_id").value("eval_test_001"));

        mockMvc.perform(get("/admin/fraud/model-evaluation/history").param("page", "0").param("size", "5"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].evaluation_id").value("eval_test_001"));

        mockMvc.perform(get("/admin/fraud/model-evaluation/eval_test_001/thresholds"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.thresholds.registered_threshold").value(0.5));

        mockMvc.perform(get("/admin/fraud/model-evaluation/eval_test_001/calibration"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.calibration.brier_score").value(0.12));

        mockMvc.perform(get("/admin/fraud/model-evaluation/eval_test_001/comparison"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.comparison.sufficient_sample").value(true));

        mockMvc.perform(get("/admin/fraud/model-evaluation/eval_test_001/dataset-quality"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.dataset_quality.eligible_records").value(40));
    }
}
