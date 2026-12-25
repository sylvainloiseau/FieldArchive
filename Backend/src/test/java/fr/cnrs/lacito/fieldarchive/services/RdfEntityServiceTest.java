package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.dtos.CreateEntityRequest;
import fr.cnrs.lacito.fieldarchive.dtos.EntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityTypeDto;
import fr.cnrs.lacito.fieldarchive.dtos.ReplaceInternalPartOfEntityRequest;
import fr.cnrs.lacito.fieldarchive.core.LiteralDatatypes;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyValueDto;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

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
    void aValueOfAPropertyOfNoDefinedOntologyIsDeletedBySendingTheOthers() {
        String dctermsTitle = "http://purl.org/dc/terms/title";
        EntityDto created = createPersonNamed("Ada");
        EntityPropertyDto twoTitles = literalProperty(dctermsTitle, "First title");
        EntityPropertyValueDto secondTitle = new EntityPropertyValueDto();
        secondTitle.value = "Second title";
        twoTitles.values.add(secondTitle);
        ReplaceInternalPartOfEntityRequest addTitles = new ReplaceInternalPartOfEntityRequest();
        addTitles.properties = List.of(twoTitles);
        addTitles.typeIris = List.of(RICO_PERSON);
        assertThat(propertyOf(entityService.replaceInternalPartOfEntity(created.iri, addTitles), dctermsTitle).values).hasSize(2);

        ReplaceInternalPartOfEntityRequest deleteFirstTitle = new ReplaceInternalPartOfEntityRequest();
        deleteFirstTitle.properties = List.of(literalProperty(dctermsTitle, "Second title"));
        deleteFirstTitle.typeIris = List.of(RICO_PERSON);
        EntityDto replaced = entityService.replaceInternalPartOfEntity(created.iri, deleteFirstTitle);

        assertThat(propertyOf(replaced, dctermsTitle).values).extracting(value -> value.value).containsExactly("Second title");
    }

    @Test
    void aPropertyHoldingALiteralAndAnIriIsReadAndSavedWithTheKindOfEachValue() {
        String dcCreator = "http://purl.org/dc/elements/1.1/creator";
        EntityDto linkedPerson = createPersonNamed("Jean Dupont");
        EntityDto record = createPersonNamed("Ada");
        EntityPropertyDto creators = literalProperty(dcCreator, "Anonymous");
        EntityPropertyValueDto linkedCreator = new EntityPropertyValueDto();
        linkedCreator.valueKind = ValueKind.IRI;
        linkedCreator.value = linkedPerson.iri;
        creators.values.add(linkedCreator);
        ReplaceInternalPartOfEntityRequest addCreators = new ReplaceInternalPartOfEntityRequest();
        addCreators.properties = List.of(creators);
        addCreators.typeIris = List.of(RICO_PERSON);

        EntityDto saved = entityService.replaceInternalPartOfEntity(record.iri, addCreators);
        // saved again as read: nothing changes
        ReplaceInternalPartOfEntityRequest saveAsRead = new ReplaceInternalPartOfEntityRequest();
        saveAsRead.properties = List.of(propertyOf(saved, dcCreator));
        saveAsRead.typeIris = List.of(RICO_PERSON);
        EntityDto savedAgain = entityService.replaceInternalPartOfEntity(record.iri, saveAsRead);

        for (EntityDto entity : List.of(saved, savedAgain)) {
            assertThat(propertyOf(entity, dcCreator).values)
                    .extracting(value -> value.valueKind + " " + value.value)
                    .containsExactlyInAnyOrder("LITERAL Anonymous", "IRI " + linkedPerson.iri);
            assertThat(propertyOf(entity, dcCreator).values).filteredOn(value -> value.valueKind == ValueKind.IRI)
                    .extracting(value -> value.linkedEntityName).containsExactly("Jean Dupont");
        }
    }

    @Test
    void aValueWithoutKindTakesTheKindOfItsProperty() {
        EntityDto created = createPersonNamed("Ada");
        EntityPropertyDto label = literalProperty(RDFS_LABEL, "Ada Lovelace");
        label.values.get(0).valueKind = null;
        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        request.properties = List.of(label);
        request.typeIris = List.of(RICO_PERSON);

        EntityDto replaced = entityService.replaceInternalPartOfEntity(created.iri, request);

        assertThat(propertyOf(replaced, RDFS_LABEL).values).extracting(value -> value.valueKind + " " + value.value)
                .containsExactly("LITERAL Ada Lovelace");
    }

    @Test
    void theBookkeepingDatesAreNeitherReplacedNorDeletedByTheEditor() {
        EntityDto created = createPersonNamed("Ada");
        String createdAt = propertyOf(created, InternalDataBookkeeping.DCTERMS_CREATED).values.get(0).value;
        EntityPropertyDto createdWithoutValues = literalProperty(InternalDataBookkeeping.DCTERMS_CREATED, "unused");
        createdWithoutValues.values = null;
        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        request.properties = List.of(createdWithoutValues, literalProperty(InternalDataBookkeeping.DCTERMS_MODIFIED, "2000-01-01T00:00:00Z"));
        request.typeIris = List.of(RICO_PERSON);

        EntityDto replaced = entityService.replaceInternalPartOfEntity(created.iri, request);

        assertThat(propertyOf(replaced, InternalDataBookkeeping.DCTERMS_CREATED).values).extracting(value -> value.value).containsExactly(createdAt);
        assertThat(propertyOf(replaced, InternalDataBookkeeping.DCTERMS_MODIFIED).values).extracting(value -> value.value)
                .hasSize(1).doesNotContain("2000-01-01T00:00:00Z");
    }

    @Test
    void aLimitedListOfEntitySummariesStopsAtTheLimit() {
        for (String name : List.of("Ada", "Bea", "Cleo")) createPersonNamed(name);

        assertThat(entityService.listEntitySummariesOfTypes(List.of(RICO_PERSON), true, 2)).hasSize(2);
        assertThat(entityService.listEntitySummariesOfTypes(List.of(RICO_PERSON), true, 10)).extracting(summary -> summary.displayName)
                .containsExactly("Ada", "Bea", "Cleo");
    }

    @Test
    void theEntitiesOfAnyTypeAreThoseOfTheDataSources() {
        createPersonNamed("Ada");
        CreateEntityRequest placeRequest = new CreateEntityRequest();
        EntityTypeDto placeType = new EntityTypeDto();
        placeType.iri = "https://www.ica.org/standards/RiC/ontology#Place";
        placeRequest.types = List.of(placeType);
        placeRequest.properties = List.of(literalProperty(RDFS_LABEL, "Paris"));
        entityService.createEntity(placeRequest);

        assertThat(entityService.listEntitySummariesOfAnyType(10)).extracting(summary -> summary.displayName).containsExactly("Ada", "Paris");
        assertThat(entityService.listEntitySummariesOfAnyType(1)).hasSize(1);
    }

    @Test
    void theSearchByNameTakesSeveralTypes() {
        createPersonNamed("Paris Hilton");
        CreateEntityRequest placeRequest = new CreateEntityRequest();
        EntityTypeDto placeType = new EntityTypeDto();
        placeType.iri = "https://www.ica.org/standards/RiC/ontology#Place";
        placeRequest.types = List.of(placeType);
        placeRequest.properties = List.of(literalProperty(RDFS_LABEL, "Paris"));
        entityService.createEntity(placeRequest);

        assertThat(entityService.searchEntitiesByNameAmongTypes("Paris", List.of(placeType.iri), 10)).extracting(candidate -> candidate.displayName)
                .containsExactly("Paris");
        assertThat(entityService.searchEntitiesByNameAmongTypes("Paris", List.of(placeType.iri, RICO_PERSON), 10)).hasSize(2);
        assertThat(entityService.searchEntitiesByNameAmongTypes("Paris", List.of(), 10)).hasSize(2);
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

    static final String RICO_BIRTH_DATE = "https://www.ica.org/standards/RiC/ontology#birthDate";
    static final String XSD = "http://www.w3.org/2001/XMLSchema#";

    /** Replaces the internal values of one predicate of a new person by one literal, then answers the stored value. */
    EntityPropertyValueDto saveLiteral(String predicateIri, String value, String datatype, String languageTag) {
        EntityDto created = createPersonNamed("Ada");
        EntityPropertyDto property = literalProperty(predicateIri, value);
        property.values.get(0).datatype = datatype;
        property.values.get(0).languageTag = languageTag;
        ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
        request.properties = List.of(property);
        request.typeIris = List.of(RICO_PERSON);
        EntityDto replaced = entityService.replaceInternalPartOfEntity(created.iri, request);
        return propertyOf(replaced, predicateIri).values.get(0);
    }

    @Test
    void aValueTypedRdfsLiteralIsWrittenAsAPlainLiteral() {
        EntityPropertyValueDto stored = saveLiteral(RICO_BIRTH_DATE, "1948", RDFS.LITERAL.stringValue(), null);

        assertThat(stored.datatype).isEqualTo(XSD + "string");
    }

    @Test
    void aValueKeepsItsDatatypeWhenItsLexicalFormFits() {
        assertThat(saveLiteral(RICO_BIRTH_DATE, "1948-03", XSD + "gYearMonth", null).datatype).isEqualTo(XSD + "gYearMonth");
        assertThat(saveLiteral(RICO_BIRTH_DATE, "1948-03~", LiteralDatatypes.EDTF_DATATYPE_IRI, null).datatype)
                .isEqualTo(LiteralDatatypes.EDTF_DATATYPE_IRI);
        assertThat(saveLiteral(RICO_BIRTH_DATE, "12", "xsd:integer", null).datatype).isEqualTo(XSD + "integer");
    }

    @Test
    void aValueWhoseLexicalFormDoesNotFitItsDatatypeIsRefused() {
        assertThatThrownBy(() -> saveLiteral(RICO_BIRTH_DATE, "xxx", XSD + "date", null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("xsd:date");
        assertThatThrownBy(() -> saveLiteral(RICO_BIRTH_DATE, "xxx", LiteralDatatypes.EDTF_DATATYPE_IRI, null))
                .isInstanceOf(BadRequestException.class).hasMessageContaining("EDTF");
    }

    @Test
    void aValueWithALanguageTagIsALanguageString() {
        EntityPropertyValueDto stored = saveLiteral(RDFS_LABEL, "Paris", null, "fr");

        assertThat(stored.languageTag).isEqualTo("fr");
        assertThatThrownBy(() -> saveLiteral(RDFS_LABEL, "Paris", null, "f r")).isInstanceOf(BadRequestException.class);
    }

    @Test
    void theRepairRewritesTheInternalValuesTypedRdfsLiteral() {
        EntityDto created = createPersonNamed("Ada");
        var valueFactory = SimpleValueFactory.getInstance();
        try (var connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.add(valueFactory.createIRI(created.iri), valueFactory.createIRI(RICO_BIRTH_DATE),
                    valueFactory.createLiteral("1948", RDFS.LITERAL), dataSourceService.internalDataSourceGraphIri());
        }
        RdfsLiteralDatatypeRepair repair = new RdfsLiteralDatatypeRepair(dataSourceService, events::add);

        assertThat(repair.retypeRdfsLiteralValuesAsPlainLiterals()).isEqualTo(1);
        assertThat(repair.retypeRdfsLiteralValuesAsPlainLiterals()).isZero();
        assertThat(propertyOf(entityService.getEntity(created.iri), RICO_BIRTH_DATE).values)
                .extracting(value -> value.value + " " + value.datatype).containsExactly("1948 " + XSD + "string");
    }
}
