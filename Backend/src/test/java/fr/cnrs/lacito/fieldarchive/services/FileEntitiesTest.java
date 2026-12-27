package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import static org.junit.jupiter.api.Assertions.*;

/** Files, storage locations and defined folders read and saved by the entity editor (files-page.md §2 and §4.5). */
class FileEntitiesTest extends OpenProjectTestBase {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final String EX = "http://ex.org/";
    private static final String ABSOLUTE_PATH = "/Users/someone/MyCorpus";

    private static final String PREFIXES = """
            @prefix ex: <http://ex.org/> .
            @prefix rico: <https://www.ica.org/standards/RiC/ontology#> .
            @prefix premis: <http://www.loc.gov/premis/rdf/v3/> .
            @prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .
            @prefix rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
            @prefix rdfs: <http://www.w3.org/2000/01/rdf-schema#> .
            @prefix dcterms: <http://purl.org/dc/terms/> .
            """;

    private void importTurtle(String turtle) {
        new InternalDataSourceTurtleService(dataSourceService, events::add)
                .importTurtleIntoInternalDataSource(new ByteArrayInputStream((PREFIXES + turtle).getBytes(StandardCharsets.UTF_8)), "http://ex.org/");
    }

    /** One instantiation of {@code fileCount} files in a defined folder, whose absolute path is in the project property graph. */
    private void importInstantiationWithFiles(int fileCount) {
        importTurtle("ex:folder a premis:StorageLocation ; rdfs:label \"MyDefinedFolder\" .\n"
                + "ex:inst a rico:Instantiation , premis:Representation ; rico:name \"S3 (4K)\" ; relSubType:inc "
                + IntStream.rangeClosed(1, fileCount).mapToObj(number -> "ex:file" + number).collect(Collectors.joining(" , ")) + " .\n"
                + IntStream.rangeClosed(1, fileCount).mapToObj(number -> "ex:file" + number + " a premis:File ; premis:originalName \"S3_" + number
                + ".mp4\" ; premis:storedAt ex:location" + number + " .\nex:location" + number + " a premis:StorageLocation ; rdf:value \"Sessions/S3/S3_" + number
                + ".mp4\" ; dcterms:isPartOf ex:folder .").collect(Collectors.joining("\n")));
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            IRI projectPropertyGraph = ProjectService.projectPropertyGraphCtx("alpha", VALUE_FACTORY);
            connection.add(VALUE_FACTORY.createIRI(EX, "folder"), PremisTerms.VALUE, VALUE_FACTORY.createLiteral(ABSOLUTE_PATH), projectPropertyGraph);
        }
    }

    private static EntityPropertyDto propertyOf(EntityDto entity, IRI predicate) {
        return entity.properties.stream().filter(property -> property.predicateIri.equals(predicate.stringValue())).findFirst().orElse(null);
    }

    @Test
    void filesAndStorageLocationsAreNamedAfterTheirFileNameAndPath() {
        importInstantiationWithFiles(2);
        EntityPropertyDto includes = propertyOf(entityService.getEntity(EX + "inst"), PremisTerms.INCLUDES);
        assertEquals(List.of("S3_1.mp4", "S3_2.mp4"), includes.values.stream().map(value -> value.linkedEntityName).toList());
        assertNull(includes.valueCount, "every value is given");
        assertTrue(includes.propertyDefinition.isReadOnly());
        assertEquals("is included in", includes.propertyDefinition.getInverseLabel());
        assertEquals("Sessions/S3/S3_1.mp4", propertyOf(entityService.getEntity(EX + "file1"), PremisTerms.STORED_AT).values.get(0).linkedEntityName);
        assertEquals("Sessions/S3/S3_1.mp4", entityService.displayNameOfExistingEntity(VALUE_FACTORY.createIRI(EX, "location1")));
    }

    @Test
    void aTitleIsAName() {
        importTurtle("ex:record a rico:Record ; rico:title \"Interview of Kelele\" .");
        assertEquals("Interview of Kelele", entityService.displayNameOfExistingEntity(VALUE_FACTORY.createIRI(EX, "record")));
        assertEquals(1, entityService.searchEntitiesByName("kelele", null, 10).size());
    }

    @Test
    void theFilesOfAnInstantiationAreReadByPageInNaturalOrder() {
        importInstantiationWithFiles(45);
        EntityPropertyDto firstPage = propertyOf(entityService.getEntity(EX + "inst"), PremisTerms.INCLUDES);
        assertEquals(45, firstPage.valueCount);
        assertEquals(20, firstPage.values.size());
        assertEquals("S3_10.mp4", firstPage.values.get(9).linkedEntityName);
        EntityPropertyDto lastPage = entityService.getPropertyValuePage(EX + "inst", PremisTerms.INCLUDES.stringValue(), 40, 20);
        assertEquals(List.of("S3_41.mp4", "S3_42.mp4", "S3_43.mp4", "S3_44.mp4", "S3_45.mp4"), lastPage.values.stream().map(value -> value.linkedEntityName).toList());
    }

    @Test
    void savingAnEntityKeepsTheFilesAndThePathTheEditorCannotChange() {
        importInstantiationWithFiles(45);
        for (String localName : List.of("inst", "location1")) {
            EntityDto entity = entityService.getEntity(EX + localName);
            ReplaceInternalPartOfEntityRequest request = new ReplaceInternalPartOfEntityRequest();
            request.typeIris = entity.types.stream().map(type -> type.iri).toList();
            request.properties = entity.properties;
            entityService.replaceInternalPartOfEntity(entity.iri, request);
        }
        assertEquals(45, propertyOf(entityService.getEntity(EX + "inst"), PremisTerms.INCLUDES).valueCount);
        assertEquals("Sessions/S3/S3_1.mp4", propertyOf(entityService.getEntity(EX + "location1"), PremisTerms.VALUE).values.get(0).value);
    }

    @Test
    void theAbsolutePathOfADefinedFolderIsNeverReadAsAValue() throws Exception {
        importInstantiationWithFiles(1);
        assertNull(propertyOf(entityService.getEntity(EX + "folder"), PremisTerms.VALUE));

        // a folder that its data source does not name: its IRI, not its path
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.remove(VALUE_FACTORY.createIRI(EX, "folder"), org.eclipse.rdf4j.model.vocabulary.RDFS.LABEL, null);
        }
        assertEquals(EX + "folder", entityService.displayNameOfExistingEntity(VALUE_FACTORY.createIRI(EX, "folder")));

        SparqlService sparqlService = new SparqlService(dataSourceService, internalDataBookkeeping, events::add, entityService);
        String projectPropertyGraphIri = ProjectService.projectPropertyGraphCtx("alpha", VALUE_FACTORY).stringValue();
        for (String query : List.of("SELECT ?s ?o WHERE { ?s ?p ?o }", "SELECT ?s ?o WHERE { GRAPH ?g { ?s ?p ?o } }",
                "SELECT ?s ?o WHERE { GRAPH <" + projectPropertyGraphIri + "> { ?s ?p ?o } }",
                "SELECT ?s ?o FROM <" + projectPropertyGraphIri + "> WHERE { ?s ?p ?o }")) {
            assertFalse(sparqlService.runSparqlSelectForAgent(query, 10).stream().anyMatch(row -> ABSOLUTE_PATH.equals(row.get("o"))), query);
        }
        // the agents still read everything else; the user's own queries read the path
        assertEquals(1, sparqlService.runSparqlSelectForAgent("SELECT ?s WHERE { ?s a <" + PremisTerms.FILE + "> }", 10).size());
        assertTrue(sparqlService.runSparqlSelect("SELECT ?s ?o WHERE { ?s ?p ?o }").stream().anyMatch(row -> ABSOLUTE_PATH.equals(row.get("o"))));

        ByteArrayOutputStream turtle = new ByteArrayOutputStream();
        new InternalDataSourceTurtleService(dataSourceService, events::add).writeInternalDataSourceAsTurtle(turtle);
        assertFalse(turtle.toString(StandardCharsets.UTF_8).contains(ABSOLUTE_PATH));
    }

    @Test
    void premisAndItsBorrowedPropertiesAreInTheCatalog() {
        OntologyCatalogEntryDto premis = ontologyService.getOntologyCatalog().get(RdfNamespaces.PREMIS_NAMESPACE);
        assertEquals("premis", premis.name());
        assertEquals(List.of(PremisTerms.INCLUDES.stringValue(), PremisTerms.VALUE.stringValue()), premis.borrowedPropertyIris());
        assertTrue(premis.propertyDefinitions().stream().filter(definition -> premis.borrowedPropertyIris().contains(definition.getIri())).allMatch(OntologyPropertyDto::isReadOnly));
        // rdf:value has other uses than PREMIS, "includes" has none
        assertEquals(Set.of(PremisTerms.VALUE.stringValue()), premis.propertyDefinitions().stream()
                .filter(OntologyPropertyDto::isShownForDomainsOnly).map(OntologyPropertyDto::getIri).collect(Collectors.toSet()));
        assertTrue(ontologyService.isReadOnlyPropertyOfTypes(PremisTerms.VALUE.stringValue(), List.of(PremisTerms.STORAGE_LOCATION.stringValue())));
        assertFalse(ontologyService.isReadOnlyPropertyOfTypes(PremisTerms.VALUE.stringValue(), List.of(RICO_PERSON)));
    }

    @Test
    void aUnionDomainGivesOneDefinitionPerClass() {
        List<String> domainsOfStoredAt = domainLocalNamesOf(RdfNamespaces.PREMIS_NAMESPACE, PremisTerms.STORED_AT.stringValue());
        assertTrue(domainsOfStoredAt.containsAll(List.of("File", "Representation")), domainsOfStoredAt.toString());
        List<String> domainsOfHasCreator = domainLocalNamesOf("https://www.ica.org/standards/RiC/ontology", RdfNamespaces.RICO_NAMESPACE + "hasCreator");
        assertTrue(domainsOfHasCreator.containsAll(List.of("RecordResource", "Instantiation")), domainsOfHasCreator.toString());
    }

    private List<String> domainLocalNamesOf(String namespaceKey, String propertyIri) {
        return ontologyService.getOntologySchema(namespaceKey).getPropertyDefinitions().stream()
                .filter(definition -> definition.getIri().equals(propertyIri)).map(definition -> String.valueOf(definition.getDomainLocalName())).toList();
    }
}
