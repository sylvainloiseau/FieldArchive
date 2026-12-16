package fr.cnrs.lacito.fieldarchive.services;

/**
 * What a direct property is for the relation classes: the equivalent property of one of them (FORWARD,
 * from the source to the target, or CONNECTING, between connected entities) or its inverse equivalent
 * property (INVERSE, from the target to the source). Given by {@link OntologyService#directLinkKindOf}.
 */
public record DirectLinkKind(String relationClassIri, Direction direction) {

    public enum Direction { FORWARD, INVERSE, CONNECTING }
}
