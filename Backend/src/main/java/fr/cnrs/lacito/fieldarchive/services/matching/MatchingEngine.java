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

    public MatchingEngine(CompiledMatchingConfiguration configuration, Function<String, Set<String>> typeIriAndSubtypeIris,
                          ValueResolver valueResolver) {
        this.configuration = configuration;
        this.typeGroupResolver = new TypeGroupResolver(configuration, typeIriAndSubtypeIris);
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
    public MatchingEngineResult run(SourcePair sourcePair, EntityProfiles profilesOfSourceA, EntityProfiles profilesOfSourceB,
                      Collection<? extends MatchLink> links, MatchClusters clusters, int identicalIriCount) {
        MatchingRunSummaryDto runSummary = new MatchingRunSummaryDto();
        runSummary.dataSourceShortNameA = sourcePair.dataSourceShortNameA();
        runSummary.dataSourceShortNameB = sourcePair.dataSourceShortNameB();
        runSummary.algorithmVersion = ALGORITHM_VERSION;
        runSummary.configurationHash = configuration.configurationHash();
        runSummary.entityCountA = profilesOfSourceA.size();
        runSummary.entityCountB = profilesOfSourceB.size();
        runSummary.identicalIriCount = identicalIriCount;

        MatchingExclusions exclusions = MatchingExclusions.forSourcePair(sourcePair, links, clusters);
        PairScorer pairScorer = newPairScorer(clusters);
        List<PairScore> allScoredPairs = new ArrayList<>();
        List<PairScore> proposablePairs = new ArrayList<>();
        new CandidateGenerator(configuration, typeGroupResolver, valueResolver).generateCandidatePairs(profilesOfSourceA, profilesOfSourceB, exclusions, runSummary, candidatePair -> {
            PairScore pairScore = pairScorer.scorePair(candidatePair);
            allScoredPairs.add(pairScore);
            switch (pairScore.outcome()) {
                case PROPOSABLE -> proposablePairs.add(pairScore);
                case BELOW_THRESHOLD -> runSummary.belowThresholdCount++;
                case INSUFFICIENT_EVIDENCE -> runSummary.insufficientEvidenceCount++;
            }
        });
        List<PairScore> proposals = ProposalSelection.keepBestProposalsPerEntity(
                proposablePairs, configuration.defaults().maxProposalsPerEntity());
        runSummary.proposalCount = proposals.size();
        for (PairScore proposal : proposals) runSummary.proposalCountByTypeGroupId.merge(proposal.typeGroup().id(), 1, Integer::sum);
        return new MatchingEngineResult(proposals, allScoredPairs, runSummary);
    }
}
