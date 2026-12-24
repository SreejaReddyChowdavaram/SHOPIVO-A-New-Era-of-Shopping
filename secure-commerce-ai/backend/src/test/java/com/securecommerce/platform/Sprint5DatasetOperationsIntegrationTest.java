package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.*;
import com.securecommerce.platform.fraud.service.DatasetOperationsServiceImpl;
import com.securecommerce.platform.order.entity.Order;
import com.securecommerce.platform.order.entity.OrderStatus;
import com.securecommerce.platform.order.repository.OrderRepository;
import com.securecommerce.platform.user.entity.User;
import com.securecommerce.platform.user.repository.UserRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint5DatasetOperationsIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private OrderRepository orderRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private FraudRiskScoreRepository riskScoreRepository;
    @Autowired private FraudAlertRepository alertRepository;
    @Autowired private FraudAdjudicationHistoryRepository historyRepository;
    @Autowired private FraudDatasetVersionRepository datasetVersionRepository;

    private Order order;

    @BeforeEach
    void setUp() {
        historyRepository.deleteAll();
        datasetVersionRepository.deleteAll();

        String uniq = UUID.randomUUID().toString().substring(0, 8);
        User cust = userRepository.save(User.builder()
                .email("pii_secret_" + uniq + "@shopivo.test")
                .passwordHash("hash")
                .firstName("Private")
                .lastName("Person")
                .role(User.Role.CUSTOMER)
                .build());

        order = orderRepository.save(Order.builder()
                .orderReference("SHV-DS5-" + uniq)
                .customer(cust)
                .subtotalAmount(new BigDecimal("3500.00"))
                .totalAmount(new BigDecimal("3500.00"))
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Private Person")
                .shippingPhone("9876543210")
                .shippingLine1("Secret Address 99")
                .shippingCity("Mumbai")
                .shippingState("MH")
                .shippingPostalCode("400001")
                .shippingCountry("IN")
                .build());

        riskScoreRepository.save(FraudRiskScore.builder()
                .order(order)
                .user(cust)
                .riskScore(72)
                .riskLevel(RiskLevel.HIGH)
                .decision(FraudDecision.REVIEW)
                .riskFactors("[]")
                .engineVersion("2.0")
                .build());

        alertRepository.save(FraudAlert.builder()
                .user(cust)
                .order(order)
                .alertType("HIGH_AMOUNT")
                .severity(AlertSeverity.HIGH)
                .description("High amount alert")
                .status(AlertStatus.OPEN)
                .labelMaturity("FINALIZED")
                .build());
    }

    @Test
    void csvFormulaInjectionSanitized() {
        assertThat(DatasetOperationsServiceImpl.sanitizeCsvCell("=CMD|'/C calc'!A0")).isEqualTo("'=CMD|'/C calc'!A0");
        assertThat(DatasetOperationsServiceImpl.sanitizeCsvCell("+1+1")).isEqualTo("'+1+1");
        assertThat(DatasetOperationsServiceImpl.sanitizeCsvCell("@SUM(A1)")).isEqualTo("'@SUM(A1)");
        assertThat(DatasetOperationsServiceImpl.sanitizeCsvCell("CONFIRMED_FRAUD")).isEqualTo("CONFIRMED_FRAUD");
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerCannotAccessDatasetOperationsOrAdjudicationEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/adjudication/queue")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/dataset/quality")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/dataset/manifest")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/dataset/versions")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud/dataset/export-safe")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin_ops@shopivo.test", roles = "ADMIN")
    void adjudicationPreservesHistoryAndVersioningAndExportProtectPii() throws Exception {
        // 1. Adjudicate order (reopening a FINALIZED label triggers REOPENED maturity & preserves history)
        mockMvc.perform(post("/admin/fraud/adjudication/orders/" + order.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "outcome": "CONFIRMED_FRAUD",
                                  "labelMaturity": "REVIEWED",
                                  "evidenceReference": "EV-901",
                                  "reason": "Verified chargeback evidence"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.newOutcome").value("CONFIRMED_FRAUD"))
                .andExpect(jsonPath("$.data.labelMaturity").value("REOPENED"));

        assertThat(historyRepository.findByOrderIdOrderByAdjudicatedAtDesc(order.getId(), org.springframework.data.domain.Pageable.unpaged()).getTotalElements())
                .isEqualTo(1);

        // 2. Dataset quality & manifest
        mockMvc.perform(get("/admin/fraud/dataset/quality"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.eligibleCount").value(1))
                .andExpect(jsonPath("$.data.fraudCount").value(1));

        mockMvc.perform(get("/admin/fraud/dataset/manifest"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.manifestVersion").value("1.0.0"));

        // 3. Immutable dataset versioning
        mockMvc.perform(post("/admin/fraud/dataset/versions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-sprint5-v1\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.datasetVersion").value("ds-sprint5-v1"))
                .andExpect(jsonPath("$.data.eligibleCount").value(1));

        // Duplicate version tag rejected (immutable)
        mockMvc.perform(post("/admin/fraud/dataset/versions")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"datasetVersion\":\"ds-sprint5-v1\"}"))
                .andExpect(status().isConflict());

        // 4. Privacy-safe CSV export contains no PII
        MvcResult exportRes = mockMvc.perform(post("/admin/fraud/dataset/export-safe?eligibleOnly=true"))
                .andExpect(status().isOk())
                .andReturn();
        String csv = exportRes.getResponse().getContentAsString();
        assertThat(csv).contains("CONFIRMED_FRAUD");
        assertThat(csv).doesNotContain("pii_secret_");
        assertThat(csv).doesNotContain("Secret Address 99");
        assertThat(csv).doesNotContain("9876543210");
    }
}
