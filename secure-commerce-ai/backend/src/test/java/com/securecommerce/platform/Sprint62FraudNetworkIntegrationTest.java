package com.securecommerce.platform;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Sprint62FraudNetworkIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    void unauthenticatedRequestsRejected() throws Exception {
        mockMvc.perform(get("/admin/fraud-network/summary")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud-network/graph")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud-network/search").param("q", "USER-101")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/admin/fraud-network/investigations")).andExpect(status().isUnauthorized());
    }

    @Test
    @WithMockUser(username = "customer@shopivo.test", roles = "CUSTOMER")
    void customerRoleForbidden() throws Exception {
        mockMvc.perform(get("/admin/fraud-network/summary")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud-network/graph")).andExpect(status().isForbidden());
        mockMvc.perform(post("/admin/fraud-network/investigations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"t\",\"description\":\"d\",\"primaryEntityId\":\"USER-101\"}"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "seller@shopivo.test", roles = "SELLER")
    void sellerRoleForbidden() throws Exception {
        mockMvc.perform(get("/admin/fraud-network/summary")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud-network/entities/USER-101")).andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void adminSummaryGraphSearchNeighborsAndDetailsWork() throws Exception {
        mockMvc.perform(get("/admin/fraud-network/summary"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"))
                .andExpect(jsonPath("$.data.mlScoringEnabled").value(false))
                .andExpect(jsonPath("$.data.persistenceMode").value("IN_MEMORY_DEMO"))
                .andExpect(jsonPath("$.data.totalEntities", greaterThanOrEqualTo(30)))
                .andExpect(jsonPath("$.data.totalRelationships", greaterThanOrEqualTo(40)));

        mockMvc.perform(get("/admin/fraud-network/graph"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"))
                .andExpect(jsonPath("$.data.metadata.bounded").value(true))
                .andExpect(jsonPath("$.data.nodes", not(empty())))
                .andExpect(jsonPath("$.data.edges", not(empty())));

        mockMvc.perform(get("/admin/fraud-network/search").param("q", "USER-108"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value("USER-108"));

        mockMvc.perform(get("/admin/fraud-network/entities/USER-108"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.entity.id").value("USER-108"))
                .andExpect(jsonPath("$.data.connectionCount", greaterThanOrEqualTo(3)));

        mockMvc.perform(get("/admin/fraud-network/entities/USER-108/neighbors").param("depth", "1"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"))
                .andExpect(jsonPath("$.data.nodes", hasSize(greaterThanOrEqualTo(4))));
    }

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void inputAndGraphIntegrityValidationEnforced() throws Exception {
        // Excessive expansion depth
        mockMvc.perform(get("/admin/fraud-network/entities/USER-108/neighbors").param("depth", "5"))
                .andExpect(status().isBadRequest());

        // Missing entity
        mockMvc.perform(get("/admin/fraud-network/entities/USER-9999"))
                .andExpect(status().isNotFound());

        // Invalid search query characters
        mockMvc.perform(get("/admin/fraud-network/search").param("q", "<script>"))
                .andExpect(status().isBadRequest());

        // Valid graph payload
        mockMvc.perform(post("/admin/fraud-network/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nodes\":[{\"id\":\"U1\",\"type\":\"user\",\"label\":\"U1\",\"properties\":{}},{\"id\":\"O1\",\"type\":\"order\",\"label\":\"O1\",\"properties\":{}}],\"edges\":[{\"id\":\"E1\",\"source\":\"U1\",\"target\":\"O1\",\"type\":\"placed\",\"properties\":{}}]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.valid").value(true));

        // Invalid edge endpoint
        mockMvc.perform(post("/admin/fraud-network/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nodes\":[{\"id\":\"U1\",\"type\":\"user\",\"label\":\"U1\",\"properties\":{}}],\"edges\":[{\"id\":\"E1\",\"source\":\"U1\",\"target\":\"MISSING\",\"type\":\"placed\",\"properties\":{}}]}"))
                .andExpect(status().isBadRequest());

        // Invalid node type
        mockMvc.perform(post("/admin/fraud-network/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nodes\":[{\"id\":\"U1\",\"type\":\"invalid_type\",\"label\":\"U1\",\"properties\":{}}],\"edges\":[]}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void investigationWorkflowCreateStatusAndNotesValidated() throws Exception {
        MvcResult created = mockMvc.perform(post("/admin/fraud-network/investigations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Cluster check\",\"description\":\"Reviewing shared device DEV-503\",\"primaryEntityId\":\"DEV-503\",\"relatedEntityIds\":[\"USER-103\",\"USER-104\"]}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("OPEN"))
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"))
                .andReturn();

        JsonNode node = objectMapper.readTree(created.getResponse().getContentAsString());
        String invId = node.path("data").path("id").asText();

        mockMvc.perform(patch("/admin/fraud-network/investigations/" + invId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"EVIDENCE_COLLECTED\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("EVIDENCE_COLLECTED"));

        mockMvc.perform(patch("/admin/fraud-network/investigations/" + invId + "/status")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"status\":\"AUTO_BANNED\"}"))
                .andExpect(status().isBadRequest());

        mockMvc.perform(post("/admin/fraud-network/investigations/" + invId + "/notes")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"Confirmed household pattern; no action required.\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.notes", hasSize(2)));

        mockMvc.perform(post("/admin/fraud-network/investigations/" + invId + "/notes")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"content\":\"   \"}"))
                .andExpect(status().isBadRequest());
    }
}
