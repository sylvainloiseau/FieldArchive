package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.CreateExternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.ProjectDto;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.DCTERMS;
import org.eclipse.rdf4j.model.vocabulary.XSD;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

/** The dates the application writes (bugs 10 and 22 of backend-naming.md §10). */
class BookkeepingDatesTest extends OpenProjectTestBase {

    static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    static final Set<IRI> DATE_PREDICATES = Set.of(DCTERMS.CREATED, DCTERMS.MODIFIED,
            VALUE_FACTORY.createIRI("http://cnrs.lacito/app#lastSync"));

    @Test
    void openingAProjectKeepsItsModificationDateAndAnEditChangesIt() throws Exception {
        String modifiedAtAfterCreation = projectService.getOpenProject().modifiedAt;
        projectService.closeProject();
        Thread.sleep(5);

        projectService.openProject("alpha");
        projectService.openProject("alpha");
        assertThat(projectService.getOpenProject().modifiedAt).isEqualTo(modifiedAtAfterCreation);

        Thread.sleep(5);
        createPersonNamed("Ada");
        ProjectDto edited = projectService.getOpenProject();
        assertThat(edited.modifiedAt).isNotEqualTo(modifiedAtAfterCreation);
        assertThat(projectService.listProjects()).singleElement().satisfies(listed -> assertThat(listed.modifiedAt).isEqualTo(edited.modifiedAt));
    }

    @Test
    void anUntypedSubjectInsertedBySparqlIsCreated() {
        SparqlService sparqlService = new SparqlService(dataSourceService, internalDataBookkeeping, events::add, entityService);
        String internalGraph = dataSourceService.internalDataSourceGraphIri().stringValue();

        sparqlService.runSparqlUpdate("INSERT DATA { GRAPH <" + internalGraph + "> { <http://ex.org/alpha/thing/1> <http://www.w3.org/2000/01/rdf-schema#label> \"untyped\" } }");

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            assertThat(connection.hasStatement(VALUE_FACTORY.createIRI("http://ex.org/alpha/thing/1"), DCTERMS.CREATED, null, false,
                    dataSourceService.internalDataSourceGraphIri())).isTrue();
        }
    }

    @Test
    void everyDateWrittenIsAnXsdDateTime() throws Exception {
        createPersonNamed("Ada");
        SparqlService sparqlService = new SparqlService(dataSourceService, internalDataBookkeeping, events::add, entityService);
        sparqlService.runSparqlUpdate("INSERT DATA { GRAPH <" + dataSourceService.internalDataSourceGraphIri() + "> { <http://ex.org/alpha/thing/2> <http://www.w3.org/2000/01/rdf-schema#label> \"x\" } }");
        Path turtleFile = Files.writeString(dataDirectory.resolve("source.ttl"), "<http://ex.org/source/1> <http://www.w3.org/2000/01/rdf-schema#label> \"external\" .\n");
        CreateExternalDataSourceRequest externalSource = new CreateExternalDataSourceRequest();
        externalSource.setShortName("source");
        externalSource.setDisplayName("Source");
        externalSource.setSourceLocation(turtleFile.toString());
        new DataSourceService(projectService, importerRegistry, events::add).createExternalDataSource(externalSource, null);

        List<Statement> dateStatements = new ArrayList<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection();
             RepositoryResult<Statement> statements = connection.getStatements(null, null, null, false,
                     dataSourceService.internalDataSourceGraphIri(), VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI),
                     ProjectService.projectPropertyGraphCtx("alpha", VALUE_FACTORY))) {
            for (Statement statement : statements) if (DATE_PREDICATES.contains(statement.getPredicate())) dateStatements.add(statement);
        }
        assertThat(dateStatements).hasSizeGreaterThanOrEqualTo(8);
        assertThat(dateStatements).allSatisfy(dateStatement -> {
            assertThat(dateStatement.getObject()).isInstanceOf(Literal.class);
            assertThat(((Literal) dateStatement.getObject()).getDatatype()).as(dateStatement.toString()).isEqualTo(XSD.DATETIME);
        });
    }
}
