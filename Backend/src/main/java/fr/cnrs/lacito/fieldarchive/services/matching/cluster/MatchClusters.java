package fr.cnrs.lacito.fieldarchive.services.matching.cluster;

import fr.cnrs.lacito.fieldarchive.dtos.matching.ConflictKind;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.dtos.matching.ConflictDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchStatus;

import java.util.*;

/**
 * The equivalence classes ("clusters") of entity nodes. Two nodes are in the same cluster when
 * a path of confirmed links (ACCEPTED, MANUAL) and identical IRIs (the same IRI in two data
 * sources) joins them. Built with union-find; a node that is in no link is its own singleton.
 */
public final class MatchClusters {

    public static final String IDENTICAL_IRI_EDGE_PREFIX = "identical:";

    /** One edge of a path: a link id or {@code identical:<iri>}, between two nodes. */
    public record PathStep(String edgeId, EntityNode fromNode, EntityNode toNode) {
        public boolean isIdenticalIriEdge() {
            return edgeId.startsWith(IDENTICAL_IRI_EDGE_PREFIX);
        }
    }

    private record ClusterEdge(String edgeId, EntityNode otherNode) {}

    private final Map<EntityNode, EntityNode> parentNodeByNode = new HashMap<>();
    private final Map<EntityNode, List<ClusterEdge>> edgesByNode = new HashMap<>();
    private final Map<String, Set<EntityNode>> nodesByIri = new HashMap<>();
    private Map<EntityNode, Set<EntityNode>> clusterMembersByRoot;

    private MatchClusters() {}

    /**
     * @param links         all stored links; only the confirmed ones are edges
     * @param identicalIris IRI → the data sources in which it has statements (at least two)
     */
    public static MatchClusters build(Collection<? extends MatchLink> links, Map<String, Set<String>> dataSourceShortNamesByIdenticalIri) {
        MatchClusters matchClusters = new MatchClusters();
        for (MatchLink link : links) {
            if (link.status != null && link.status.isConfirmed()) {
                matchClusters.addEdge(link.id, EntityNode.of(link.entityA), EntityNode.of(link.entityB));
            }
        }
        dataSourceShortNamesByIdenticalIri.forEach((identicalIri, dataSourceShortNames) -> {
            List<String> sortedDataSourceShortNames = new ArrayList<>(new TreeSet<>(dataSourceShortNames));
            for (int i = 1; i < sortedDataSourceShortNames.size(); i++) {
                matchClusters.addEdge(IDENTICAL_IRI_EDGE_PREFIX + identicalIri, new EntityNode(sortedDataSourceShortNames.get(i - 1), identicalIri), new EntityNode(sortedDataSourceShortNames.get(i), identicalIri));
            }
        });
        return matchClusters;
    }

    private void addEdge(String edgeId, EntityNode nodeX, EntityNode nodeY) {
        edgesByNode.computeIfAbsent(nodeX, absentNode -> new ArrayList<>()).add(new ClusterEdge(edgeId, nodeY));
        edgesByNode.computeIfAbsent(nodeY, absentNode -> new ArrayList<>()).add(new ClusterEdge(edgeId, nodeX));
        nodesByIri.computeIfAbsent(nodeX.iri(), absentNode -> new HashSet<>()).add(nodeX);
        nodesByIri.computeIfAbsent(nodeY.iri(), absentNode -> new HashSet<>()).add(nodeY);
        union(nodeX, nodeY);
        clusterMembersByRoot = null;
    }

    private EntityNode findRoot(EntityNode node) {
        EntityNode parentNode = parentNodeByNode.get(node);
        if (parentNode == null) return node;
        EntityNode root = findRoot(parentNode);
        parentNodeByNode.put(node, root);
        return root;
    }

    private void union(EntityNode nodeX, EntityNode nodeY) {
        EntityNode rootX = findRoot(nodeX), rootY = findRoot(nodeY);
        if (!rootX.equals(rootY)) parentNodeByNode.put(rootX, rootY);
    }

    private Map<EntityNode, Set<EntityNode>> clusterMembersByRoot() {
        if (clusterMembersByRoot == null) {
            clusterMembersByRoot = new HashMap<>();
            for (EntityNode node : edgesByNode.keySet()) {
                clusterMembersByRoot.computeIfAbsent(findRoot(node), absentRoot -> new LinkedHashSet<>()).add(node);
            }
        }
        return clusterMembersByRoot;
    }

    // =========================
    //  Queries
    // =========================

    /** The nodes of {@code n}'s cluster, {@code n} included. */
    public Set<EntityNode> clusterOf(EntityNode node) {
        Set<EntityNode> clusterMembers = clusterMembersByRoot().get(findRoot(node));
        return clusterMembers != null ? Collections.unmodifiableSet(clusterMembers) : Set.of(node);
    }

    public boolean areInSameCluster(EntityNode nodeX, EntityNode nodeY) {
        return nodeX.equals(nodeY) || findRoot(nodeX).equals(findRoot(nodeY));
    }

    /** The node of {@code n}'s cluster belonging to {@code dataSource}, if any. */
    public Optional<EntityNode> nodeOfSameClusterIn(EntityNode node, String dataSourceShortName) {
        for (EntityNode clusterNode : clusterOf(node)) {
            if (clusterNode.dataSourceShortName().equals(dataSourceShortName)) return Optional.of(clusterNode);
        }
        return Optional.empty();
    }

    /** Whether two IRIs denote the same entity: equal, or in the same cluster through any of their nodes. */
    public boolean denoteSameEntity(String iriX, String iriY) {
        if (iriX.equals(iriY)) return true;
        Set<EntityNode> nodesOfX = nodesByIri.get(iriX);
        Set<EntityNode> nodesOfY = nodesByIri.get(iriY);
        if (nodesOfX == null || nodesOfY == null) return false;
        EntityNode root = findRoot(nodesOfX.iterator().next());
        for (EntityNode nodeOfY : nodesOfY) if (findRoot(nodeOfY).equals(root)) return true;
        return false;
    }

    /** Clusters with at least {@code minSize} nodes. */
    public List<Set<EntityNode>> clustersOfMinimumSize(int minimumClusterSize) {
        List<Set<EntityNode>> clusters = new ArrayList<>();
        for (Set<EntityNode> clusterMembers : clusterMembersByRoot().values()) if (clusterMembers.size() >= minimumClusterSize) clusters.add(clusterMembers);
        return clusters;
    }

    /** Shortest path between two nodes of the same cluster (empty if they are not connected). */
    public List<PathStep> shortestPath(EntityNode fromNode, EntityNode toNode) {
        if (fromNode.equals(toNode) || !areInSameCluster(fromNode, toNode)) return List.of();
        Map<EntityNode, PathStep> stepReachingNode = new HashMap<>();
        Deque<EntityNode> queue = new ArrayDeque<>(List.of(fromNode));
        Set<EntityNode> visitedNodes = new HashSet<>(List.of(fromNode));
        while (!queue.isEmpty()) {
            EntityNode node = queue.poll();
            if (node.equals(toNode)) break;
            List<ClusterEdge> edgesOfNode = new ArrayList<>(edgesByNode.getOrDefault(node, List.of()));
            edgesOfNode.sort(Comparator.comparing(ClusterEdge::edgeId));     // deterministic paths
            for (ClusterEdge edge : edgesOfNode) {
                if (visitedNodes.add(edge.otherNode())) {
                    stepReachingNode.put(edge.otherNode(), new PathStep(edge.edgeId(), node, edge.otherNode()));
                    queue.add(edge.otherNode());
                }
            }
        }
        LinkedList<PathStep> pathSteps = new LinkedList<>();
        for (EntityNode node = toNode; stepReachingNode.containsKey(node); node = stepReachingNode.get(node).fromNode()) {
            pathSteps.addFirst(stepReachingNode.get(node));
        }
        return pathSteps;
    }

    // =========================
    //  Invariants
    // =========================

    /**
     * Why confirming {@code a ≡ b} is not allowed, if it is not: it would put two different IRIs
     * of the same data source in one cluster (I1), or join two entities the user rejected (I2).
     *
     * @param rejected       the REJECTED links to respect
     * @param ignoredLinkId  a rejected link not to count (the link being accepted itself), or null
     */
    public List<String> invariantViolationsOfLinking(EntityNode nodeA, EntityNode nodeB, Collection<? extends MatchLink> links, String ignoredRejectedLinkId) {
        List<String> violations = new ArrayList<>();
        if (nodeA.dataSourceShortName().equals(nodeB.dataSourceShortName())) {
            violations.add("Both entities belong to the data source \"" + nodeA.dataSourceShortName() + "\".");
            return violations;
        }
        if (areInSameCluster(nodeA, nodeB)) return violations;
        Set<EntityNode> clusterOfA = clusterOf(nodeA), clusterOfB = clusterOf(nodeB);
        for (EntityNode nodeOfA : clusterOfA) {
            for (EntityNode nodeOfB : clusterOfB) {
                if (nodeOfA.dataSourceShortName().equals(nodeOfB.dataSourceShortName()) && !nodeOfA.iri().equals(nodeOfB.iri())) {
                    violations.add(nodeOfA + " and " + nodeOfB + " would both be the same entity, but they belong to the same data source \""
                            + nodeOfA.dataSourceShortName() + "\".");
                }
            }
        }
        for (MatchLink rejectedLink : links) {
            if (rejectedLink.status != MatchStatus.REJECTED || Objects.equals(rejectedLink.id, ignoredRejectedLinkId)) continue;
            EntityNode rejectedNodeA = EntityNode.of(rejectedLink.entityA), rejectedNodeB = EntityNode.of(rejectedLink.entityB);
            if (clusterOfA.contains(rejectedNodeA) && clusterOfB.contains(rejectedNodeB) || clusterOfA.contains(rejectedNodeB) && clusterOfB.contains(rejectedNodeA)) {
                violations.add(rejectedNodeA + " and " + rejectedNodeB + " were rejected as different entities (link " + rejectedLink.id + ").");
            }
        }
        return violations;
    }

    /** Inconsistencies present in the current links (possible after a sync or an identical IRI). */
    public List<ConflictDto> conflictsIn(Collection<? extends MatchLink> links) {
        List<ConflictDto> conflicts = new ArrayList<>();
        for (Set<EntityNode> cluster : clustersOfMinimumSize(2)) {
            Map<String, Set<EntityNode>> nodesByDataSourceShortName = new TreeMap<>();
            for (EntityNode node : cluster) nodesByDataSourceShortName.computeIfAbsent(node.dataSourceShortName(), absentDataSourceShortName -> new LinkedHashSet<>()).add(node);
            nodesByDataSourceShortName.forEach((dataSourceShortName, nodesOfDataSource) -> {
                if (nodesOfDataSource.size() > 1) {
                    ConflictDto conflict = new ConflictDto();
                    conflict.kind = ConflictKind.SAME_SOURCE_IN_CLUSTER;
                    nodesOfDataSource.forEach(node -> conflict.nodes.add(node.toDto()));
                    for (MatchLink link : links) {
                        if (link.status != null && link.status.isConfirmed()
                                && (cluster.contains(EntityNode.of(link.entityA)) || cluster.contains(EntityNode.of(link.entityB)))) {
                            conflict.linkIds.add(link.id);
                        }
                    }
                    conflict.message = nodesOfDataSource.size() + " entities of the data source \"" + dataSourceShortName
                            + "\" are linked to the same entity; undo one of the links.";
                    conflicts.add(conflict);
                }
            });
        }
        for (MatchLink link : links) {
            if (link.status == MatchStatus.REJECTED && areInSameCluster(EntityNode.of(link.entityA), EntityNode.of(link.entityB))) {
                ConflictDto conflict = new ConflictDto();
                conflict.kind = ConflictKind.REJECTED_INSIDE_CLUSTER;
                conflict.nodes.add(link.entityA);
                conflict.nodes.add(link.entityB);
                conflict.linkIds.add(link.id);
                conflict.message = "These two entities were rejected as different, but other links make them the same entity.";
                conflicts.add(conflict);
            }
        }
        return conflicts;
    }
}
