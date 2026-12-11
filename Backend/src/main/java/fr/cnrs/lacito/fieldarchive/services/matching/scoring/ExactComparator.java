package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.utils.StringSimilarity;

import java.util.OptionalDouble;

/** 1 when the values are equal (normalised unless {@code caseSensitive}), else 0. */
public class ExactComparator implements ValueComparator {

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        if (valueA.text() == null || valueB.text() == null) return OptionalDouble.empty();
        boolean caseSensitive = comparisonContext.concept() != null && comparisonContext.concept().booleanOption("caseSensitive", false);
        String normalizedA = caseSensitive ? valueA.text().trim() : StringSimilarity.normalizeForMatching(valueA.text());
        String normalizedB = caseSensitive ? valueB.text().trim() : StringSimilarity.normalizeForMatching(valueB.text());
        if (normalizedA.isEmpty() || normalizedB.isEmpty()) return OptionalDouble.empty();
        return OptionalDouble.of(normalizedA.equals(normalizedB) ? 1.0 : 0.0);
    }
}
