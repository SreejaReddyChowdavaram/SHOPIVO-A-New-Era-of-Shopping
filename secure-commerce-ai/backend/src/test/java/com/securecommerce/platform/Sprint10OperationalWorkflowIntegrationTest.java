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
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Transactional
class Sprint10OperationalWorkflowIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private UserRepository userRepository;
    @Autowired private OrderRepository orderRepository;
    @Autowired private FraudRiskScoreRepository riskScoreRepository;
    @Autowired private FraudAlertRepository alertRepository;

    @BeforeEach
    void setUp() {
        String uniq = UUID.randomUUID().toString().substring(0, 8);
        User cust = userRepository.save(User.builder()
                .email("s10_cust_" + uniq + "@shopivo.test")
                .passwordHash("hash")
                .firstName("Sprint10")
                .lastName("User")
                .role(User.Role.CUSTOMER)
                .build());

        Order order = orderRepository.save(Order.builder()
                .orderReference("SHV-S10-" + uniq)
                .customer(cust)
                .subtotalAmount(new BigDecimal("5100.00"))
                .totalAmount(new BigDecimal("5100.00"))
                .status(OrderStatus.CONFIRMED)
                .shippingFullName("Sprint10 User")
                .shippingPhone("9990001112")
                .shippingLine1("200 Growth Rd")
                .shippingCity("Bengaluru")
                .shippingState("KA")
                .shippingPostalCode("560001")
                .shippingCountry("IN")
                .build());

        riskScoreRepository.save(FraudRiskScore.builder()
                .order(order)
                .user(cust)
                .riskScore(70)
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
                .description("Sprint 10 reopened alert")
                .status(AlertStatus.OPEN)
                .labelMaturity("REOPENED")
                .build());
    }

    @Test
    @WithMockUser(roles = "CUSTOMER")
    void customerDeniedFromSprint10Endpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud/collection-trends")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud/dataset-milestones")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin_s10@shopivo.test", roles = "ADMIN")
    void reviewPriorityTrendsMilestonesAndExclusionsWork() throws Exception {
        mockMvc.perform(get("/admin/fraud/adjudication/queue")
                        .param("reviewPriority", "PRIORITY")
                        .param("sortBy", "priority"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.content[0].reviewPriority").value("PRIORITY"))
                .andExpect(jsonPath("$.data.content[0].reviewPriorityOnly").value(true));

        mockMvc.perform(get("/admin/fraud/collection-trends").param("period", "7d"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.period").value("7d"))
                .andExpect(jsonPath("$.data.dataOrigin").value("REAL_PERSISTED_ONLY"))
                .andExpect(jsonPath("$.data.hasData").value(true));

        mockMvc.perform(get("/admin/fraud/dataset-milestones"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.trackingTargetsOnly").value(true))
                .andExpect(jsonPath("$.data.notDeploymentPermission").value(true))
                .andExpect(jsonPath("$.data.milestones.length()").value(4));

        mockMvc.perform(get("/admin/fraud/dataset/eligibility"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.exclusionExplanations").exists());
    }
}
