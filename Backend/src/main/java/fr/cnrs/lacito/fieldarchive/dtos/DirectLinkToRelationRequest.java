package fr.cnrs.lacito.fieldarchive.dtos;

/** Body of {@code POST /entities/relations/from-direct-link}: the internal direct link to turn into a relation. */
public record DirectLinkToRelationRequest(String subjectIri, String propertyIri, String objectIri) {}
