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
    private final Map<String, ComparatorOptionType> optionTypeByName;

    ComparatorKind(String jsonName, Map<String, ComparatorOptionType> optionTypeByName) {
        this.jsonName = jsonName;
        this.optionTypeByName = optionTypeByName;
    }

    public String jsonName() {
        return jsonName;
    }

    public Map<String, ComparatorOptionType> optionTypeByName() {
        return optionTypeByName;
    }

    public static Optional<ComparatorKind> fromJsonName(String jsonName) {
        return Arrays.stream(values()).filter(kind -> kind.jsonName.equals(jsonName)).findFirst();
    }
}
