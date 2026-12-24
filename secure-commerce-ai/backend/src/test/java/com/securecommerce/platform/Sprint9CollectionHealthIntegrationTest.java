package com.securecommerce.platform;

import com.securecommerce.platform.fraud.entity.*;
import com.securecommerce.platform.fraud.repository.FraudAlertRepository;
import com.securecommerce.platform.fraud.repository.FraudRiskScoreRepository;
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
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint9CollectionHealthIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private FraudRiskScoreRepository riskScoreRepository;
    @Autowired private FraudAlertRepository alertRepository;

    private Order order;

    @BeforeEach
    void setUp() {
        String uniq = UUID.randomUUID().toString().substring(0, 8);
        User cust = userRepository.save(User.builder()
                .email("s9_cust_" + uniq + "@shopivo.test")
                .passwordHash("hash")
                .firstName("Sprint9")
                .lastName("Tester")
                .role(User.Role.CUSTOMER)
                .build());

        order = orderRepository.save(Order.builder()
                .orderReference("SHV-S9-" + uniq)
                .customer(cust)
                .subtotalAmount(new BigDecimal("4200.00"))
                .totalAmount(new BigDecimal("4200.00"))
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Sprint9 Tester")
                .shippingPhone("9998887776")
                .shippingLine1("100 Test Ave")
                .shippingCity("Pune")
                .shippingState("MH")
                .shippingPostalCode("411001")
                .shippingCountry("IN")
                .build());

        riskScoreRepository.save(FraudRiskScore.builder()
                .order(order)
                .user(cust)
                .riskScore(65)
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
                .description("Sprint 9 alert")
                .status(AlertStatus.OPEN)
                .labelMaturity("NOT_REVIEWED")
                .build());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerForbiddenFromCollectionHealthAndResearchEndpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/collection-health")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/research/evaluation-summary")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin_s9@shopivo.test", roles = "ADMIN")
    void collectionHealthAndAdjudicationValidationWork() throws Exception {
        mockMvc.perform(get("/admin/fraud/collection-health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.privacySafe").value(true))
                .andExpect(jsonPath("$.data.technicalReadiness").value("TECHNICALLY_READY"))
                .andExpect(jsonPath("$.data.statisticalReadiness").value("STATISTICALLY_INSUFFICIENT"))
                .andExpect(jsonPath("$.data.researchReadiness").value("RESEARCH_NOT_READY"))
                .andExpect(jsonPath("$.data.milestones.minimumDatasetReadiness").value(false));

        mockMvc.perform(get("/admin/fraud/research/evaluation-summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.advisoryOnly").value(true))
                .andExpect(jsonPath("$.data.notActive").value(true))
                .andExpect(jsonPath("$.data.liveRuleEngineAuthoritative").value(true));

        // Finalizing CONFIRMED_FRAUD without evidenceReference must fail (400)
        mockMvc.perform(post("/admin/fraud/adjudication/orders/" + order.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "outcome": "CONFIRMED_FRAUD",
                                  "labelMaturity": "FINALIZED",
                                  "reason": "Missing evidence ref test"
                                }
                                """))
                .andExpect(status().isBadRequest());

        // Valid adjudication succeeds
        mockMvc.perform(post("/admin/fraud/adjudication/orders/" + order.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "outcome": "CONFIRMED_FRAUD",
                                  "labelMaturity": "FINALIZED",
                                  "evidenceReference": "EV-S9-001",
                                  "reason": "Verified chargeback report"
                                }
                                """))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.labelMaturity").value("FINALIZED"));

        // Exact duplicate no-op adjudication must fail (409 Conflict)
        mockMvc.perform(post("/admin/fraud/adjudication/orders/" + order.getId())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "outcome": "CONFIRMED_FRAUD",
                                  "labelMaturity": "FINALIZED",
                                  "evidenceReference": "EV-S9-001",
                                  "reason": "Verified chargeback report"
                                }
                                """))
                .andExpect(status().isConflict());
    }
}
