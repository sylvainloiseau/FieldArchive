package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import java.util.OptionalDouble;

/** 1 when the two numbers differ by at most {@code tolerance} (0 by default), else 0. */
public class NumberComparator implements ValueComparator {

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        if (valueA.number() == null || valueB.number() == null) return OptionalDouble.empty();
        double tolerance = comparisonContext.concept() != null ? comparisonContext.concept().numberOption("tolerance", 0) : 0;
        return OptionalDouble.of(Math.abs(valueA.number() - valueB.number()) <= tolerance ? 1.0 : 0.0);
    }
}
