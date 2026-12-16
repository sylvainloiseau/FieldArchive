package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * A relation entity that links the entity of an {@link EntityDto}.
 *
 * @param sideOfEntity     the side of the entity in the relation
 * @param relationClassIri the most specific relation class of the relation entity
 * @param relationEntity   the relation entity, read like any entity; its own {@code relations} are empty
 */
public record RelationOfEntityDto(RelationSide sideOfEntity, String relationClassIri, EntityDto relationEntity) {}
