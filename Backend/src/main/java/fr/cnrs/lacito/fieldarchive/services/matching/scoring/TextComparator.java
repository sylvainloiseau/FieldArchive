package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;

import java.util.OptionalDouble;
import java.util.Set;

/** Jaccard similarity of the content words, for long descriptions. */
public class TextComparator implements ValueComparator {

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        if (valueA.text() == null || valueB.text() == null) return OptionalDouble.empty();
        return jaccard(valueA.text(), valueB.text());
    }

    static OptionalDouble jaccard(String textA, String textB) {
        Set<String> wordsA = TextNormalizer.foldedContentWords(textA);
        Set<String> wordsB = TextNormalizer.foldedContentWords(textB);
        if (wordsA.isEmpty() || wordsB.isEmpty()) return OptionalDouble.empty();
        return OptionalDouble.of(TextNormalizer.jaccardSimilarity(wordsA, wordsB));
    }
}
