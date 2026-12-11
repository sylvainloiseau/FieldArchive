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

    public PairScore scorePair(CandidatePair pair) {
        TypeGroup group = pair.typeGroup();
        List<ConceptEvidenceDto> evidence = new ArrayList<>();
        Set<String> compared = new HashSet<>();
        double weighted = 0, comparedWeight = 0;
        for (MatchingConcept concept : group.concepts()) {
            List<ComparableValue> valuesA = valueResolver.resolve(pair.profileA(), concept);
            List<ComparableValue> valuesB = valueResolver.resolve(pair.profileB(), concept);
            if (valuesA.isEmpty() || valuesB.isEmpty()) continue;
            ComparisonContext ctx = new ComparisonContext(concept, denoteSameEntity);
            Optional<MultiValueComparison.BestValuePair> best =
                    MultiValueComparison.bestValuePairOf(valuesA, valuesB, comparatorRegistry.comparatorFor(concept.comparator()), ctx);
            if (best.isEmpty()) continue;
            ConceptEvidenceDto e = new ConceptEvidenceDto();
            e.concept = concept.conceptName();
            e.comparator = concept.comparator().jsonName();
            e.weight = concept.weight();
            e.score = roundToFourDecimals(best.get().score());
            e.valueA = best.get().valueA().displayText();
            e.valueB = best.get().valueB().displayText();
            evidence.add(e);
            compared.add(concept.conceptName());
            weighted += best.get().score() * concept.weight();
            comparedWeight += concept.weight();
        }
        double score = comparedWeight == 0 ? 0 : weighted / comparedWeight;
        boolean requiredCovered = compared.containsAll(group.requiredConceptNames());
        return new PairScore(pair, group, roundToFourDecimals(score), comparedWeight, evidence, requiredCovered);
    }

    public static double roundToFourDecimals(double v) {
        return Math.round(v * 10_000) / 10_000.0;
    }
}
