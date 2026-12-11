package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import java.util.OptionalDouble;

/** Chooses a comparator from the kinds of the two values; values of different kinds are not comparable. */
public class AutoComparator implements ValueComparator {

    private final ValueComparator stringComparator = new StringComparator();
    private final ValueComparator dateComparator = new DateComparator();
    private final ValueComparator numberComparator = new NumberComparator();
    private final ValueComparator linkedEntityComparator = new LinkedEntityComparator();

    @Override
    public OptionalDouble compare(ComparableValue valueA, ComparableValue valueB, ComparisonContext comparisonContext) {
        ComparableValue.ComparableValueKind kindA = valueA.kind(), kindB = valueB.kind();
        if (kindA == ComparableValue.ComparableValueKind.ENTITY || kindB == ComparableValue.ComparableValueKind.ENTITY) {
            boolean isComparableAsEntity = kindA == ComparableValue.ComparableValueKind.ENTITY ? kindB == ComparableValue.ComparableValueKind.ENTITY || kindB == ComparableValue.ComparableValueKind.TEXT
                    : kindA == ComparableValue.ComparableValueKind.TEXT;
            return isComparableAsEntity ? linkedEntityComparator.compare(valueA, valueB, comparisonContext) : OptionalDouble.empty();
        }
        if (kindA != kindB) return OptionalDouble.empty();
        return switch (kindA) {
            case TEXT -> stringComparator.compare(valueA, valueB, comparisonContext);
            case DATE -> dateComparator.compare(valueA, valueB, comparisonContext);
            case NUMBER -> numberComparator.compare(valueA, valueB, comparisonContext);
            case ENTITY -> linkedEntityComparator.compare(valueA, valueB, comparisonContext);
        };
    }
}
