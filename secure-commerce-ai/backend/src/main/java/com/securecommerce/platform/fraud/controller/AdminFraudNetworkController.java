package com.securecommerce.platform.fraud.controller;

import com.securecommerce.platform.common.ApiResponse;
import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.*;
import com.securecommerce.platform.fraud.service.AdminFraudNetworkService;
import com.securecommerce.platform.fraud.service.LiveFraudEvidenceProjectionService;
import com.securecommerce.platform.fraud.service.LiveFraudEvidenceProjectionService.LiveFraudEvidenceProjectionResponse;
import com.securecommerce.platform.user.entity.User;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.Arrays;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Admin-only Fraud Network Intelligence controller serving strictly synthetic/demo data.
 */
@RestController
@RequestMapping("/admin/fraud-network")
@RequiredArgsConstructor
@PreAuthorize("hasRole('ADMIN')")
public class AdminFraudNetworkController {

    private final AdminFraudNetworkService fraudNetworkService;
    private final LiveFraudEvidenceProjectionService liveFraudEvidenceProjectionService;

    @GetMapping("/live-evidence")
    public ResponseEntity<ApiResponse<LiveFraudEvidenceProjectionResponse>> getLiveEvidence(
            @RequestParam(required = false) Integer limit
    ) {
        return ResponseEntity.ok(ApiResponse.success("Live fraud evidence projection retrieved",
                liveFraudEvidenceProjectionService.projectRecentEvidence(limit)));
    }

    @GetMapping("/live-evidence/alerts/{alertId}")
    public ResponseEntity<ApiResponse<LiveFraudEvidenceProjectionResponse>> getLiveAlertEvidence(
            @PathVariable Long alertId
    ) {
        return ResponseEntity.ok(ApiResponse.success("Live alert evidence projection retrieved",
                liveFraudEvidenceProjectionService.projectAlertEvidence(alertId)));
    }

    @GetMapping("/summary")
    public ResponseEntity<ApiResponse<FraudNetworkSummaryResponse>> getSummary() {
        return ResponseEntity.ok(ApiResponse.success("Synthetic fraud network summary retrieved", fraudNetworkService.getSummary()));
    }

    @GetMapping("/graph")
    public ResponseEntity<ApiResponse<FraudNetworkGraphResponse>> getGraph(
            @RequestParam(required = false) String entityTypes,
            @RequestParam(required = false) String relationshipTypes,
            @RequestParam(required = false) Integer limit
    ) {
        Set<String> eTypes = parseCsvSet(entityTypes);
        Set<String> rTypes = parseCsvSet(relationshipTypes);
        return ResponseEntity.ok(ApiResponse.success("Synthetic fraud network graph retrieved",
                fraudNetworkService.getGraph(eTypes, rTypes, limit)));
    }

    @GetMapping("/search")
    public ResponseEntity<ApiResponse<List<GraphNodeDto>>> search(
            @RequestParam("q") String q,
            @AuthenticationPrincipal User adminUser
    ) {
        String actor = adminUser != null ? adminUser.getEmail() : "admin";
        return ResponseEntity.ok(ApiResponse.success("Synthetic entities matched", fraudNetworkService.searchEntities(q, actor)));
    }

    @GetMapping("/entities/{entityId}")
    public ResponseEntity<ApiResponse<EntityDetailsResponse>> getEntityDetails(@PathVariable String entityId) {
        return ResponseEntity.ok(ApiResponse.success("Synthetic entity details retrieved", fraudNetworkService.getEntityDetails(entityId)));
    }

    @GetMapping("/entities/{entityId}/neighbors")
    public ResponseEntity<ApiResponse<FraudNetworkGraphResponse>> getNeighbors(
            @PathVariable String entityId,
            @RequestParam(defaultValue = "1") int depth,
            @AuthenticationPrincipal User adminUser
    ) {
        String actor = adminUser != null ? adminUser.getEmail() : "admin";
        return ResponseEntity.ok(ApiResponse.success("Synthetic neighbors retrieved",
                fraudNetworkService.getNeighbors(entityId, depth, actor)));
    }

    @GetMapping("/clusters")
    public ResponseEntity<ApiResponse<ClusterDiscoveryResponse>> getClusters() {
        return ResponseEntity.ok(ApiResponse.success("Synthetic clusters discovered", fraudNetworkService.discoverClusters()));
    }

    @GetMapping("/analytics")
    public ResponseEntity<ApiResponse<GraphAnalyticsResponse>> getAnalytics() {
        return ResponseEntity.ok(ApiResponse.success("Synthetic graph analytics computed", fraudNetworkService.getAnalytics()));
    }

    @GetMapping("/path")
    public ResponseEntity<ApiResponse<GraphPathResponse>> findPath(
            @RequestParam("source") String source,
            @RequestParam("target") String target,
            @RequestParam(defaultValue = "UNDIRECTED") String mode
    ) {
        return ResponseEntity.ok(ApiResponse.success("Synthetic graph path evaluated",
                fraudNetworkService.findShortestPath(source, target, mode)));
    }

    @PostMapping("/validate")
    public ResponseEntity<ApiResponse<GraphValidationResult>> validateGraph(@RequestBody ValidateGraphPayloadRequest request) {
        return ResponseEntity.ok(ApiResponse.success("Graph payload validated", fraudNetworkService.validatePayload(request)));
    }

    @GetMapping("/investigations")
    public ResponseEntity<ApiResponse<List<InvestigationDto>>> listInvestigations() {
        return ResponseEntity.ok(ApiResponse.success("Demo investigations retrieved", fraudNetworkService.listInvestigations()));
    }

    @PostMapping("/investigations")
    public ResponseEntity<ApiResponse<InvestigationDto>> createInvestigation(
            @Valid @RequestBody CreateInvestigationRequest request,
            @AuthenticationPrincipal User adminUser
    ) {
        String actor = adminUser != null ? adminUser.getEmail() : "admin";
        return ResponseEntity.ok(ApiResponse.success("Demo investigation created",
                fraudNetworkService.createInvestigation(request, actor)));
    }

    @PatchMapping("/investigations/{id}/status")
    public ResponseEntity<ApiResponse<InvestigationDto>> updateStatus(
            @PathVariable String id,
            @Valid @RequestBody UpdateInvestigationStatusRequest request,
            @AuthenticationPrincipal User adminUser
    ) {
        String actor = adminUser != null ? adminUser.getEmail() : "admin";
        return ResponseEntity.ok(ApiResponse.success("Demo investigation status updated",
                fraudNetworkService.updateInvestigationStatus(id, request, actor)));
    }

    @PostMapping("/investigations/{id}/notes")
    public ResponseEntity<ApiResponse<InvestigationDto>> addNote(
            @PathVariable String id,
            @Valid @RequestBody AddInvestigationNoteRequest request,
            @AuthenticationPrincipal User adminUser
    ) {
        String actor = adminUser != null ? adminUser.getEmail() : "admin";
        return ResponseEntity.ok(ApiResponse.success("Demo investigation note added",
                fraudNetworkService.addInvestigationNote(id, request, actor)));
    }

    @PostMapping("/investigations/{id}/timeline")
    public ResponseEntity<ApiResponse<InvestigationDto>> addTimelineEvent(
            @PathVariable String id,
            @Valid @RequestBody AddTimelineEventRequest request,
            @AuthenticationPrincipal User adminUser
    ) {
        String actor = adminUser != null ? adminUser.getEmail() : "admin";
        return ResponseEntity.ok(ApiResponse.success("Demo investigation timeline event added",
                fraudNetworkService.addTimelineEvent(id, request, actor)));
    }

    private Set<String> parseCsvSet(String csv) {
        if (csv == null || csv.isBlank()) return Set.of();
        return Arrays.stream(csv.split(","))
                .map(String::trim)
                .filter(s -> !s.isEmpty())
                .collect(Collectors.toSet());
    }
}
