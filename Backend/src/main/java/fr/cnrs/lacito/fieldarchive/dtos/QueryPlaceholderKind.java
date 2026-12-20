package fr.cnrs.lacito.fieldarchive.dtos;

/** What a query placeholder ({@code {{name}}}) stands for, which decides its input on the SPARQL page. */
public enum QueryPlaceholderKind {
    ENTITY, TYPE, PROPERTY, DATA_SOURCE, TEXT
}
