package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * Whether something (a data source, an entity, a type or a value) belongs to the internal data
 * source (editable) or to an external one (read-only). In the metadata graph the data source
 * type is stored in lower case ({@link #storedValue()}).
 */
public enum DataSourceKind {
    INTERNAL, EXTERNAL;

    /** The literal of {@code app:sourceType}: "internal" or "external". */
    public String storedValue() {
        return name().toLowerCase();
    }

    /** The kind of a stored {@code app:sourceType} literal; null when absent or unknown. */
    public static DataSourceKind fromStoredValue(String storedValue) {
        if (storedValue == null) return null;
        for (DataSourceKind kind : values()) if (kind.storedValue().equalsIgnoreCase(storedValue.trim())) return kind;
        return null;
    }

    public static DataSourceKind fromIsInternal(boolean isInternal) {
        return isInternal ? INTERNAL : EXTERNAL;
    }
}
