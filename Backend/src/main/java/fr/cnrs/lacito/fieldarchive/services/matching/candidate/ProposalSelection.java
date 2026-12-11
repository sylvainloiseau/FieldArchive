package fr.cnrs.lacito.fieldarchive.services.matching.candidate;

import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PairScore;

import java.util.*;

/** Keeps, for every entity, its best proposals only. */
public final class ProposalSelection {

    public static final Comparator<PairScore> BEST_FIRST = Comparator
            .comparingDouble(PairScore::score).reversed()
            .thenComparing(s -> s.candidatePair().profileA().iri())
            .thenComparing(s -> s.candidatePair().profileB().iri());

    private ProposalSelection() {}

    /**
     * A pair survives when it is among the {@code maxPerEntity} best pairs of either of its
     * entities. Deterministic: ties are broken by the IRIs. The result is sorted best first.
     */
    public static List<PairScore> keepBestProposalsPerEntity(List<PairScore> proposablePairs, int maxProposalsPerEntity) {
        List<PairScore> bestFirst = new ArrayList<>(proposablePairs);
        bestFirst.sort(BEST_FIRST);
        Map<EntityNode, Integer> keptProposalCountByNode = new HashMap<>();
        List<PairScore> keptProposals = new ArrayList<>();
        for (PairScore pairScore : bestFirst) {
            int rankForA = keptProposalCountByNode.merge(pairScore.candidatePair().profileA().node(), 1, Integer::sum);
            int rankForB = keptProposalCountByNode.merge(pairScore.candidatePair().profileB().node(), 1, Integer::sum);
            if (rankForA <= maxProposalsPerEntity || rankForB <= maxProposalsPerEntity) keptProposals.add(pairScore);
        }
        return keptProposals;
    }
}
