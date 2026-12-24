package com.securecommerce.platform.fraud.service;

import com.securecommerce.platform.fraud.dto.FraudNetworkDtos.*;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.web.server.ResponseStatusException;

import java.time.Instant;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.stream.Collectors;

/**
 * Isolated, deterministic, synthetic/demo Fraud Network Intelligence service.
 *
 * GOVERNANCE:
 * - Zero database or JPA repository dependencies (never touches production securecommerce DB).
 * - Zero ML model inference (ML scoring remains disabled; rule engine remains authoritative).
 * - In-memory demo investigation & timeline store (resets on application restart).
 */
@Service
@Slf4j
public class AdminFraudNetworkService {

    public static final String SOURCE_SYNTHETIC_DEMO = "SYNTHETIC_DEMO";
    public static final long DATASET_SEED = 6201L;
    public static final int MAX_NODES = 150;
    public static final int MAX_EDGES = 300;
    public static final int MAX_DEPTH = 2;
    public static final int MAX_SEARCH_RESULTS = 25;
    public static final int MAX_QUERY_LENGTH = 64;

    public static final Set<String> VALID_ENTITY_TYPES = Set.of(
            "user", "seller", "order", "product", "device", "ip", "address", "payment"
    );

    public static final Set<String> VALID_RELATIONSHIP_TYPES = Set.of(
            "placed", "contains", "owns", "paid_by", "uses_device", "uses_ip", "ships_to", "reviewed"
    );

    public static final Set<String> VALID_INVESTIGATION_STATUSES = Set.of(
            "OPEN", "UNDER_REVIEW", "EVIDENCE_COLLECTED", "ESCALATED", "RESOLVED", "CLOSED"
    );

    public static final Set<String> VALID_TIMELINE_EVENT_TYPES = Set.of(
            "INVESTIGATION_CREATED", "ENTITY_ADDED", "ENTITY_EXAMINED",
            "RELATIONSHIP_EXAMINED", "EVIDENCE_NOTE_ADDED", "STATUS_CHANGED",
            "CLUSTER_EXAMINED", "PATH_EXAMINED"
    );

    private static final String DISCLAIMER =
            "This graph contains synthetic research/demo data. Relationships do not establish fraud. " +
            "No automated enforcement decisions are made from this visualization.";

    private static final String CLUSTER_DISCLAIMER =
            "Clusters represent connected entities in the synthetic graph. Connectivity alone does not establish fraud.";

    private static final String PATH_DISCLAIMER =
            "Paths are derived from synthetic graph relationships. Path existence does not establish suspicious intent.";

    private final ObjectProvider<ResearchSecurityService> researchSecurityServiceProvider;
    private final Map<String, GraphNodeDto> nodesById = new LinkedHashMap<>();
    private final List<GraphEdgeDto> allEdges = new ArrayList<>();
    private final Map<String, InvestigationDto> investigations = new ConcurrentHashMap<>();
    private final AtomicInteger investigationSeq = new AtomicInteger(100);
    private final AtomicInteger noteSeq = new AtomicInteger(1);
    private final AtomicInteger timelineSeq = new AtomicInteger(1);

    public AdminFraudNetworkService(ObjectProvider<ResearchSecurityService> researchSecurityServiceProvider) {
        this.researchSecurityServiceProvider = researchSecurityServiceProvider;
        buildDeterministicSyntheticDataset();
        seedDemoInvestigations();
    }

    public FraudNetworkSummaryResponse getSummary() {
        Map<String, Integer> entitiesByType = countEntitiesByType(nodesById.values());
        Map<String, Integer> relationshipsByType = countEdgesByType(allEdges);

        return new FraudNetworkSummaryResponse(
                SOURCE_SYNTHETIC_DEMO,
                DATASET_SEED,
                nodesById.size(),
                allEdges.size(),
                investigations.size(),
                entitiesByType,
                relationshipsByType,
                false,
                "IN_MEMORY_DEMO",
                DISCLAIMER
        );
    }

    public FraudNetworkGraphResponse getGraph(Set<String> entityTypes, Set<String> relationshipTypes, Integer limit) {
        int boundedLimit = limit == null ? MAX_NODES : Math.max(1, Math.min(limit, MAX_NODES));
        Set<String> activeEntityTypes = (entityTypes == null || entityTypes.isEmpty()) ? VALID_ENTITY_TYPES : entityTypes;
        Set<String> activeRelTypes = (relationshipTypes == null || relationshipTypes.isEmpty()) ? VALID_RELATIONSHIP_TYPES : relationshipTypes;

        validateFilterSets(activeEntityTypes, activeRelTypes);

        List<GraphNodeDto> filteredNodes = nodesById.values().stream()
                .filter(n -> activeEntityTypes.contains(n.type()))
                .limit(boundedLimit)
                .toList();

        Set<String> visibleIds = filteredNodes.stream().map(GraphNodeDto::id).collect(Collectors.toSet());

        List<GraphEdgeDto> filteredEdges = allEdges.stream()
                .filter(e -> activeRelTypes.contains(e.type()))
                .filter(e -> visibleIds.contains(e.source()) && visibleIds.contains(e.target()))
                .limit(MAX_EDGES)
                .toList();

        return new FraudNetworkGraphResponse(
                SOURCE_SYNTHETIC_DEMO,
                filteredNodes,
                filteredEdges,
                new GraphMetadataDto(Instant.now().toString(), DATASET_SEED, true, MAX_NODES, MAX_EDGES, MAX_DEPTH)
        );
    }

    public List<GraphNodeDto> searchEntities(String query, String actor) {
        if (query == null || query.isBlank()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search query must not be empty");
        }
        String trimmed = query.trim();
        if (trimmed.length() > MAX_QUERY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search query exceeds maximum length of " + MAX_QUERY_LENGTH);
        }
        if (!trimmed.matches("^[A-Za-z0-9_\\-\\.\\s:]+$")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Search query contains invalid characters");
        }

        String qLower = trimmed.toLowerCase(Locale.ROOT);
        List<GraphNodeDto> results = nodesById.values().stream()
                .filter(n -> n.id().toLowerCase(Locale.ROOT).contains(qLower)
                        || n.label().toLowerCase(Locale.ROOT).contains(qLower)
                        || n.type().toLowerCase(Locale.ROOT).contains(qLower))
                .limit(MAX_SEARCH_RESULTS)
                .toList();

        auditAdminAction("FRAUD_NETWORK_SEARCH", actor, "query=" + trimmed + ",matches=" + results.size());
        return results;
    }

    public EntityDetailsResponse getEntityDetails(String entityId) {
        GraphNodeDto entity = requireEntity(entityId);
        List<GraphEdgeDto> incident = allEdges.stream()
                .filter(e -> e.source().equals(entity.id()) || e.target().equals(entity.id()))
                .toList();

        Map<String, List<GraphNodeDto>> byType = new LinkedHashMap<>();
        Set<String> seenNeighbors = new HashSet<>();
        for (GraphEdgeDto e : incident) {
            String otherId = e.source().equals(entity.id()) ? e.target() : e.source();
            if (seenNeighbors.add(otherId)) {
                GraphNodeDto other = nodesById.get(otherId);
                if (other != null) {
                    byType.computeIfAbsent(other.type(), k -> new ArrayList<>()).add(other);
                }
            }
        }

        return new EntityDetailsResponse(
                SOURCE_SYNTHETIC_DEMO,
                entity,
                incident.size(),
                byType,
                incident
        );
    }

    public FraudNetworkGraphResponse getNeighbors(String entityId, int depth, String actor) {
        GraphNodeDto root = requireEntity(entityId);
        if (depth < 1 || depth > MAX_DEPTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Expansion depth must be between 1 and " + MAX_DEPTH);
        }

        Set<String> visitedNodeIds = new LinkedHashSet<>();
        visitedNodeIds.add(root.id());
        Set<String> frontier = Set.of(root.id());

        for (int d = 0; d < depth; d++) {
            Set<String> nextFrontier = new LinkedHashSet<>();
            for (GraphEdgeDto e : allEdges) {
                if (frontier.contains(e.source()) && visitedNodeIds.size() < MAX_NODES) {
                    if (visitedNodeIds.add(e.target())) nextFrontier.add(e.target());
                } else if (frontier.contains(e.target()) && visitedNodeIds.size() < MAX_NODES) {
                    if (visitedNodeIds.add(e.source())) nextFrontier.add(e.source());
                }
            }
            frontier = nextFrontier;
            if (frontier.isEmpty() || visitedNodeIds.size() >= MAX_NODES) break;
        }

        List<GraphNodeDto> nodes = visitedNodeIds.stream().map(nodesById::get).filter(Objects::nonNull).toList();
        List<GraphEdgeDto> edges = allEdges.stream()
                .filter(e -> visitedNodeIds.contains(e.source()) && visitedNodeIds.contains(e.target()))
                .limit(MAX_EDGES)
                .toList();

        auditAdminAction("FRAUD_NETWORK_EXPAND", actor, "entityId=" + root.id() + ",depth=" + depth + ",nodes=" + nodes.size());

        return new FraudNetworkGraphResponse(
                SOURCE_SYNTHETIC_DEMO,
                nodes,
                edges,
                new GraphMetadataDto(Instant.now().toString(), DATASET_SEED, true, MAX_NODES, MAX_EDGES, MAX_DEPTH)
        );
    }

    public ClusterDiscoveryResponse discoverClusters() {
        Map<String, List<GraphEdgeDto>> adj = buildAdjacencyMap();
        Set<String> visited = new HashSet<>();
        List<ClusterDto> clusters = new ArrayList<>();
        int idx = 1;

        for (String startId : nodesById.keySet()) {
            if (visited.contains(startId)) continue;
            List<String> compNodes = new ArrayList<>();
            Queue<String> q = new ArrayDeque<>();
            q.add(startId);
            visited.add(startId);

            while (!q.isEmpty()) {
                String curr = q.poll();
                compNodes.add(curr);
                for (GraphEdgeDto e : adj.getOrDefault(curr, List.of())) {
                    String other = e.source().equals(curr) ? e.target() : e.source();
                    if (visited.add(other)) {
                        q.add(other);
                    }
                }
            }

            Set<String> compSet = new HashSet<>(compNodes);
            List<GraphEdgeDto> compEdges = allEdges.stream()
                    .filter(e -> compSet.contains(e.source()) && compSet.contains(e.target()))
                    .toList();
            List<GraphNodeDto> nodeObjs = compNodes.stream().map(nodesById::get).toList();

            int n = compNodes.size();
            int m = compEdges.size();
            double density = n > 1 ? Math.round(((2.0 * m) / (n * (n - 1.0))) * 10000.0) / 10000.0 : 0.0;

            clusters.add(new ClusterDto(
                    "CLUSTER-" + idx++,
                    n,
                    m,
                    density,
                    n == 1 && m == 0,
                    List.copyOf(compNodes),
                    compEdges.stream().map(GraphEdgeDto::id).toList(),
                    countEntitiesByType(nodeObjs),
                    countEdgesByType(compEdges)
            ));
        }

        clusters.sort(Comparator.comparingInt(ClusterDto::nodeCount).reversed());
        return new ClusterDiscoveryResponse(SOURCE_SYNTHETIC_DEMO, clusters.size(), clusters, CLUSTER_DISCLAIMER);
    }

    public GraphAnalyticsResponse getAnalytics() {
        ClusterDiscoveryResponse clusterResp = discoverClusters();
        int n = nodesById.size();
        int m = allEdges.size();
        double density = n > 1 ? Math.round(((2.0 * m) / (n * (n - 1.0))) * 10000.0) / 10000.0 : 0.0;

        Map<String, Integer> degrees = new LinkedHashMap<>();
        Map<String, Integer> inDegrees = new LinkedHashMap<>();
        Map<String, Integer> outDegrees = new LinkedHashMap<>();
        for (String id : nodesById.keySet()) {
            degrees.put(id, 0);
            inDegrees.put(id, 0);
            outDegrees.put(id, 0);
        }
        for (GraphEdgeDto e : allEdges) {
            degrees.merge(e.source(), 1, Integer::sum);
            degrees.merge(e.target(), 1, Integer::sum);
            outDegrees.merge(e.source(), 1, Integer::sum);
            inDegrees.merge(e.target(), 1, Integer::sum);
        }

        Map<Integer, Integer> degDist = new TreeMap<>();
        int isolatedCount = 0;
        for (int deg : degrees.values()) {
            degDist.merge(deg, 1, Integer::sum);
            if (deg == 0) isolatedCount++;
        }

        double avgDegree = n > 0 ? Math.round(((2.0 * m) / n) * 100.0) / 100.0 : 0.0;
        Map<String, Double> betweenness = computeBoundedBetweenness(buildAdjacencyMap());

        List<DegreeEntityDto> topEntities = nodesById.values().stream()
                .map(node -> {
                    int deg = degrees.getOrDefault(node.id(), 0);
                    int inDeg = inDegrees.getOrDefault(node.id(), 0);
                    int outDeg = outDegrees.getOrDefault(node.id(), 0);
                    double dc = n > 1 ? Math.round((deg / (double) (n - 1)) * 10000.0) / 10000.0 : 0.0;
                    double bc = Math.round(betweenness.getOrDefault(node.id(), 0.0) * 10000.0) / 10000.0;
                    return new DegreeEntityDto(node.id(), node.type(), node.label(), deg, inDeg, outDeg, dc, bc);
                })
                .sorted(Comparator.comparingInt(DegreeEntityDto::degree).reversed())
                .limit(10)
                .toList();

        return new GraphAnalyticsResponse(
                SOURCE_SYNTHETIC_DEMO,
                n,
                m,
                clusterResp.clusterCount(),
                isolatedCount,
                density,
                avgDegree,
                degDist,
                countEntitiesByType(nodesById.values()),
                countEdgesByType(allEdges),
                topEntities,
                true
        );
    }

    public GraphPathResponse findShortestPath(String sourceId, String targetId) {
        return findShortestPath(sourceId, targetId, "UNDIRECTED");
    }

    public GraphPathResponse findShortestPath(String sourceId, String targetId, String mode) {
        GraphNodeDto start = requireEntity(sourceId);
        GraphNodeDto target = requireEntity(targetId);
        String traversalMode = mode == null ? "UNDIRECTED" : mode.trim().toUpperCase(Locale.ROOT);
        if (!traversalMode.equals("DIRECTED") && !traversalMode.equals("UNDIRECTED")) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid traversal mode: " + traversalMode);
        }

        if (start.id().equals(target.id())) {
            return new GraphPathResponse(
                    SOURCE_SYNTHETIC_DEMO, start.id(), target.id(), traversalMode, true, 0,
                    List.of(start.id()), List.of(), List.of(), PATH_DISCLAIMER
            );
        }

        Map<String, List<GraphEdgeDto>> adj = buildAdjacencyMap();
        Map<String, String> prevNode = new HashMap<>();
        Map<String, GraphEdgeDto> prevEdge = new HashMap<>();
        Map<String, String> prevDir = new HashMap<>();
        Queue<String> queue = new ArrayDeque<>();
        Set<String> visited = new HashSet<>();

        queue.add(start.id());
        visited.add(start.id());
        boolean found = false;

        while (!queue.isEmpty() && !found) {
            String curr = queue.poll();
            for (GraphEdgeDto e : adj.getOrDefault(curr, List.of())) {
                boolean isForward = e.source().equals(curr);
                if (traversalMode.equals("DIRECTED") && !isForward) {
                    continue;
                }
                String next = isForward ? e.target() : e.source();
                if (visited.add(next)) {
                    prevNode.put(next, curr);
                    prevEdge.put(next, e);
                    prevDir.put(next, isForward ? "FORWARD" : "REVERSE");
                    if (next.equals(target.id())) {
                        found = true;
                        break;
                    }
                    queue.add(next);
                }
            }
        }

        if (!found) {
            return new GraphPathResponse(
                    SOURCE_SYNTHETIC_DEMO, start.id(), target.id(), traversalMode, false, 0,
                    List.of(), List.of(), List.of(), PATH_DISCLAIMER
            );
        }

        List<String> nodePath = new ArrayList<>();
        List<String> edgePath = new ArrayList<>();
        List<PathStepDto> steps = new ArrayList<>();
        String curr = target.id();
        while (!curr.equals(start.id())) {
            nodePath.add(curr);
            String parent = prevNode.get(curr);
            GraphEdgeDto edge = prevEdge.get(curr);
            String dir = prevDir.get(curr);
            edgePath.add(edge.id());
            steps.add(new PathStepDto(parent, edge.id(), edge.type(), dir, curr));
            curr = parent;
        }
        nodePath.add(start.id());
        Collections.reverse(nodePath);
        Collections.reverse(edgePath);
        Collections.reverse(steps);

        return new GraphPathResponse(
                SOURCE_SYNTHETIC_DEMO, start.id(), target.id(), traversalMode, true, edgePath.size(),
                nodePath, edgePath, steps, PATH_DISCLAIMER
        );
    }

    public GraphValidationResult validatePayload(ValidateGraphPayloadRequest req) {
        List<GraphNodeDto> nodes = req.nodes() == null ? List.of() : req.nodes();
        List<GraphEdgeDto> edges = req.edges() == null ? List.of() : req.edges();
        List<String> errors = new ArrayList<>();

        if (nodes.size() > MAX_NODES) {
            errors.add("Node count " + nodes.size() + " exceeds MAX_NODES (" + MAX_NODES + ")");
        }
        if (edges.size() > MAX_EDGES) {
            errors.add("Edge count " + edges.size() + " exceeds MAX_EDGES (" + MAX_EDGES + ")");
        }

        Set<String> nodeIds = new HashSet<>();
        for (GraphNodeDto n : nodes) {
            if (n.id() == null || n.id().isBlank()) {
                errors.add("Node ID must not be blank");
            } else if (!nodeIds.add(n.id())) {
                errors.add("Duplicate node ID: " + n.id());
            }
            if (n.type() == null || !VALID_ENTITY_TYPES.contains(n.type())) {
                errors.add("Invalid entity type: " + n.type());
            }
            validatePropertiesMap("Node " + n.id(), n.properties(), errors);
        }

        Set<String> edgeIds = new HashSet<>();
        for (GraphEdgeDto e : edges) {
            if (e.id() == null || e.id().isBlank()) {
                errors.add("Edge ID must not be blank");
            } else if (!edgeIds.add(e.id())) {
                errors.add("Duplicate edge ID: " + e.id());
            }
            if (e.type() == null || !VALID_RELATIONSHIP_TYPES.contains(e.type())) {
                errors.add("Invalid relationship type: " + e.type());
            }
            if (!nodeIds.contains(e.source()) || !nodeIds.contains(e.target())) {
                errors.add("Edge " + e.id() + " references missing endpoint(s): " + e.source() + " -> " + e.target());
            }
            validatePropertiesMap("Edge " + e.id(), e.properties(), errors);
        }

        if (!errors.isEmpty()) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, String.join("; ", errors));
        }
        return GraphValidationResult.ok(nodes.size(), edges.size());
    }

    private void validatePropertiesMap(String owner, Map<String, Object> props, List<String> errors) {
        if (props == null) return;
        for (Map.Entry<String, Object> entry : props.entrySet()) {
            Object val = entry.getValue();
            if (val instanceof Number num) {
                double d = num.doubleValue();
                if (Double.isNaN(d) || Double.isInfinite(d)) {
                    errors.add(owner + " has non-finite numeric attribute: " + entry.getKey());
                }
            }
            if ("direction".equals(entry.getKey()) && val != null) {
                String dir = val.toString().toUpperCase(Locale.ROOT);
                if (!dir.equals("FORWARD") && !dir.equals("REVERSE")) {
                    errors.add(owner + " has invalid direction: " + val);
                }
            }
            if ("timestamp".equals(entry.getKey()) && val != null) {
                try {
                    Instant.parse(val.toString());
                } catch (Exception ex) {
                    errors.add(owner + " has invalid ISO-8601 timestamp: " + val);
                }
            }
        }
    }

    public List<InvestigationDto> listInvestigations() {
        return investigations.values().stream()
                .sorted(Comparator.comparing(InvestigationDto::updatedAt).reversed())
                .toList();
    }

    public InvestigationDto createInvestigation(CreateInvestigationRequest req, String actor) {
        requireEntity(req.primaryEntityId());
        List<String> related = new ArrayList<>();
        if (req.relatedEntityIds() != null) {
            for (String relId : req.relatedEntityIds()) {
                if (relId != null && !relId.isBlank()) {
                    requireEntity(relId.trim());
                    if (!related.contains(relId.trim())) related.add(relId.trim());
                }
            }
        }

        String id = "INV-" + investigationSeq.incrementAndGet();
        String now = Instant.now().toString();
        String actorName = actor != null ? actor : "admin";
        InvestigationDto inv = new InvestigationDto(
                id,
                req.title().trim(),
                req.description().trim(),
                req.primaryEntityId().trim(),
                related,
                "OPEN",
                now,
                now,
                List.of(new InvestigationNoteDto("NOTE-" + noteSeq.getAndIncrement(), actorName, "Synthetic demo investigation opened.", now)),
                List.of(new InvestigationTimelineEventDto(
                        "EVT-" + timelineSeq.getAndIncrement(), id, now, "INVESTIGATION_CREATED",
                        "ADMIN", req.primaryEntityId().trim(), null, actorName,
                        "Created synthetic investigation " + id, SOURCE_SYNTHETIC_DEMO)),
                SOURCE_SYNTHETIC_DEMO
        );
        investigations.put(id, inv);
        auditAdminAction("FRAUD_NETWORK_INV_CREATE", actorName, "id=" + id + ",entity=" + inv.primaryEntityId());
        return inv;
    }

    public InvestigationDto updateInvestigationStatus(String id, UpdateInvestigationStatusRequest req, String actor) {
        InvestigationDto existing = investigations.get(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Investigation not found: " + id);
        }
        String nextStatus = req.status().trim().toUpperCase(Locale.ROOT);
        if (!VALID_INVESTIGATION_STATUSES.contains(nextStatus)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid investigation status: " + nextStatus);
        }
        String now = Instant.now().toString();
        String actorName = actor != null ? actor : "admin";
        List<InvestigationTimelineEventDto> nextTimeline = new ArrayList<>(existing.timeline());
        nextTimeline.add(new InvestigationTimelineEventDto(
                "EVT-" + timelineSeq.getAndIncrement(), id, now, "STATUS_CHANGED",
                "ADMIN", existing.primaryEntityId(), null, actorName,
                "Status changed from " + existing.status() + " to " + nextStatus, SOURCE_SYNTHETIC_DEMO
        ));

        InvestigationDto updated = new InvestigationDto(
                existing.id(),
                existing.title(),
                existing.description(),
                existing.primaryEntityId(),
                existing.relatedEntityIds(),
                nextStatus,
                existing.createdAt(),
                now,
                existing.notes(),
                List.copyOf(nextTimeline),
                SOURCE_SYNTHETIC_DEMO
        );
        investigations.put(id, updated);
        auditAdminAction("FRAUD_NETWORK_INV_STATUS", actorName, "id=" + id + ",status=" + nextStatus);
        return updated;
    }

    public InvestigationDto addInvestigationNote(String id, AddInvestigationNoteRequest req, String actor) {
        InvestigationDto existing = investigations.get(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Investigation not found: " + id);
        }
        String now = Instant.now().toString();
        String actorName = actor != null ? actor : "admin";
        List<InvestigationNoteDto> nextNotes = new ArrayList<>(existing.notes());
        nextNotes.add(new InvestigationNoteDto("NOTE-" + noteSeq.getAndIncrement(), actorName, req.content().trim(), now));

        List<InvestigationTimelineEventDto> nextTimeline = new ArrayList<>(existing.timeline());
        nextTimeline.add(new InvestigationTimelineEventDto(
                "EVT-" + timelineSeq.getAndIncrement(), id, now, "EVIDENCE_NOTE_ADDED",
                "ADMIN", existing.primaryEntityId(), null, actorName,
                "Note added: " + req.content().trim(), SOURCE_SYNTHETIC_DEMO
        ));

        InvestigationDto updated = new InvestigationDto(
                existing.id(),
                existing.title(),
                existing.description(),
                existing.primaryEntityId(),
                existing.relatedEntityIds(),
                existing.status(),
                existing.createdAt(),
                now,
                List.copyOf(nextNotes),
                List.copyOf(nextTimeline),
                SOURCE_SYNTHETIC_DEMO
        );
        investigations.put(id, updated);
        auditAdminAction("FRAUD_NETWORK_INV_NOTE", actorName, "id=" + id);
        return updated;
    }

    public InvestigationDto addTimelineEvent(String id, AddTimelineEventRequest req, String actor) {
        InvestigationDto existing = investigations.get(id);
        if (existing == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Investigation not found: " + id);
        }
        String eventType = req.eventType().trim().toUpperCase(Locale.ROOT);
        if (!VALID_TIMELINE_EVENT_TYPES.contains(eventType)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid timeline event type: " + eventType);
        }
        if (req.entityId() != null && !req.entityId().isBlank()) {
            requireEntity(req.entityId());
        }
        String relRef = null;
        if (req.relationshipId() != null && !req.relationshipId().isBlank()) {
            String candidateRel = req.relationshipId().trim();
            boolean relExists = allEdges.stream().anyMatch(e -> e.id().equals(candidateRel));
            if (!relExists) {
                throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Synthetic relationship not found: " + candidateRel);
            }
            relRef = candidateRel;
        }

        String now = Instant.now().toString();
        String actorName = actor != null ? actor : "admin";
        List<InvestigationTimelineEventDto> nextTimeline = new ArrayList<>(existing.timeline());
        nextTimeline.add(new InvestigationTimelineEventDto(
                "EVT-" + timelineSeq.getAndIncrement(),
                id,
                now,
                eventType,
                "ADMIN",
                req.entityId() != null && !req.entityId().isBlank() ? req.entityId().trim() : existing.primaryEntityId(),
                relRef,
                actorName,
                req.description().trim(),
                SOURCE_SYNTHETIC_DEMO
        ));
        nextTimeline.sort(Comparator.comparing(InvestigationTimelineEventDto::timestamp)
                .thenComparing(InvestigationTimelineEventDto::id));

        InvestigationDto updated = new InvestigationDto(
                existing.id(),
                existing.title(),
                existing.description(),
                existing.primaryEntityId(),
                existing.relatedEntityIds(),
                existing.status(),
                existing.createdAt(),
                now,
                existing.notes(),
                List.copyOf(nextTimeline),
                SOURCE_SYNTHETIC_DEMO
        );
        investigations.put(id, updated);
        auditAdminAction("FRAUD_NETWORK_TIMELINE", actorName, "id=" + id + ",event=" + eventType);
        return updated;
    }

    private Map<String, List<GraphEdgeDto>> buildAdjacencyMap() {
        Map<String, List<GraphEdgeDto>> adj = new HashMap<>();
        for (GraphEdgeDto e : allEdges) {
            adj.computeIfAbsent(e.source(), k -> new ArrayList<>()).add(e);
            adj.computeIfAbsent(e.target(), k -> new ArrayList<>()).add(e);
        }
        return adj;
    }

    private Map<String, Double> computeBoundedBetweenness(Map<String, List<GraphEdgeDto>> adj) {
        Map<String, Double> cb = new HashMap<>();
        for (String v : nodesById.keySet()) cb.put(v, 0.0);
        if (nodesById.size() > MAX_NODES) return cb;

        for (String s : nodesById.keySet()) {
            Deque<String> stack = new ArrayDeque<>();
            Map<String, List<String>> pred = new HashMap<>();
            Map<String, Integer> sigma = new HashMap<>();
            Map<String, Integer> dist = new HashMap<>();
            for (String v : nodesById.keySet()) {
                pred.put(v, new ArrayList<>());
                sigma.put(v, 0);
                dist.put(v, -1);
            }
            sigma.put(s, 1);
            dist.put(s, 0);
            Queue<String> q = new ArrayDeque<>();
            q.add(s);

            while (!q.isEmpty()) {
                String v = q.poll();
                stack.push(v);
                for (GraphEdgeDto e : adj.getOrDefault(v, List.of())) {
                    String w = e.source().equals(v) ? e.target() : e.source();
                    if (dist.get(w) < 0) {
                        q.add(w);
                        dist.put(w, dist.get(v) + 1);
                    }
                    if (dist.get(w) == dist.get(v) + 1) {
                        sigma.put(w, sigma.get(w) + sigma.get(v));
                        pred.get(w).add(v);
                    }
                }
            }

            Map<String, Double> delta = new HashMap<>();
            for (String v : nodesById.keySet()) delta.put(v, 0.0);
            while (!stack.isEmpty()) {
                String w = stack.pop();
                for (String v : pred.get(w)) {
                    double contrib = (sigma.get(v) / (double) Math.max(1, sigma.get(w))) * (1.0 + delta.get(w));
                    delta.put(v, delta.get(v) + contrib);
                }
                if (!w.equals(s)) {
                    cb.put(w, cb.get(w) + delta.get(w));
                }
            }
        }
        int n = nodesById.size();
        double norm = n > 2 ? (n - 1.0) * (n - 2.0) : 1.0;
        cb.replaceAll((k, v) -> v / norm);
        return cb;
    }

    private Map<String, Integer> countEntitiesByType(Collection<GraphNodeDto> nodes) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (String t : VALID_ENTITY_TYPES) map.put(t, 0);
        for (GraphNodeDto n : nodes) map.merge(n.type(), 1, Integer::sum);
        return map;
    }

    private Map<String, Integer> countEdgesByType(Collection<GraphEdgeDto> edges) {
        Map<String, Integer> map = new LinkedHashMap<>();
        for (String t : VALID_RELATIONSHIP_TYPES) map.put(t, 0);
        for (GraphEdgeDto e : edges) map.merge(e.type(), 1, Integer::sum);
        return map;
    }

    private GraphNodeDto requireEntity(String entityId) {
        if (entityId == null || entityId.isBlank() || entityId.length() > MAX_QUERY_LENGTH) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid entity ID");
        }
        GraphNodeDto node = nodesById.get(entityId.trim());
        if (node == null) {
            throw new ResponseStatusException(HttpStatus.NOT_FOUND, "Synthetic entity not found: " + entityId);
        }
        return node;
    }

    private void validateFilterSets(Set<String> entityTypes, Set<String> relTypes) {
        for (String t : entityTypes) {
            if (!VALID_ENTITY_TYPES.contains(t)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported entity filter: " + t);
            }
        }
        for (String r : relTypes) {
            if (!VALID_RELATIONSHIP_TYPES.contains(r)) {
                throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Unsupported relationship filter: " + r);
            }
        }
    }

    private void auditAdminAction(String eventType, String actor, String summary) {
        log.info("[SYNTHETIC_DEMO] {} actor={} details={}", eventType, actor, summary);
        var sec = researchSecurityServiceProvider.getIfAvailable();
        if (sec != null) {
            sec.recordEvent(eventType, "DEMO_ADMIN_ACTION", actor != null ? actor : "admin",
                    summary, "FRAUD_NETWORK_DEMO", SOURCE_SYNTHETIC_DEMO, "RECORDED", summary);
        }
    }

    private void addNode(String id, String type, String label, Map<String, Object> props) {
        Map<String, Object> safeProps = new LinkedHashMap<>(props);
        safeProps.put("synthetic", true);
        safeProps.put("seed", DATASET_SEED);
        nodesById.put(id, new GraphNodeDto(id, type, label, Collections.unmodifiableMap(safeProps)));
    }

    private void addEdge(String id, String source, String target, String type, String pattern, int evidenceCount, String timestamp) {
        allEdges.add(new GraphEdgeDto(id, source, target, type, Map.of(
                "synthetic", true,
                "pattern", pattern,
                "evidenceCount", evidenceCount,
                "syntheticTimestamp", timestamp
        )));
    }

    private void buildDeterministicSyntheticDataset() {
        // Pattern A: Normal marketplace behavior
        addNode("USER-101", "user", "User 101 (Normal)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern A - Normal Marketplace", "tenureDays", 412));
        addNode("USER-102", "user", "User 102 (Normal)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern A - Normal Marketplace", "tenureDays", 285));
        addNode("SELLER-201", "seller", "Seller 201 (Verified)", Map.of("sellerStatus", "VERIFIED_SYNTHETIC", "category", "Electronics", "pattern", "Pattern A/D"));
        addNode("PROD-301", "product", "Wireless Earbuds", Map.of("category", "Electronics", "priceBand", "MID"));
        addNode("PROD-302", "product", "USB-C Hub", Map.of("category", "Electronics", "priceBand", "LOW"));
        addNode("ORD-401", "order", "Order 401", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "MID"));
        addNode("ORD-402", "order", "Order 402", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "LOW"));
        addNode("DEV-501", "device", "DEV-501 (Mobile)", Map.of("deviceClass", "MOBILE_ANDROID", "note", "Single-account synthetic device"));
        addNode("DEV-502", "device", "DEV-502 (Desktop)", Map.of("deviceClass", "DESKTOP_WEB", "note", "Single-account synthetic device"));
        addNode("IP-601", "ip", "198.51.100.x/24", Map.of("prefixRegion", "SYNTHETIC_REGION_WEST", "networkType", "RESIDENTIAL"));
        addNode("IP-602", "ip", "203.0.113.x/24", Map.of("prefixRegion", "SYNTHETIC_REGION_EAST", "networkType", "RESIDENTIAL"));
        addNode("ADDR-701", "address", "addr_hash_9a1f", Map.of("region", "SYNTHETIC_ZONE_1", "pseudonymous", true));
        addNode("ADDR-702", "address", "addr_hash_4c8b", Map.of("region", "SYNTHETIC_ZONE_2", "pseudonymous", true));
        addNode("PAY-801", "payment", "pay_tok_a101", Map.of("methodType", "CARD_SYNTHETIC"));
        addNode("PAY-802", "payment", "pay_tok_b202", Map.of("methodType", "UPI_SYNTHETIC"));

        addEdge("E-001", "USER-101", "ORD-401", "placed", "Pattern A", 1, "T+01d");
        addEdge("E-002", "ORD-401", "PROD-301", "contains", "Pattern A", 1, "T+01d");
        addEdge("E-003", "SELLER-201", "PROD-301", "owns", "Pattern A", 2, "T+00d");
        addEdge("E-004", "ORD-401", "PAY-801", "paid_by", "Pattern A", 1, "T+01d");
        addEdge("E-005", "USER-101", "DEV-501", "uses_device", "Pattern A", 3, "T+01d");
        addEdge("E-006", "USER-101", "IP-601", "uses_ip", "Pattern A", 2, "T+01d");
        addEdge("E-007", "ORD-401", "ADDR-701", "ships_to", "Pattern A", 1, "T+01d");
        addEdge("E-008", "USER-101", "PROD-301", "reviewed", "Pattern A", 1, "T+05d");

        addEdge("E-009", "USER-102", "ORD-402", "placed", "Pattern A", 1, "T+02d");
        addEdge("E-010", "ORD-402", "PROD-302", "contains", "Pattern A", 1, "T+02d");
        addEdge("E-011", "SELLER-201", "PROD-302", "owns", "Pattern A", 2, "T+00d");
        addEdge("E-012", "ORD-402", "PAY-802", "paid_by", "Pattern A", 1, "T+02d");
        addEdge("E-013", "USER-102", "DEV-502", "uses_device", "Pattern A", 2, "T+02d");
        addEdge("E-014", "USER-102", "IP-602", "uses_ip", "Pattern A", 2, "T+02d");
        addEdge("E-015", "ORD-402", "ADDR-702", "ships_to", "Pattern A", 1, "T+02d");

        // Pattern B: Shared household device (harmless)
        addNode("USER-103", "user", "User 103 (Household)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern B - Shared Household Device", "tenureDays", 190));
        addNode("USER-104", "user", "User 104 (Household)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern B - Shared Household Device", "tenureDays", 175));
        addNode("DEV-503", "device", "DEV-503 (Shared Tablet)", Map.of("deviceClass", "TABLET_HOME", "note", "Shared household device — not automatically suspicious"));
        addNode("ORD-403", "order", "Order 403", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "LOW"));
        addNode("ORD-404", "order", "Order 404", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "MID"));
        addNode("PROD-303", "product", "Home Kettle", Map.of("category", "Home", "priceBand", "LOW"));
        addNode("SELLER-202", "seller", "Seller 202 (HomeGoods)", Map.of("sellerStatus", "VERIFIED_SYNTHETIC", "category", "Home"));
        addNode("ADDR-703", "address", "addr_hash_7e2d", Map.of("region", "SYNTHETIC_ZONE_3", "pseudonymous", true));
        addNode("PAY-803", "payment", "pay_tok_c303", Map.of("methodType", "CARD_SYNTHETIC"));

        addEdge("E-016", "USER-103", "DEV-503", "uses_device", "Pattern B", 3, "T+03d");
        addEdge("E-017", "USER-104", "DEV-503", "uses_device", "Pattern B", 3, "T+03d");
        addEdge("E-018", "USER-103", "ORD-403", "placed", "Pattern B", 1, "T+03d");
        addEdge("E-019", "USER-104", "ORD-404", "placed", "Pattern B", 1, "T+04d");
        addEdge("E-020", "ORD-403", "PROD-303", "contains", "Pattern B", 1, "T+03d");
        addEdge("E-021", "ORD-404", "PROD-303", "contains", "Pattern B", 1, "T+04d");
        addEdge("E-022", "SELLER-202", "PROD-303", "owns", "Pattern B", 2, "T+00d");
        addEdge("E-023", "ORD-403", "ADDR-703", "ships_to", "Pattern B", 2, "T+03d");
        addEdge("E-024", "ORD-404", "ADDR-703", "ships_to", "Pattern B", 2, "T+04d");
        addEdge("E-025", "ORD-403", "PAY-803", "paid_by", "Pattern B", 1, "T+03d");

        // Pattern C: Shared public network IP prefix (harmless)
        addNode("IP-603", "ip", "192.0.2.x/24 (Public WiFi)", Map.of("prefixRegion", "SYNTHETIC_CAMPUS", "networkType", "PUBLIC_SHARED", "note", "Shared public network — not automatically suspicious"));
        addNode("USER-105", "user", "User 105 (Public Net)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern C - Shared Public Network"));
        addNode("USER-106", "user", "User 106 (Public Net)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern C - Shared Public Network"));
        addNode("USER-107", "user", "User 107 (Public Net)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern C - Shared Public Network"));
        addNode("ORD-405", "order", "Order 405", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "LOW"));
        addNode("PROD-304", "product", "Notebook Set", Map.of("category", "Stationery", "priceBand", "LOW"));
        addNode("SELLER-203", "seller", "Seller 203 (CampusSupply)", Map.of("sellerStatus", "VERIFIED_SYNTHETIC", "category", "Stationery"));
        addNode("PAY-804", "payment", "pay_tok_d404", Map.of("methodType", "WALLET_SYNTHETIC"));

        addEdge("E-026", "USER-105", "IP-603", "uses_ip", "Pattern C", 2, "T+06d");
        addEdge("E-027", "USER-106", "IP-603", "uses_ip", "Pattern C", 2, "T+06d");
        addEdge("E-028", "USER-107", "IP-603", "uses_ip", "Pattern C", 1, "T+06d");
        addEdge("E-029", "USER-105", "ORD-405", "placed", "Pattern C", 1, "T+06d");
        addEdge("E-030", "ORD-405", "PROD-304", "contains", "Pattern C", 1, "T+06d");
        addEdge("E-031", "SELLER-203", "PROD-304", "owns", "Pattern C", 2, "T+00d");
        addEdge("E-032", "ORD-405", "PAY-804", "paid_by", "Pattern C", 1, "T+06d");

        // Pattern D & E: Multi-entity cluster for Admin investigation
        addNode("USER-108", "user", "User 108 (Cluster)", Map.of("accountStatus", "REVIEW_ELIGIBLE_SYNTHETIC", "researchSignal", "High-degree cluster — Needs review", "pattern", "Pattern E - Investigation Example"));
        addNode("USER-109", "user", "User 109 (Cluster)", Map.of("accountStatus", "REVIEW_ELIGIBLE_SYNTHETIC", "researchSignal", "Shared payment & device cluster", "pattern", "Pattern E - Investigation Example"));
        addNode("USER-110", "user", "User 110 (Cluster)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "researchSignal", "Needs review", "pattern", "Pattern E - Investigation Example"));
        addNode("SELLER-204", "seller", "Seller 204 (DemoCluster)", Map.of("sellerStatus", "ACTIVE_SYNTHETIC", "category", "Accessories", "pattern", "Pattern D/E"));
        addNode("PROD-305", "product", "Smartwatch Band", Map.of("category", "Accessories", "priceBand", "HIGH"));
        addNode("PROD-306", "product", "Phone Dock", Map.of("category", "Accessories", "priceBand", "MID"));
        addNode("ORD-406", "order", "Order 406", Map.of("orderStatus", "PENDING_REVIEW_SYNTHETIC", "amountBand", "HIGH"));
        addNode("ORD-407", "order", "Order 407", Map.of("orderStatus", "PENDING_REVIEW_SYNTHETIC", "amountBand", "HIGH"));
        addNode("ORD-408", "order", "Order 408", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "MID"));
        addNode("DEV-504", "device", "DEV-504 (Cluster)", Map.of("deviceClass", "MOBILE_WEB", "researchSignal", "Multi-account device edge"));
        addNode("IP-604", "ip", "198.18.0.x/24", Map.of("prefixRegion", "SYNTHETIC_REGION_NORTH", "networkType", "HOSTING_PREFIX"));
        addNode("ADDR-704", "address", "addr_hash_f019", Map.of("region", "SYNTHETIC_ZONE_4", "pseudonymous", true));
        addNode("PAY-805", "payment", "pay_tok_e505", Map.of("methodType", "CARD_SYNTHETIC", "researchSignal", "Shared payment token in example cluster"));

        addEdge("E-033", "USER-108", "ORD-406", "placed", "Pattern E", 2, "T+07d");
        addEdge("E-034", "USER-109", "ORD-407", "placed", "Pattern E", 2, "T+07d");
        addEdge("E-035", "USER-110", "ORD-408", "placed", "Pattern E", 1, "T+07d");
        addEdge("E-036", "ORD-406", "PROD-305", "contains", "Pattern E", 2, "T+07d");
        addEdge("E-037", "ORD-407", "PROD-305", "contains", "Pattern E", 2, "T+07d");
        addEdge("E-038", "ORD-408", "PROD-306", "contains", "Pattern E", 1, "T+07d");
        addEdge("E-039", "SELLER-204", "PROD-305", "owns", "Pattern D/E", 2, "T+00d");
        addEdge("E-040", "SELLER-204", "PROD-306", "owns", "Pattern D/E", 2, "T+00d");
        addEdge("E-041", "ORD-406", "PAY-805", "paid_by", "Pattern E", 3, "T+07d");
        addEdge("E-042", "ORD-407", "PAY-805", "paid_by", "Pattern E", 3, "T+07d");
        addEdge("E-043", "USER-108", "DEV-504", "uses_device", "Pattern E", 3, "T+07d");
        addEdge("E-044", "USER-109", "DEV-504", "uses_device", "Pattern E", 3, "T+07d");
        addEdge("E-045", "USER-110", "DEV-504", "uses_device", "Pattern E", 2, "T+07d");
        addEdge("E-046", "USER-108", "IP-604", "uses_ip", "Pattern E", 2, "T+07d");
        addEdge("E-047", "USER-109", "IP-604", "uses_ip", "Pattern E", 2, "T+07d");
        addEdge("E-048", "ORD-406", "ADDR-704", "ships_to", "Pattern E", 2, "T+07d");
        addEdge("E-049", "ORD-407", "ADDR-704", "ships_to", "Pattern E", 2, "T+07d");
        addEdge("E-050", "USER-108", "PROD-305", "reviewed", "Pattern E", 1, "T+08d");
        addEdge("E-051", "USER-109", "PROD-305", "reviewed", "Pattern E", 1, "T+08d");

        // Pattern F: Long graph path & isolated entities for Sprint 63 analytics & path testing
        addNode("USER-111", "user", "User 111 (Isolated)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern F - Isolated Entity"));
        addNode("PROD-307", "product", "Desk Lamp (Isolated)", Map.of("category", "Home", "pattern", "Pattern F - Isolated Entity"));
        addNode("USER-112", "user", "User 112 (Bridge Start)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern F - Multi-hop Path"));
        addNode("ORD-409", "order", "Order 409", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "MID"));
        addNode("PROD-308", "product", "Mechanical Keyboard", Map.of("category", "Electronics", "priceBand", "HIGH"));
        addNode("SELLER-205", "seller", "Seller 205 (TechGear)", Map.of("sellerStatus", "VERIFIED_SYNTHETIC", "category", "Electronics"));
        addNode("PROD-309", "product", "Mouse Pad", Map.of("category", "Electronics", "priceBand", "LOW"));
        addNode("ORD-410", "order", "Order 410", Map.of("orderStatus", "DELIVERED_SYNTHETIC", "amountBand", "LOW"));
        addNode("USER-113", "user", "User 113 (Bridge End)", Map.of("accountStatus", "ACTIVE_SYNTHETIC", "pattern", "Pattern F - Multi-hop Path"));

        addEdge("E-052", "USER-112", "ORD-409", "placed", "Pattern F", 1, "T+09d");
        addEdge("E-053", "ORD-409", "PROD-308", "contains", "Pattern F", 1, "T+09d");
        addEdge("E-054", "SELLER-205", "PROD-308", "owns", "Pattern F", 2, "T+00d");
        addEdge("E-055", "SELLER-205", "PROD-309", "owns", "Pattern F", 2, "T+00d");
        addEdge("E-056", "ORD-410", "PROD-309", "contains", "Pattern F", 1, "T+09d");
        addEdge("E-057", "USER-113", "ORD-410", "placed", "Pattern F", 1, "T+09d");
    }

    private void seedDemoInvestigations() {
        String now = Instant.now().toString();
        investigations.put("INV-101", new InvestigationDto(
                "INV-101",
                "Example investigation: Multi-entity accessory cluster",
                "Synthetic relationship cluster sharing DEV-504, PAY-805, and ADDR-704. Needs review by human analyst; relationship alone does not establish fraud.",
                "USER-108",
                List.of("USER-109", "DEV-504", "PAY-805", "SELLER-204"),
                "UNDER_REVIEW",
                now,
                now,
                List.of(new InvestigationNoteDto("NOTE-0", "system-demo", "Seeded synthetic relationship cluster for admin walkthrough.", now)),
                List.of(
                        new InvestigationTimelineEventDto("EVT-0", "INV-101", now, "INVESTIGATION_CREATED", "SYSTEM_DEMO", "USER-108", null, "system-demo", "Opened synthetic cluster review", SOURCE_SYNTHETIC_DEMO),
                        new InvestigationTimelineEventDto("EVT-00", "INV-101", now, "CLUSTER_EXAMINED", "SYSTEM_DEMO", "DEV-504", "E-043", "system-demo", "Examined shared device edge E-043", SOURCE_SYNTHETIC_DEMO)
                ),
                SOURCE_SYNTHETIC_DEMO
        ));
        investigations.put("INV-102", new InvestigationDto(
                "INV-102",
                "Shared household device verification (Pattern B)",
                "USER-103 and USER-104 share DEV-503. Illustrates benign shared-device relationship.",
                "DEV-503",
                List.of("USER-103", "USER-104"),
                "RESOLVED",
                now,
                now,
                List.of(new InvestigationNoteDto("NOTE-00", "system-demo", "Confirmed harmless shared household tablet pattern in synthetic data.", now)),
                List.of(new InvestigationTimelineEventDto("EVT-000", "INV-102", now, "STATUS_CHANGED", "SYSTEM_DEMO", "DEV-503", null, "system-demo", "Marked benign Pattern B resolved", SOURCE_SYNTHETIC_DEMO)),
                SOURCE_SYNTHETIC_DEMO
        ));
    }
}
