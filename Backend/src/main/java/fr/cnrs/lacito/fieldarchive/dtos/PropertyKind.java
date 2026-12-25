package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * The kind of the values of a property: entities (IRIs), literals, or either (a *text or link property*: declared
 * without a range and neither owl:ObjectProperty nor owl:DatatypeProperty, nothing is known about its values).
 * UNKNOWN is only the extractor's state before the range is read; it is never in a property definition.
 */
public enum PropertyKind {
    OBJECT_PROPERTY, DATA_PROPERTY, TEXT_OR_LINK_PROPERTY, UNKNOWN
}
