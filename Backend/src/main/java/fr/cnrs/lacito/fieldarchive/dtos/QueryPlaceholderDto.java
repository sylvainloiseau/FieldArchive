package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * A query placeholder: a value left for the user in a demo or saved query, written {@code {{name}}} in its text.
 *
 * @param name       the name between the double braces
 * @param kind       what it stands for
 * @param label      the label of its input; the name when null
 * @param typeIri    for an ENTITY, the type (and subtypes) the entity search is restricted to; null for any
 * @param defaultIri for a TYPE, PROPERTY or ENTITY, the value given at first; null for none
 */
public record QueryPlaceholderDto(String name, QueryPlaceholderKind kind, String label, String typeIri, String defaultIri) {}
