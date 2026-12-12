package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.services.matching.config.ComparatorKind;

import java.util.EnumMap;
import java.util.Map;

/** The comparator implementation of each {@link ComparatorKind}. */
public final class ComparatorRegistry {

    private final Map<ComparatorKind, ValueComparator> comparatorByKind = new EnumMap<>(ComparatorKind.class);

    public ComparatorRegistry() {
        comparatorByKind.put(ComparatorKind.AUTO, new AutoComparator());
        comparatorByKind.put(ComparatorKind.STRING, new StringComparator());
        comparatorByKind.put(ComparatorKind.NAME, new NameComparator());
        comparatorByKind.put(ComparatorKind.TEXT, new TextComparator());
        comparatorByKind.put(ComparatorKind.EXACT, new ExactComparator());
        comparatorByKind.put(ComparatorKind.DATE, new DateComparator());
        comparatorByKind.put(ComparatorKind.NUMBER, new NumberComparator());
        comparatorByKind.put(ComparatorKind.LINKED_ENTITY, new LinkedEntityComparator());
    }

    public ValueComparator comparatorFor(ComparatorKind kind) {
        return comparatorByKind.get(kind);
    }
}
