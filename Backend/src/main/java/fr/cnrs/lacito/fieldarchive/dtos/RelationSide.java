package fr.cnrs.lacito.fieldarchive.dtos;

/** The side of an entity in a relation entity that links it. */
public enum RelationSide {
    /** The entity is the relation's source ({@code rico:relationHasSource}). */
    SOURCE,
    /** The entity is the relation's target ({@code rico:relationHasTarget}). */
    TARGET,
    /** The entity is one of the relation's connected entities ({@code rico:relationConnects}). */
    CONNECTED
}
