package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.dtos.matching.ConceptEvidenceDto;
import fr.cnrs.lacito.fieldarchive.services.matching.candidate.CandidatePair;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConcept;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.ValueResolver;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.function.BiPredicate;

/**
 * Scores a candidate pair: for each concept of the group, the best score over the values of
 * both entities; then the weighted mean over the concepts that could be compared. A concept
 * missing on either side is neutral (it neither helps nor hurts), which is why the evidence
 * rules ({@code requiredConcepts}, {@code minimumComparedWeight}) exist.
 */
public final class PairScorer {

    private final ValueResolver valueResolver;
    private final ComparatorRegistry comparatorRegistry;
    private final BiPredicate<String, String> denoteSameEntity;

    public PairScorer(ValueResolver valueResolver, ComparatorRegistry comparatorRegistry, BiPredicate<String, String> denoteSameEntity) {
        this.valueResolver = valueResolver;
        this.comparatorRegistry = comparatorRegistry;
        this.denoteSameEntity = denoteSameEntity;
    }

    public PairScore scorePair(CandidatePair candidatePair) {
        TypeGroup typeGroup = candidatePair.typeGroup();
        List<ConceptEvidenceDto> evidence = new ArrayList<>();
        Set<String> comparedConceptNames = new HashSet<>();
        double weightedScoreSum = 0, comparedWeight = 0;
        for (MatchingConcept concept : typeGroup.concepts()) {
            List<ComparableValue> valuesA = valueResolver.comparableValuesOf(candidatePair.profileA(), concept);
            List<ComparableValue> valuesB = valueResolver.comparableValuesOf(candidatePair.profileB(), concept);
            if (valuesA.isEmpty() || valuesB.isEmpty()) continue;
            ComparisonContext comparisonContext = new ComparisonContext(concept, denoteSameEntity);
            Optional<MultiValueComparison.BestValuePair> bestValuePair =
                    MultiValueComparison.bestValuePairOf(valuesA, valuesB, comparatorRegistry.comparatorFor(concept.comparator()), comparisonContext);
            if (bestValuePair.isEmpty()) continue;
            ConceptEvidenceDto conceptEvidence = new ConceptEvidenceDto();
            conceptEvidence.conceptName = concept.conceptName();
            conceptEvidence.comparator = concept.comparator().jsonName();
            conceptEvidence.weight = concept.weight();
            conceptEvidence.score = roundToFourDecimals(bestValuePair.get().score());
            conceptEvidence.valueA = bestValuePair.get().valueA().displayText();
            conceptEvidence.valueB = bestValuePair.get().valueB().displayText();
            evidence.add(conceptEvidence);
            comparedConceptNames.add(concept.conceptName());
            weightedScoreSum += bestValuePair.get().score() * concept.weight();
            comparedWeight += concept.weight();
        }
        double score = comparedWeight == 0 ? 0 : weightedScoreSum / comparedWeight;
        boolean areRequiredConceptsCovered = comparedConceptNames.containsAll(typeGroup.requiredConceptNames());
        return new PairScore(candidatePair, typeGroup, roundToFourDecimals(score), comparedWeight, evidence, areRequiredConceptsCovered);
    }

    public static double roundToFourDecimals(double value) {
        return Math.round(value * 10_000) / 10_000.0;
    }
}
