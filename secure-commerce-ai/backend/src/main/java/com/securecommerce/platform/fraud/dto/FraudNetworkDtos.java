package com.securecommerce.platform.fraud.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

import java.time.Instant;
import java.util.List;
import java.util.Map;

public final class FraudNetworkDtos {

    private FraudNetworkDtos() {
    }

    public record GraphNodeDto(
            String id,
            String type,
            String label,
            Map<String, Object> properties
    ) {
    }

    public record GraphEdgeDto(
            String id,
            String source,
            String target,
            String type,
            Map<String, Object> properties
    ) {
    }

    public record GraphMetadataDto(
            String generatedAt,
            long seed,
            boolean bounded,
            int maxNodes,
            int maxEdges,
            int maxDepth
    ) {
    }

    public record FraudNetworkGraphResponse(
            String source,
            List<GraphNodeDto> nodes,
            List<GraphEdgeDto> edges,
            GraphMetadataDto metadata
    ) {
    }

    public record FraudNetworkSummaryResponse(
            String source,
            long seed,
            int totalEntities,
            int totalRelationships,
            int totalInvestigations,
            Map<String, Integer> entitiesByType,
            Map<String, Integer> relationshipsByType,
            boolean mlScoringEnabled,
            String persistenceMode,
            String disclaimer
    ) {
    }

    public record EntityDetailsResponse(
            String source,
            GraphNodeDto entity,
            int connectionCount,
            Map<String, List<GraphNodeDto>> connectedByType,
            List<GraphEdgeDto> incidentEdges
    ) {
    }

    public record ClusterDto(
            String clusterId,
            int nodeCount,
            int edgeCount,
            double density,
            boolean isolated,
            List<String> nodeIds,
            List<String> edgeIds,
            Map<String, Integer> entitiesByType,
            Map<String, Integer> relationshipsByType
    ) {
    }

    public record ClusterDiscoveryResponse(
            String source,
            int clusterCount,
            List<ClusterDto> clusters,
            String disclaimer
    ) {
    }

    public record DegreeEntityDto(
            String id,
            String type,
            String label,
            int degree,
            int inDegree,
            int outDegree,
            double degreeCentrality,
            double betweennessCentrality
    ) {
    }

    public record GraphAnalyticsResponse(
            String source,
            int totalNodes,
            int totalEdges,
            int connectedComponents,
            int isolatedNodeCount,
            double graphDensity,
            double averageDegree,
            Map<Integer, Integer> degreeDistribution,
            Map<String, Integer> entitiesByType,
            Map<String, Integer> relationshipsByType,
            List<DegreeEntityDto> topDegreeEntities,
            boolean bounded
    ) {
    }

    public record PathStepDto(
            String fromId,
            String edgeId,
            String relationshipType,
            String direction,
            String toId
    ) {
    }

    public record GraphPathResponse(
            String source,
            String startEntityId,
            String targetEntityId,
            String traversalMode,
            boolean found,
            int pathLength,
            List<String> pathNodeIds,
            List<String> pathEdgeIds,
            List<PathStepDto> steps,
            String disclaimer
    ) {
    }

    public record InvestigationNoteDto(
            String id,
            String author,
            String content,
            String createdAt
    ) {
    }

    public record InvestigationTimelineEventDto(
            String id,
            String investigationId,
            String timestamp,
            String eventType,
            String actorType,
            String entityId,
            String relationshipId,
            String actor,
            String description,
            String source
    ) {
    }

    public record InvestigationDto(
            String id,
            String title,
            String description,
            String primaryEntityId,
            List<String> relatedEntityIds,
            String status,
            String createdAt,
            String updatedAt,
            List<InvestigationNoteDto> notes,
            List<InvestigationTimelineEventDto> timeline,
            String source
    ) {
    }

    public record CreateInvestigationRequest(
            @NotBlank @Size(max = 120) String title,
            @NotBlank @Size(max = 1000) String description,
            @NotBlank @Size(max = 64) String primaryEntityId,
            List<String> relatedEntityIds
    ) {
    }

    public record UpdateInvestigationStatusRequest(
            @NotBlank @Size(max = 32) String status
    ) {
    }

    public record AddInvestigationNoteRequest(
            @NotBlank @Size(max = 500) String content
    ) {
    }

    public record AddTimelineEventRequest(
            @NotBlank @Size(max = 48) String eventType,
            @Size(max = 64) String entityId,
            @Size(max = 64) String relationshipId,
            @NotBlank @Size(max = 300) String description
    ) {
    }

    public record ValidateGraphPayloadRequest(
            List<GraphNodeDto> nodes,
            List<GraphEdgeDto> edges
    ) {
    }

    public record GraphValidationResult(
            boolean valid,
            int nodeCount,
            int edgeCount,
            List<String> errors,
            String checkedAt
    ) {
        public static GraphValidationResult ok(int nodeCount, int edgeCount) {
            return new GraphValidationResult(true, nodeCount, edgeCount, List.of(), Instant.now().toString());
        }
    }
}
