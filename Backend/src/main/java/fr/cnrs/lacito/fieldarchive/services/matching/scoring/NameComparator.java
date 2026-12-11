package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.utils.StringSimilarity;

import java.util.OptionalDouble;

/** Best of the indel ratio and the token-sort ratio: "Dupont, Jean" = "Jean Dupont". */
public class NameComparator implements ValueComparator {

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        if (valueA.text() == null || valueB.text() == null) return OptionalDouble.empty();
        return nameSimilarity(valueA.text(), valueB.text());
    }

    static OptionalDouble nameSimilarity(String textA, String textB) {
        String normalizedA = StringSimilarity.normalizeForMatching(textA);
        String normalizedB = StringSimilarity.normalizeForMatching(textB);
        if (normalizedA.isEmpty() || normalizedB.isEmpty()) return OptionalDouble.empty();
        return OptionalDouble.of(Math.max(StringSimilarity.indelRatio(normalizedA, normalizedB), StringSimilarity.tokenSortRatio(textA, textB)));
    }
}
