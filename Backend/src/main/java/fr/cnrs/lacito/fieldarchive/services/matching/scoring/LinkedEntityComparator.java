package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import java.util.OptionalDouble;

/**
 * Two linked entities: 1 when they are the same IRI or already known to be the same entity
 * (same cluster); otherwise the name similarity of their labels, damped by {@code labelFactor}
 * (0.9 by default) since a similar label is weaker evidence than an identity.
 */
public class LinkedEntityComparator implements ValueComparator {

    public static final double DEFAULT_LABEL_FACTOR = 0.9;

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        if (valueA.iri() != null && valueB.iri() != null) {
            boolean isSameEntity = valueA.iri().equals(valueB.iri())
                    || comparisonContext.denoteSameEntity() != null && comparisonContext.denoteSameEntity().test(valueA.iri(), valueB.iri());
            if (isSameEntity) return OptionalDouble.of(1.0);
        }
        if (valueA.text() == null || valueB.text() == null) return OptionalDouble.empty();
        OptionalDouble nameSimilarity = NameComparator.nameSimilarity(valueA.text(), valueB.text());
        if (nameSimilarity.isEmpty()) return nameSimilarity;
        double labelFactor = comparisonContext.concept() != null ? comparisonContext.concept().numberOption("labelFactor", DEFAULT_LABEL_FACTOR) : DEFAULT_LABEL_FACTOR;
        return OptionalDouble.of(labelFactor * nameSimilarity.getAsDouble());
    }
}
