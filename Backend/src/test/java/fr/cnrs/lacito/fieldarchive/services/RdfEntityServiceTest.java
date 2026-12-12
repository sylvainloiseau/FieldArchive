package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.CreateEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.EntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityTypeDto;
import fr.cnrs.lacito.fieldarchive.dtos.ReplaceInternalPartOfEntityRequest;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Writes and reads of entities in the internal data source. */
class RdfEntityServiceTest extends OpenProjectTestBase {

    static EntityPropertyDto propertyOf(EntityDto entity, String predicateIri) {
        return entity.properties.stream().filter(property -> property.predicateIri.equals(predicateIri)).findFirst().orElse(null);
    }

    @Test
    void aPropertySentWithoutValuesRemovesItsInternalValues() {
        EntityDto created = createPersonNamed("Ada");
        assertThat(propertyOf(created, RDFS_LABEL)).isNotNull();

        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        EntityPropertyDto labelWithoutValues = literalProperty(RDFS_LABEL, "unused");
        labelWithoutValues.values = null;
        request.properties = List.of(labelWithoutValues);
        request.typeIris = List.of(RICO_PERSON);

        EntityDto replaced = entityService.replaceInternalPartOfEntity(created.iri, request);

        assertThat(propertyOf(replaced, RDFS_LABEL)).isNull();
    }

    @Test
    void internalValuesAndTypesCarryTheShortNameOfTheInternalSource() {
        EntityDto created = createPersonNamed("Ada");

        assertThat(propertyOf(created, RDFS_LABEL).values).extracting(value -> value.dataSourceShortName).containsOnly("alpha_internal");
        assertThat(created.types).extracting(type -> type.dataSourceShortName).containsOnly("alpha_internal");
    }

    @Test
    void anEntityTypeCanBeGivenAsARicoOrRicCurie() {
        for (String typeCurie : List.of("rico:Person", "ric:Person")) {
            CreateEntityRequest request = new CreateEntityRequest();
            EntityTypeDto type = new EntityTypeDto();
            type.iri = typeCurie;
            request.types = List.of(type);

            EntityDto created = entityService.createEntity(request);

            assertThat(created.types).extracting(createdType -> createdType.iri).containsExactly(RICO_PERSON);
            assertThat(created.iri).startsWith("http://ex.org/alpha/Person/");
        }
    }
}
