package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import java.util.OptionalDouble;

/** Chooses a comparator from the kinds of the two values; values of different kinds are not comparable. */
public class AutoComparator implements ValueComparator {

    private final ValueComparator stringComparator = new StringComparator();
    private final ValueComparator dateComparator = new DateComparator();
    private final ValueComparator numberComparator = new NumberComparator();
    private final ValueComparator linkedEntityComparator = new LinkedEntityComparator();

    @Override
    public OptionalDouble compare(ComparableValue a, ComparableValue b, ComparisonContext ctx) {
        ComparableValue.ComparableValueKind ka = a.kind(), kb = b.kind();
        if (ka == ComparableValue.ComparableValueKind.ENTITY || kb == ComparableValue.ComparableValueKind.ENTITY) {
            boolean other = ka == ComparableValue.ComparableValueKind.ENTITY ? kb == ComparableValue.ComparableValueKind.ENTITY || kb == ComparableValue.ComparableValueKind.TEXT
                    : ka == ComparableValue.ComparableValueKind.TEXT;
            return other ? linkedEntityComparator.compare(a, b, ctx) : OptionalDouble.empty();
        }
        if (ka != kb) return OptionalDouble.empty();
        return switch (ka) {
            case TEXT -> stringComparator.compare(a, b, ctx);
            case DATE -> dateComparator.compare(a, b, ctx);
            case NUMBER -> numberComparator.compare(a, b, ctx);
            case ENTITY -> linkedEntityComparator.compare(a, b, ctx);
        };
    }
}
