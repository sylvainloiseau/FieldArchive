package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * A direct link (a triple between two entities), with the names of both entities.
 *
 * @param isAlreadyPresent the store already has it (it is not written twice)
 */
public record DirectLinkDto(String subjectIri, String subjectName, String propertyIri, String propertyLabel,
                            String objectIri, String objectName, boolean isAlreadyPresent) {}
