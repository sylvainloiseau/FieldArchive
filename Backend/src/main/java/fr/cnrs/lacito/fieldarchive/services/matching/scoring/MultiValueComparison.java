package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import java.util.List;
import java.util.Optional;
import java.util.OptionalDouble;

/** The best score over every combination of the values of two multi-valued concepts. */
public final class MultiValueComparison {

    /** At most this many values per side are compared, to bound the cost. */
    public static final int MAX_VALUES_PER_SIDE = 20;

    public record BestValuePair(double score, ComparableValue valueA, ComparableValue valueB) {}

    private MultiValueComparison() {}

    public static Optional<BestValuePair> bestValuePairOf(List<ComparableValue> valuesA, List<ComparableValue> valuesB,
                                          ValueComparator valueComparator, ComparisonContext comparisonContext) {
        BestValuePair bestValuePair = null;
        List<ComparableValue> limitedValuesA = valuesA.subList(0, Math.min(valuesA.size(), MAX_VALUES_PER_SIDE));
        List<ComparableValue> limitedValuesB = valuesB.subList(0, Math.min(valuesB.size(), MAX_VALUES_PER_SIDE));
        for (ComparableValue valueA : limitedValuesA) {
            for (ComparableValue valueB : limitedValuesB) {
                OptionalDouble valueScore = valueComparator.compare(valueA, valueB, comparisonContext);
                if (valueScore.isPresent() && (bestValuePair == null || valueScore.getAsDouble() > bestValuePair.score())) {
                    bestValuePair = new BestValuePair(valueScore.getAsDouble(), valueA, valueB);
                    if (bestValuePair.score() >= 1.0) return Optional.of(bestValuePair);
                }
            }
        }
        return Optional.ofNullable(bestValuePair);
    }
}
