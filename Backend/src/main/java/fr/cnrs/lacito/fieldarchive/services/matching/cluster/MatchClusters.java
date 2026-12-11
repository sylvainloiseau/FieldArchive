package fr.cnrs.lacito.fieldarchive.services.matching.cluster;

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
    public static MatchClusters build(Collection<? extends MatchLink> links, Map<String, Set<String>> identicalIris) {
        MatchClusters c = new MatchClusters();
        for (MatchLink l : links) {
            if (l.status != null && l.status.isConfirmed()) {
                c.addEdge(l.id, EntityNode.of(l.entityA), EntityNode.of(l.entityB));
            }
        }
        identicalIris.forEach((iri, sources) -> {
            List<String> sorted = new ArrayList<>(new TreeSet<>(sources));
            for (int i = 1; i < sorted.size(); i++) {
                c.addEdge(IDENTICAL_IRI_EDGE_PREFIX + iri, new EntityNode(sorted.get(i - 1), iri), new EntityNode(sorted.get(i), iri));
            }
        });
        return c;
    }

    private void addEdge(String id, EntityNode x, EntityNode y) {
        edgesByNode.computeIfAbsent(x, k -> new ArrayList<>()).add(new ClusterEdge(id, y));
        edgesByNode.computeIfAbsent(y, k -> new ArrayList<>()).add(new ClusterEdge(id, x));
        nodesByIri.computeIfAbsent(x.iri(), k -> new HashSet<>()).add(x);
        nodesByIri.computeIfAbsent(y.iri(), k -> new HashSet<>()).add(y);
        union(x, y);
        clusterMembersByRoot = null;
    }

    private EntityNode findRoot(EntityNode n) {
        EntityNode p = parentNodeByNode.get(n);
        if (p == null) return n;
        EntityNode root = findRoot(p);
        parentNodeByNode.put(n, root);
        return root;
    }

    private void union(EntityNode x, EntityNode y) {
        EntityNode rx = findRoot(x), ry = findRoot(y);
        if (!rx.equals(ry)) parentNodeByNode.put(rx, ry);
    }

    private Map<EntityNode, Set<EntityNode>> clusterMembersByRoot() {
        if (clusterMembersByRoot == null) {
            clusterMembersByRoot = new HashMap<>();
            for (EntityNode n : edgesByNode.keySet()) {
                clusterMembersByRoot.computeIfAbsent(findRoot(n), k -> new LinkedHashSet<>()).add(n);
            }
        }
        return clusterMembersByRoot;
    }

    // =========================
    //  Queries
    // =========================

    /** The nodes of {@code n}'s cluster, {@code n} included. */
    public Set<EntityNode> clusterOf(EntityNode n) {
        Set<EntityNode> m = clusterMembersByRoot().get(findRoot(n));
        return m != null ? Collections.unmodifiableSet(m) : Set.of(n);
    }

    public boolean areInSameCluster(EntityNode x, EntityNode y) {
        return x.equals(y) || findRoot(x).equals(findRoot(y));
    }

    /** The node of {@code n}'s cluster belonging to {@code dataSource}, if any. */
    public Optional<EntityNode> nodeOfSameClusterIn(EntityNode n, String dataSource) {
        for (EntityNode m : clusterOf(n)) {
            if (m.dataSourceShortName().equals(dataSource)) return Optional.of(m);
        }
        return Optional.empty();
    }

    /** Whether two IRIs denote the same entity: equal, or in the same cluster through any of their nodes. */
    public boolean denoteSameEntity(String iri1, String iri2) {
        if (iri1.equals(iri2)) return true;
        Set<EntityNode> n1 = nodesByIri.get(iri1);
        Set<EntityNode> n2 = nodesByIri.get(iri2);
        if (n1 == null || n2 == null) return false;
        EntityNode root = findRoot(n1.iterator().next());
        for (EntityNode n : n2) if (findRoot(n).equals(root)) return true;
        return false;
    }

    /** Clusters with at least {@code minSize} nodes. */
    public List<Set<EntityNode>> clustersOfMinimumSize(int minSize) {
        List<Set<EntityNode>> out = new ArrayList<>();
        for (Set<EntityNode> m : clusterMembersByRoot().values()) if (m.size() >= minSize) out.add(m);
        return out;
    }

    /** Shortest path between two nodes of the same cluster (empty if they are not connected). */
    public List<PathStep> shortestPath(EntityNode from, EntityNode to) {
        if (from.equals(to) || !areInSameCluster(from, to)) return List.of();
        Map<EntityNode, PathStep> reachedBy = new HashMap<>();
        Deque<EntityNode> queue = new ArrayDeque<>(List.of(from));
        Set<EntityNode> seen = new HashSet<>(List.of(from));
        while (!queue.isEmpty()) {
            EntityNode n = queue.poll();
            if (n.equals(to)) break;
            List<ClusterEdge> edges = new ArrayList<>(edgesByNode.getOrDefault(n, List.of()));
            edges.sort(Comparator.comparing(ClusterEdge::edgeId));     // deterministic paths
            for (ClusterEdge e : edges) {
                if (seen.add(e.otherNode())) {
                    reachedBy.put(e.otherNode(), new PathStep(e.edgeId(), n, e.otherNode()));
                    queue.add(e.otherNode());
                }
            }
        }
        LinkedList<PathStep> pathSteps = new LinkedList<>();
        for (EntityNode n = to; reachedBy.containsKey(n); n = reachedBy.get(n).fromNode()) {
            pathSteps.addFirst(reachedBy.get(n));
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
    public List<String> invariantViolationsOfLinking(EntityNode a, EntityNode b, Collection<? extends MatchLink> rejected, String ignoredLinkId) {
        List<String> out = new ArrayList<>();
        if (a.dataSourceShortName().equals(b.dataSourceShortName())) {
            out.add("Both entities belong to the data source \"" + a.dataSourceShortName() + "\".");
            return out;
        }
        if (areInSameCluster(a, b)) return out;
        Set<EntityNode> ca = clusterOf(a), cb = clusterOf(b);
        for (EntityNode x : ca) {
            for (EntityNode y : cb) {
                if (x.dataSourceShortName().equals(y.dataSourceShortName()) && !x.iri().equals(y.iri())) {
                    out.add(x + " and " + y + " would both be the same entity, but they belong to the same data source \""
                            + x.dataSourceShortName() + "\".");
                }
            }
        }
        for (MatchLink r : rejected) {
            if (r.status != MatchStatus.REJECTED || Objects.equals(r.id, ignoredLinkId)) continue;
            EntityNode ra = EntityNode.of(r.entityA), rb = EntityNode.of(r.entityB);
            if (ca.contains(ra) && cb.contains(rb) || ca.contains(rb) && cb.contains(ra)) {
                out.add(ra + " and " + rb + " were rejected as different entities (link " + r.id + ").");
            }
        }
        return out;
    }

    /** Inconsistencies present in the current links (possible after a sync or an identical IRI). */
    public List<ConflictDto> conflictsIn(Collection<? extends MatchLink> links) {
        List<ConflictDto> out = new ArrayList<>();
        for (Set<EntityNode> cluster : clustersOfMinimumSize(2)) {
            Map<String, Set<EntityNode>> bySource = new TreeMap<>();
            for (EntityNode n : cluster) bySource.computeIfAbsent(n.dataSourceShortName(), k -> new LinkedHashSet<>()).add(n);
            bySource.forEach((source, nodes) -> {
                if (nodes.size() > 1) {
                    ConflictDto c = new ConflictDto();
                    c.kind = "SAME_SOURCE_IN_CLUSTER";
                    nodes.forEach(n -> c.nodes.add(n.toDto()));
                    for (MatchLink l : links) {
                        if (l.status != null && l.status.isConfirmed()
                                && (cluster.contains(EntityNode.of(l.entityA)) || cluster.contains(EntityNode.of(l.entityB)))) {
                            c.linkIds.add(l.id);
                        }
                    }
                    c.message = nodes.size() + " entities of the data source \"" + source
                            + "\" are linked to the same entity; undo one of the links.";
                    out.add(c);
                }
            });
        }
        for (MatchLink l : links) {
            if (l.status == MatchStatus.REJECTED && areInSameCluster(EntityNode.of(l.entityA), EntityNode.of(l.entityB))) {
                ConflictDto c = new ConflictDto();
                c.kind = "REJECTED_INSIDE_CLUSTER";
                c.nodes.add(l.entityA);
                c.nodes.add(l.entityB);
                c.linkIds.add(l.id);
                c.message = "These two entities were rejected as different, but other links make them the same entity.";
                out.add(c);
            }
        }
        return out;
    }
}
