package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.utils.StringSimilarity;

import java.util.OptionalDouble;

/**
 * Indel ratio of the normalised texts (= {@code fuzz.ratio}/100 of the notebook). Long texts
 * (over {@value #LONG_TEXT} characters) are compared as bags of words instead.
 */
public class StringComparator implements ValueComparator {

    static final int LONG_TEXT = 200;

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        if (valueA.text() == null || valueB.text() == null) return OptionalDouble.empty();
        String normalizedA = StringSimilarity.normalizeForMatching(valueA.text());
        String normalizedB = StringSimilarity.normalizeForMatching(valueB.text());
        if (normalizedA.isEmpty() || normalizedB.isEmpty()) return OptionalDouble.empty();
        if (normalizedA.length() > LONG_TEXT || normalizedB.length() > LONG_TEXT) return TextComparator.jaccard(valueA.text(), valueB.text());
        return OptionalDouble.of(StringSimilarity.indelRatio(normalizedA, normalizedB));
    }
}
