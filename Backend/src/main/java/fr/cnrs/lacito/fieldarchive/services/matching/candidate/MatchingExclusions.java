package fr.cnrs.lacito.fieldarchive.services.matching.candidate;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchStatus;
import fr.cnrs.lacito.fieldarchive.services.matching.SourcePair;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.cluster.MatchClusters;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.EntityProfile;

import java.util.*;

/**
 * The pairs a run must not propose for a pair of data sources (A, B):
 * <ol>
 *   <li>an entity whose cluster already has a node in the other source (matched, by an accepted,
 *       manual or inferred link, or by an identical IRI);</li>
 *   <li>two identical IRIs;</li>
 *   <li>a rejected pair;</li>
 *   <li>a pair whose confirmation would break an invariant (two IRIs of one source in a cluster,
 *       or two rejected entities in a cluster).</li>
 * </ol>
 * Rule 1 is applied per entity, before any pair is formed ({@link #hasCounterpartIn}, used by
 * {@code CandidateGenerator.eligibleProfiles}); rules 2–4 per pair ({@link #exclusionReasonFor}).
 */
public final class MatchingExclusions {

    /** Why a pair is excluded (rules 2–4; rule 1 excludes entities, not pairs). */
    public enum ExclusionReason { IDENTICAL_IRI, REJECTED, INVARIANT }

    private final SourcePair sourcePair;
    private final MatchClusters clusters;
    private final Set<String> rejectedIriPairKeys = new HashSet<>();
    private final List<MatchLink> rejectedLinks = new ArrayList<>();

    private MatchingExclusions(SourcePair sourcePair, MatchClusters clusters) {
        this.sourcePair = sourcePair;
        this.clusters = clusters;
    }

    public static MatchingExclusions forSourcePair(SourcePair sourcePair, Collection<? extends MatchLink> links, MatchClusters clusters) {
        MatchingExclusions exclusions = new MatchingExclusions(sourcePair, clusters);
        for (MatchLink link : links) {
            if (link.status != MatchStatus.REJECTED) continue;
            exclusions.rejectedLinks.add(link);
            if (sourcePair.dataSourceShortNameA().equals(link.entityA.dataSourceShortName) && sourcePair.dataSourceShortNameB().equals(link.entityB.dataSourceShortName)) {
                exclusions.rejectedIriPairKeys.add(link.entityA.iri + "\u0000" + link.entityB.iri);
            }
        }
        return exclusions;
    }

    /** Rule 1: the entity already has a counterpart in {@code otherSource}. */
    public boolean hasCounterpartIn(EntityProfile profile, String otherDataSourceShortName) {
        return clusters.nodeOfSameClusterIn(profile.node(), otherDataSourceShortName).isPresent();
    }

    /** Rules 2–4 for a ({@code a} from the first source, {@code b} from the second). */
    public Optional<ExclusionReason> exclusionReasonFor(EntityProfile profileA, EntityProfile profileB) {
        if (profileA.iri().equals(profileB.iri())) return Optional.of(ExclusionReason.IDENTICAL_IRI);
        if (rejectedIriPairKeys.contains(profileA.iri() + "\u0000" + profileB.iri())) return Optional.of(ExclusionReason.REJECTED);
        EntityNode nodeA = profileA.node(), nodeB = profileB.node();
        if (clusters.clusterOf(nodeA).size() > 1 || clusters.clusterOf(nodeB).size() > 1) {
            if (!clusters.invariantViolationsOfLinking(nodeA, nodeB, rejectedLinks, null).isEmpty()) return Optional.of(ExclusionReason.INVARIANT);
        }
        return Optional.empty();
    }

    public SourcePair sourcePair() {
        return sourcePair;
    }
}
