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
 */
public final class MatchingExclusions {

    public enum ExclusionReason { ALREADY_MATCHED, IDENTICAL_IRI, REJECTED, INVARIANT }

    private final SourcePair sourcePair;
    private final MatchClusters clusters;
    private final Set<String> rejectedIriPairKeys = new HashSet<>();
    private final List<MatchLink> rejectedLinks = new ArrayList<>();

    private MatchingExclusions(SourcePair sourcePair, MatchClusters clusters) {
        this.sourcePair = sourcePair;
        this.clusters = clusters;
    }

    public static MatchingExclusions forSourcePair(SourcePair sourcePair, Collection<? extends MatchLink> links, MatchClusters clusters) {
        MatchingExclusions e = new MatchingExclusions(sourcePair, clusters);
        for (MatchLink l : links) {
            if (l.status != MatchStatus.REJECTED) continue;
            e.rejectedLinks.add(l);
            if (sourcePair.dataSourceShortNameA().equals(l.entityA.dataSourceShortName) && sourcePair.dataSourceShortNameB().equals(l.entityB.dataSourceShortName)) {
                e.rejectedIriPairKeys.add(l.entityA.iri + "\u0000" + l.entityB.iri);
            }
        }
        return e;
    }

    /** Rule 1: the entity already has a counterpart in {@code otherSource}. */
    public boolean hasCounterpartIn(EntityProfile p, String otherSource) {
        return clusters.nodeOfSameClusterIn(p.node(), otherSource).isPresent();
    }

    /** Rules 2–4 for a ({@code a} from the first source, {@code b} from the second). */
    public Optional<ExclusionReason> exclusionReasonFor(EntityProfile a, EntityProfile b) {
        if (a.iri().equals(b.iri())) return Optional.of(ExclusionReason.IDENTICAL_IRI);
        if (rejectedIriPairKeys.contains(a.iri() + "\u0000" + b.iri())) return Optional.of(ExclusionReason.REJECTED);
        EntityNode na = a.node(), nb = b.node();
        if (clusters.clusterOf(na).size() > 1 || clusters.clusterOf(nb).size() > 1) {
            if (!clusters.invariantViolationsOfLinking(na, nb, rejectedLinks, null).isEmpty()) return Optional.of(ExclusionReason.INVARIANT);
        }
        return Optional.empty();
    }

    public SourcePair sourcePair() {
        return sourcePair;
    }
}
