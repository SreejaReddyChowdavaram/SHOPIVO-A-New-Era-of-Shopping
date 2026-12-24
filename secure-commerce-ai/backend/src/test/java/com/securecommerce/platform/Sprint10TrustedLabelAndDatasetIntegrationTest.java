package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint10TrustedLabelAndDatasetIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private PasswordEncoder passwordEncoder;

    private Order createTestOrder() {
        String suffix = UUID.randomUUID().toString().substring(0, 8);
        User cust = userRepository.save(User.builder()
                .email("s10_cust_" + suffix + "@shopivo.test")
                .passwordHash(passwordEncoder.encode("Password123!"))
                .firstName("S10")
                .lastName("Tester")
                .role(User.Role.CUSTOMER)
                .enabled(true)
                .build());

        return orderRepository.save(Order.builder()
                .orderReference("S10-ORD-" + suffix.toUpperCase())
                .customer(cust)
                .shippingFullName("S10 Tester")
                .shippingPhone("9876543210")
                .shippingLine1("100 Test Ave")
                .shippingCity("Bengaluru")
                .shippingState("Karnataka")
                .shippingPostalCode("560001")
                .shippingCountry("India")
                .subtotalAmount(new BigDecimal("1999.00"))
                .totalAmount(new BigDecimal("1999.00"))
                .status(OrderStatus.PENDING)
                .build());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromSprint10LabelAndDatasetEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/label-intelligence/labels")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/label-intelligence/quality")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/dataset-builder/datasets")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/dataset-builder/datasets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-unauth\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "s10_admin@shopivo.test", roles = "ADMIN")
    void labelLifecycleCorrectionHistoryDuplicatePreventionAndDatasetBuilderWork() throws Exception {
        Order order = createTestOrder();

        // 1. Empty quality summary returns NO_DATA without fabricating scores
        mockMvc.perform(get("/admin/fraud/label-intelligence/quality"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.readinessStatus").value("NO_DATA"))
                .andExpect(jsonPath("$.data.labelQualityScore").doesNotExist());

        // 2. Create trusted label
        MvcResult created = mockMvc.perform(post("/admin/fraud/label-intelligence/labels")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + order.getId()
                                + ",\"adjudicationOutcome\":\"CONFIRMED_FRAUD\""
                                + ",\"evidenceReference\":\"CASE-EV-101\""
                                + ",\"confidenceScore\":0.92}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adjudicationOutcome").value("CONFIRMED_FRAUD"))
                .andExpect(jsonPath("$.data.reviewStatus").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.labelVersion").value(1))
                .andReturn();

        JsonNode createdNode = objectMapper.readTree(created.getResponse().getContentAsString()).path("data");
        String labelUuid = createdNode.path("labelUuid").asText();
        assertThat(labelUuid).startsWith("LBL-");

        // 3. Duplicate label on same order -> 409 Conflict
        mockMvc.perform(post("/admin/fraud/label-intelligence/labels")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"orderId\":" + order.getId()
                                + ",\"adjudicationOutcome\":\"CONFIRMED_LEGITIMATE\"}"))
                .andExpect(status().isConflict());

        // 4. Correction without reason -> 400 Bad Request
        mockMvc.perform(post("/admin/fraud/label-intelligence/labels/" + labelUuid + "/correct")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adjudicationOutcome\":\"CONFIRMED_LEGITIMATE\"}"))
                .andExpect(status().isBadRequest());

        // 5. Correction with mandatory reason increments version and preserves history
        mockMvc.perform(post("/admin/fraud/label-intelligence/labels/" + labelUuid + "/correct")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"adjudicationOutcome\":\"CONFIRMED_LEGITIMATE\",\"correctionReason\":\"Verified cardholder receipt\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.adjudicationOutcome").value("CONFIRMED_LEGITIMATE"))
                .andExpect(jsonPath("$.data.labelVersion").value(2));

        mockMvc.perform(get("/admin/fraud/label-intelligence/labels/" + labelUuid + "/history"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(2));

        // 6. Review & approve label
        mockMvc.perform(post("/admin/fraud/label-intelligence/labels/" + labelUuid + "/review")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"reviewStatus\":\"APPROVED\",\"reviewNote\":\"Dual check passed\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reviewStatus").value("APPROVED"));

        // 7. Create versioned dataset, inspect manifest, leakage, readiness, and safe export
        mockMvc.perform(post("/admin/fraud/dataset-builder/datasets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-s10-test-v1\",\"constructionMode\":\"STRICT_ADJUDICATED\",\"splitStrategy\":\"GROUP_CHRONOLOGICAL\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion").value("ds-s10-test-v1"))
                .andExpect(jsonPath("$.data.leakageStatus").value("PASSED"))
                .andExpect(jsonPath("$.data.eligibleCount").value(1));

        // Duplicate dataset version -> 409 Conflict
        mockMvc.perform(post("/admin/fraud/dataset-builder/datasets")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-s10-test-v1\"}"))
                .andExpect(status().isConflict());

        // Path traversal rejected
        mockMvc.perform(get("/admin/fraud/dataset-builder/datasets/..%2Fetc/manifest"))
                .andExpect(status().is4xxClientError());

        mockMvc.perform(get("/admin/fraud/dataset-builder/datasets/ds-s10-test-v1/manifest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion").value("ds-s10-test-v1"));

        MvcResult exportRes = mockMvc.perform(get("/admin/fraud/dataset-builder/datasets/ds-s10-test-v1/export"))
                .andExpect(status().isOk())
                .andReturn();
        String csv = exportRes.getResponse().getContentAsString();
        assertThat(csv).contains("order_ref_hash,customer_hash,adjudication_outcome");
        assertThat(csv).doesNotContain("s10_cust_");

        mockMvc.perform(get("/admin/fraud/dataset-builder/access-history")
                        .param("datasetVersion", "ds-s10-test-v1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content.length()").value(3));
    }
}
