package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.core.DateInterval;
import java.util.OptionalDouble;

/**
 * Two dates precise to the day and equal → 1; intervals overlapping → {@code partialOverlapScore}
 * (0.85 by default, the notebook's value); disjoint → 0.
 */
public class DateComparator implements ValueComparator {

    public static final double DEFAULT_PARTIAL_OVERLAP_SCORE = 0.85;

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        DateInterval dateA = valueA.date(), dateB = valueB.date();
        if (dateA == null || dateB == null) return OptionalDouble.empty();
        if (!dateA.overlaps(dateB)) return OptionalDouble.of(0.0);
        if (dateA.isDayPrecise() && dateB.isDayPrecise() && dateA.start().equals(dateB.start())) return OptionalDouble.of(1.0);
        double partialOverlapScore = comparisonContext.concept() != null
                ? comparisonContext.concept().numberOption("partialOverlapScore", DEFAULT_PARTIAL_OVERLAP_SCORE)
                : DEFAULT_PARTIAL_OVERLAP_SCORE;
        return OptionalDouble.of(partialOverlapScore);
    }
}
