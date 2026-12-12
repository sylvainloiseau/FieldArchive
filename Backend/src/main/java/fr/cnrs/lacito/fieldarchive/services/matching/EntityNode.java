package fr.cnrs.lacito.fieldarchive.services.matching;

import fr.cnrs.lacito.fieldarchive.dtos.matching.EntityNodeDto;

/** An IRI as it appears in one data source. */
public record EntityNode(String dataSourceShortName, String iri) {

    public static EntityNode of(EntityNodeDto dto) {
        return new EntityNode(dto.dataSourceShortName, dto.iri);
    }

    public EntityNodeDto toDto() {
        return new EntityNodeDto(dataSourceShortName, iri);
    }

    @Override
    public String toString() {
        return dataSourceShortName + ":" + iri;
    }
}
