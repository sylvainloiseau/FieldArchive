package fr.cnrs.lacito.fieldarchive.dtos;

/** A direct link (a triple between two entities), with the names of both entities. */
public record DirectLinkDto(String subjectIri, String subjectName, String propertyIri, String propertyLabel,
                            String objectIri, String objectName) {}
