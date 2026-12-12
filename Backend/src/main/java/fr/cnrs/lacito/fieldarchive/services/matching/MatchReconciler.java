package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.dtos.matching.EntityNodeDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.LinkOrigin;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchStatus;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.cluster.MatchClusters;

import java.time.Instant;
import java.util.*;

/**
 * Maintains the INFERRED links so that, inside every cluster, each two nodes of different data
 * sources are joined by exactly one link record: ACCEPTED, MANUAL, or INFERRED.
 *
 * <ul>
 *   <li>a missing pair gets a new INFERRED link;</li>
 *   <li>a PROPOSED link becomes INFERRED (keeping its score and evidence);</li>
 *   <li>a REJECTED link is left alone (it is a conflict, reported elsewhere);</li>
 *   <li>an INFERRED link whose nodes are no longer in one cluster is deleted.</li>
 * </ul>
 * {@code inferredFrom} lists the edges of the shortest path joining the two nodes.
 */
public final class MatchReconciler {

    public record ReconciliationResult(List<MatchLink> inferredLinksAddedOrPromoted, List<MatchLink> inferredLinksRemoved, boolean isMatchingFileChanged) {}

    private MatchReconciler() {}

    public static ReconciliationResult reconcile(MatchingFile matchingFile, MatchClusters clusters) {
        List<MatchLink> inferredLinksAddedOrPromoted = new ArrayList<>();
        List<MatchLink> inferredLinksRemoved = new ArrayList<>();
        boolean isMatchingFileChanged = false;

        Map<String, MatchLink> linkByNodePairKey = new HashMap<>();
        Map<EntityNode, EntityNodeDto> nodeSnapshotByNode = new HashMap<>();
        for (MatchLink link : matchingFile.links) {
            linkByNodePairKey.put(MatchingFileStore.nodePairKey(link), link);
            nodeSnapshotByNode.put(EntityNode.of(link.entityA), link.entityA);
            nodeSnapshotByNode.put(EntityNode.of(link.entityB), link.entityB);
        }

        // 1) INFERRED links that are no longer supported
        Iterator<MatchLink> linkIterator = matchingFile.links.iterator();
        while (linkIterator.hasNext()) {
            MatchLink link = linkIterator.next();
            if (link.status == MatchStatus.INFERRED && !clusters.areInSameCluster(EntityNode.of(link.entityA), EntityNode.of(link.entityB))) {
                linkIterator.remove();
                linkByNodePairKey.remove(MatchingFileStore.nodePairKey(link));
                inferredLinksRemoved.add(link);
                isMatchingFileChanged = true;
            }
        }

        // 2) every pair of nodes of a cluster must be linked
        String now = Instant.now().toString();
        for (Set<EntityNode> cluster : clusters.clustersOfMinimumSize(2)) {
            List<EntityNode> nodes = new ArrayList<>(cluster);
            nodes.sort(Comparator.comparing(EntityNode::dataSourceShortName).thenComparing(EntityNode::iri));
            for (int i = 0; i < nodes.size(); i++) {
                for (int j = i + 1; j < nodes.size(); j++) {
                    EntityNode nodeX = nodes.get(i), nodeY = nodes.get(j);
                    if (nodeX.dataSourceShortName().equals(nodeY.dataSourceShortName()) || nodeX.iri().equals(nodeY.iri())) continue;
                    MatchLink existingLink = linkByNodePairKey.get(MatchingFileStore.nodePairKey(nodeX, nodeY));
                    if (existingLink != null && (existingLink.status.isConfirmed() || existingLink.status == MatchStatus.REJECTED)) continue;
                    List<String> pathEdgeIds = new ArrayList<>();
                    for (MatchClusters.PathStep pathStep : clusters.shortestPath(nodeX, nodeY)) pathEdgeIds.add(pathStep.edgeId());
                    if (existingLink == null) {
                        MatchLink link = new MatchLink();
                        link.id = UUID.randomUUID().toString();
                        link.entityA = copyNodeSnapshot(nodeSnapshotByNode.getOrDefault(nodeX, nodeX.toDto()));
                        link.entityB = copyNodeSnapshot(nodeSnapshotByNode.getOrDefault(nodeY, nodeY.toDto()));
                        MatchingFileStore.putNodesInSourcePairOrder(link);
                        link.status = MatchStatus.INFERRED;
                        link.origin = LinkOrigin.INFERENCE;
                        link.inferredFrom = pathEdgeIds;
                        link.decidedAt = now;
                        matchingFile.links.add(link);
                        linkByNodePairKey.put(MatchingFileStore.nodePairKey(link), link);
                        inferredLinksAddedOrPromoted.add(link);
                        isMatchingFileChanged = true;
                    } else if (existingLink.status == MatchStatus.PROPOSED) {
                        existingLink.status = MatchStatus.INFERRED;
                        existingLink.origin = LinkOrigin.INFERENCE;
                        existingLink.inferredFrom = pathEdgeIds;
                        existingLink.decidedAt = now;
                        inferredLinksAddedOrPromoted.add(existingLink);
                        isMatchingFileChanged = true;
                    } else if (!pathEdgeIds.equals(existingLink.inferredFrom)) {
                        existingLink.inferredFrom = pathEdgeIds;
                        isMatchingFileChanged = true;
                    }
                }
            }
        }
        return new ReconciliationResult(inferredLinksAddedOrPromoted, inferredLinksRemoved, isMatchingFileChanged);
    }

    private static EntityNodeDto copyNodeSnapshot(EntityNodeDto nodeSnapshot) {
        EntityNodeDto nodeSnapshotCopy = new EntityNodeDto(nodeSnapshot.dataSourceShortName, nodeSnapshot.iri);
        nodeSnapshotCopy.displayName = nodeSnapshot.displayName;
        nodeSnapshotCopy.typeIris = new ArrayList<>(nodeSnapshot.typeIris != null ? nodeSnapshot.typeIris : List.of());
        return nodeSnapshotCopy;
    }
}
