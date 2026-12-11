package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingRunSummaryDto;
import fr.cnrs.lacito.fieldarchive.services.matching.candidate.CandidateGenerator;
import fr.cnrs.lacito.fieldarchive.services.matching.candidate.MatchingExclusions;
import fr.cnrs.lacito.fieldarchive.services.matching.candidate.ProposalSelection;
import fr.cnrs.lacito.fieldarchive.services.matching.SourcePair;
import fr.cnrs.lacito.fieldarchive.services.matching.cluster.MatchClusters;
import fr.cnrs.lacito.fieldarchive.services.matching.config.CompiledMatchingConfiguration;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.EntityProfiles;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.TypeGroupResolver;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.ValueResolver;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.ComparatorRegistry;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PairScore;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PairScorer;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.function.Function;
import java.util.Set;

/**
 * The matching algorithm on already loaded profiles, without any storage: exclusions,
 * candidate generation, scoring, selection of the best proposals. Used by a run and by the
 * configuration preview.
 */
public final class MatchingEngine {

    public static final int ALGORITHM_VERSION = 1;

    /** @param scores every scored candidate (for the preview's histogram) */
    public record MatchingEngineResult(List<PairScore> proposals, List<PairScore> allScoredPairs, MatchingRunSummaryDto summary) {}

    private final CompiledMatchingConfiguration configuration;
    private final TypeGroupResolver typeGroupResolver;
    private final ValueResolver valueResolver;
    private final ComparatorRegistry comparatorRegistry = new ComparatorRegistry();

    public MatchingEngine(CompiledMatchingConfiguration configuration, Function<String, Set<String>> expandWithSubtypes,
                          ValueResolver valueResolver) {
        this.configuration = configuration;
        this.typeGroupResolver = new TypeGroupResolver(configuration, expandWithSubtypes);
        this.valueResolver = valueResolver;
    }

    public TypeGroupResolver typeGroupResolver() {
        return typeGroupResolver;
    }

    public PairScorer newPairScorer(MatchClusters clusters) {
        return new PairScorer(valueResolver, comparatorRegistry, clusters::denoteSameEntity);
    }

    /**
     * @param first  profiles of {@code pair.first()}
     * @param second profiles of {@code pair.second()}
     */
    public MatchingEngineResult run(SourcePair pair, EntityProfiles first, EntityProfiles second,
                      Collection<? extends MatchLink> links, MatchClusters clusters, int identicalIriCount) {
        MatchingRunSummaryDto summary = new MatchingRunSummaryDto();
        summary.dataSourceShortNameA = pair.dataSourceShortNameA();
        summary.dataSourceShortNameB = pair.dataSourceShortNameB();
        summary.algorithmVersion = ALGORITHM_VERSION;
        summary.configurationHash = configuration.configurationHash();
        summary.entityCountA = first.size();
        summary.entityCountB = second.size();
        summary.identicalIriCount = identicalIriCount;

        MatchingExclusions exclusions = MatchingExclusions.forSourcePair(pair, links, clusters);
        PairScorer pairScorer = newPairScorer(clusters);
        List<PairScore> scores = new ArrayList<>();
        List<PairScore> proposable = new ArrayList<>();
        new CandidateGenerator(configuration, typeGroupResolver, valueResolver).generateCandidatePairs(first, second, exclusions, summary, candidate -> {
            PairScore s = pairScorer.scorePair(candidate);
            scores.add(s);
            switch (s.outcome()) {
                case PROPOSABLE -> proposable.add(s);
                case BELOW_THRESHOLD -> summary.belowThresholdCount++;
                case INSUFFICIENT_EVIDENCE -> summary.insufficientEvidenceCount++;
            }
        });
        List<PairScore> proposals = ProposalSelection.keepBestProposalsPerEntity(
                proposable, configuration.defaults().maxProposalsPerEntity());
        summary.proposalCount = proposals.size();
        for (PairScore p : proposals) summary.proposalCountByTypeGroupId.merge(p.typeGroup().id(), 1, Integer::sum);
        return new MatchingEngineResult(proposals, scores, summary);
    }
}
