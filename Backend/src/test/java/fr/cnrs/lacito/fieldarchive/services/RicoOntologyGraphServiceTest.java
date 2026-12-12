package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.sail.SailRepository;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.sail.memory.MemoryStore;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** The RiC-O graph of a project, loaded from the shared RicoOntologyModel. */
class RicoOntologyGraphServiceTest extends OpenProjectTestBase {

    @Test
    void theRicoGraphHasEveryStatementAndPrefixOfTheFile() throws Exception {
        IRI ricoOntologyGraph = SimpleValueFactory.getInstance().createIRI(NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI);
        SailRepository fileLoadedRepository = new SailRepository(new MemoryStore());
        try (RepositoryConnection fileLoadedConnection = fileLoadedRepository.getConnection();
             RepositoryConnection projectConnection = ProjectContext.getOpenProjectRepository().getConnection();
             InputStream ricoStream = new ClassPathResource(RicoOntologyModel.RICO_RESOURCE_PATH).getInputStream()) {
            // how the graph was loaded before the model was shared
            fileLoadedConnection.add(ricoStream, RicoOntologyModel.RICO_BASE_IRI, RDFFormat.RDFXML, ricoOntologyGraph);

            assertThat(projectConnection.size(ricoOntologyGraph)).isEqualTo(fileLoadedConnection.size(ricoOntologyGraph)).isGreaterThan(0);
            assertThat(projectConnection.getNamespace("rico")).isEqualTo(fileLoadedConnection.getNamespace("rico"));
        } finally {
            fileLoadedRepository.shutDown();
        }
    }
}
