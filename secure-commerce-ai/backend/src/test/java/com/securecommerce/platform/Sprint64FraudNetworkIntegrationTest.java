package com.securecommerce.platform;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.security.test.context.support.WithMockUser;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;

import static org.hamcrest.Matchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class Sprint64FraudNetworkIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void directedVsUndirectedPathSemanticsValidated() throws Exception {
        // Direct forward path USER-112 -> ORD-409 -> PROD-308 succeeds in DIRECTED mode
        mockMvc.perform(get("/admin/fraud-network/path")
                .param("source", "USER-112")
                .param("target", "PROD-308")
                .param("mode", "DIRECTED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.traversalMode").value("DIRECTED"))
                .andExpect(jsonPath("$.data.found").value(true))
                .andExpect(jsonPath("$.data.pathLength").value(2))
                .andExpect(jsonPath("$.data.steps[0].direction").value("FORWARD"));

        // USER-112 -> USER-113 requires traversing SELLER-205 -> PROD-308 in REVERSE, so DIRECTED returns found=false
        mockMvc.perform(get("/admin/fraud-network/path")
                .param("source", "USER-112")
                .param("target", "USER-113")
                .param("mode", "DIRECTED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.traversalMode").value("DIRECTED"))
                .andExpect(jsonPath("$.data.found").value(false));

        // Same pair in UNDIRECTED mode succeeds with explicit FORWARD/REVERSE step directions
        mockMvc.perform(get("/admin/fraud-network/path")
                .param("source", "USER-112")
                .param("target", "USER-113")
                .param("mode", "UNDIRECTED"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.traversalMode").value("UNDIRECTED"))
                .andExpect(jsonPath("$.data.found").value(true))
                .andExpect(jsonPath("$.data.pathLength").value(6))
                .andExpect(jsonPath("$.data.steps[2].direction").value("REVERSE"));

        // Invalid mode rejected
        mockMvc.perform(get("/admin/fraud-network/path")
                .param("source", "USER-112")
                .param("target", "USER-113")
                .param("mode", "BIDIRECTIONAL_MAGIC"))
                .andExpect(status().isBadRequest());
    }

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void strictGraphPayloadAndTimelineIntegrityValidated() throws Exception {
        // Invalid direction in edge properties rejected
        mockMvc.perform(post("/admin/fraud-network/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nodes\":[{\"id\":\"U1\",\"type\":\"user\",\"label\":\"U1\",\"properties\":{}},{\"id\":\"O1\",\"type\":\"order\",\"label\":\"O1\",\"properties\":{}}],\"edges\":[{\"id\":\"E1\",\"source\":\"U1\",\"target\":\"O1\",\"type\":\"placed\",\"properties\":{\"direction\":\"SIDEWAYS\"}}]}"))
                .andExpect(status().isBadRequest());

        // Invalid ISO-8601 timestamp rejected
        mockMvc.perform(post("/admin/fraud-network/validate")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"nodes\":[{\"id\":\"U1\",\"type\":\"user\",\"label\":\"U1\",\"properties\":{\"timestamp\":\"not-a-timestamp\"}}],\"edges\":[]}"))
                .andExpect(status().isBadRequest());

        // Analytics exposes inDegree and outDegree
        mockMvc.perform(get("/admin/fraud-network/analytics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.topDegreeEntities[0].inDegree").exists())
                .andExpect(jsonPath("$.data.topDegreeEntities[0].outDegree").exists());

        // Timeline event integrity: investigationId, actorType, and invalid relationshipId rejection
        MvcResult created = mockMvc.perform(post("/admin/fraud-network/investigations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Sprint 64 Integrity\",\"description\":\"Verify timeline fields\",\"primaryEntityId\":\"USER-108\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeline[0].investigationId").isNotEmpty())
                .andExpect(jsonPath("$.data.timeline[0].actorType").value("ADMIN"))
                .andReturn();

        JsonNode root = objectMapper.readTree(created.getResponse().getContentAsString());
        String invId = root.path("data").path("id").asText();

        // Valid relationshipId E-043 accepted
        mockMvc.perform(post("/admin/fraud-network/investigations/" + invId + "/timeline")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventType\":\"RELATIONSHIP_EXAMINED\",\"entityId\":\"USER-108\",\"relationshipId\":\"E-043\",\"description\":\"Verified E-043\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeline[1].relationshipId").value("E-043"));

        // Nonexistent relationshipId rejected with 404
        mockMvc.perform(post("/admin/fraud-network/investigations/" + invId + "/timeline")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventType\":\"RELATIONSHIP_EXAMINED\",\"entityId\":\"USER-108\",\"relationshipId\":\"E-9999\",\"description\":\"Bad edge\"}"))
                .andExpect(status().isNotFound());
    }
}
