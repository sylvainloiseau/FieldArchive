package fr.cnrs.lacito.fieldarchive.services.matching.config;

import java.util.Arrays;
import java.util.Map;
import java.util.Optional;

/** The comparators a concept may use, with the options each one accepts. */
public enum ComparatorKind {
    AUTO("auto", Map.of()),
    STRING("string", Map.of()),
    NAME("name", Map.of()),
    TEXT("text", Map.of()),
    EXACT("exact", Map.of("caseSensitive", ComparatorOptionType.BOOLEAN)),
    DATE("date", Map.of("partialOverlapScore", ComparatorOptionType.UNIT_INTERVAL)),
    NUMBER("number", Map.of("tolerance", ComparatorOptionType.NON_NEGATIVE)),
    LINKED_ENTITY("linkedEntity", Map.of("labelFactor", ComparatorOptionType.UNIT_INTERVAL));

    /** How an option value is validated. */
    public enum ComparatorOptionType { BOOLEAN, UNIT_INTERVAL, NON_NEGATIVE }

    private final String jsonName;
    private final Map<String, ComparatorOptionType> options;

    ComparatorKind(String jsonName, Map<String, ComparatorOptionType> options) {
        this.jsonName = jsonName;
        this.options = options;
    }

    public String jsonName() {
        return jsonName;
    }

    public Map<String, ComparatorOptionType> options() {
        return options;
    }

    public static Optional<ComparatorKind> fromJson(String name) {
        return Arrays.stream(values()).filter(k -> k.jsonName.equals(name)).findFirst();
    }
}
