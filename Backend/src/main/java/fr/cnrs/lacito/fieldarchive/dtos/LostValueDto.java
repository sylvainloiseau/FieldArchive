package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * A statement of a relation entity that turning it into direct links deletes.
 *
 * @param value                the literal, or the IRI of the linked entity
 * @param linkedEntityName     the name of the linked entity; null for a literal
 * @param isRelationTheObject  true when the relation is the object of the statement ({@code Record 12 evidences <relation>}):
 *                             {@code value} is then its subject
 */
public record LostValueDto(String propertyIri, String propertyLabel, String value, String linkedEntityName, boolean isRelationTheObject) {}
