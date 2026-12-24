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
class Sprint63FraudNetworkIntegrationTest {

    @Autowired private MockMvc mockMvc;
    @Autowired private ObjectMapper objectMapper;

    @Test
    @WithMockUser(username = "customer@shopivo.test", roles = "CUSTOMER")
    void nonAdminRejectedFromSprint63Endpoints() throws Exception {
        mockMvc.perform(get("/admin/fraud-network/clusters")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud-network/analytics")).andExpect(status().isForbidden());
        mockMvc.perform(get("/admin/fraud-network/path").param("source", "USER-108").param("target", "PAY-805"))
                .andExpect(status().isForbidden());
    }

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void clustersAnalyticsMultiHopAndPathWork() throws Exception {
        // Clusters
        mockMvc.perform(get("/admin/fraud-network/clusters"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"))
                .andExpect(jsonPath("$.data.clusterCount", greaterThanOrEqualTo(5)))
                .andExpect(jsonPath("$.data.clusters[0].nodeCount", greaterThanOrEqualTo(5)));

        // Analytics
        mockMvc.perform(get("/admin/fraud-network/analytics"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.source").value("SYNTHETIC_DEMO"))
                .andExpect(jsonPath("$.data.isolatedNodeCount", greaterThanOrEqualTo(2)))
                .andExpect(jsonPath("$.data.topDegreeEntities", not(empty())))
                .andExpect(jsonPath("$.data.bounded").value(true));

        // 2-hop expansion
        mockMvc.perform(get("/admin/fraud-network/entities/USER-112/neighbors").param("depth", "2"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nodes", hasSize(greaterThanOrEqualTo(3))));

        // Multi-hop path found (USER-112 -> USER-113 across 6 hops)
        mockMvc.perform(get("/admin/fraud-network/path").param("source", "USER-112").param("target", "USER-113"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.found").value(true))
                .andExpect(jsonPath("$.data.pathLength").value(6))
                .andExpect(jsonPath("$.data.steps", hasSize(6)));

        // No-path state (isolated USER-111 -> USER-108)
        mockMvc.perform(get("/admin/fraud-network/path").param("source", "USER-111").param("target", "USER-108"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.found").value(false))
                .andExpect(jsonPath("$.data.pathNodeIds", empty()));

        // Invalid entity in path
        mockMvc.perform(get("/admin/fraud-network/path").param("source", "USER-9999").param("target", "USER-108"))
                .andExpect(status().isNotFound());
    }

    @Test
    @WithMockUser(username = "admin@shopivo.test", roles = "ADMIN")
    void investigationTimelineEventsRecordedAndValidated() throws Exception {
        MvcResult created = mockMvc.perform(post("/admin/fraud-network/investigations")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"title\":\"Sprint 63 Timeline Check\",\"description\":\"Testing timeline\",\"primaryEntityId\":\"USER-112\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeline", hasSize(1)))
                .andReturn();

        JsonNode root = objectMapper.readTree(created.getResponse().getContentAsString());
        String invId = root.path("data").path("id").asText();

        mockMvc.perform(post("/admin/fraud-network/investigations/" + invId + "/timeline")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventType\":\"PATH_EXAMINED\",\"entityId\":\"USER-112\",\"description\":\"Checked 6-hop bridge to USER-113\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.timeline", hasSize(2)))
                .andExpect(jsonPath("$.data.timeline[1].eventType").value("PATH_EXAMINED"));

        mockMvc.perform(post("/admin/fraud-network/investigations/" + invId + "/timeline")
                .contentType(MediaType.APPLICATION_JSON)
                .content("{\"eventType\":\"INVALID_EVENT\",\"description\":\"Should fail\"}"))
                .andExpect(status().isBadRequest());
    }
}
