package fr.cnrs.lacito.fieldarchive.dtos;

/** How a relation class links entities. */
public enum RelationShape {
    /** A source ({@code rico:relationHasSource}) and a target ({@code rico:relationHasTarget}). */
    DIRECTED,
    /** Two or more connected entities ({@code rico:relationConnects}), none privileged. */
    CONNECTING
}
