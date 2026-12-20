package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * One value of a SELECT result row, typed so that the SPARQL result table can tell an IRI from a literal.
 *
 * @param valueKind   IRI, LITERAL, or OTHER (a blank node)
 * @param value       the IRI, the literal's lexical form, or the blank node's id
 * @param datatypeIri a literal's datatype; null for a plain string or a language-tagged string
 * @param language    a literal's language tag, else null
 * @param displayName for an IRI that is an entity (it has a statement as subject in a data source): its display
 *                    name; null for any other value, so that the table knows which IRIs open the entity editor
 */
public record SparqlResultCellDto(ValueKind valueKind, String value, String datatypeIri, String language, String displayName) {}
