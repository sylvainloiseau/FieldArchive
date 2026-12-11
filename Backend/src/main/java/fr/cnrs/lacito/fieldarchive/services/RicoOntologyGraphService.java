package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.List;

@Service
public class RicoOntologyGraphService {
    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final String RICO_LABEL = "RIC-O";
    private static final String RICO_RESOURCE_PATH = "ontologies/rico.rdf";

    private IRI metadataGraphCtx() {
        return VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
    }

    private IRI ricoOntologyGraphCtx() {
        return VALUE_FACTORY.createIRI(NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI);
    }

    private IRI typeOntologyNamespace() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "OntologyNamespace");
    }

    private IRI pGraph() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "graph");
    }

    private IRI pBuiltIn() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "builtIn");
    }

    private IRI ricoNamespaceIri() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE);
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) {
            throw new BadRequestException("Aucun projet ouvert.");
        }
    }

    public void ensureRicoLoaded() {
        requireProjectOpen();

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            IRI metadataGraph = metadataGraphCtx();
            IRI ricoOntologyGraph = ricoOntologyGraphCtx();
            IRI ricoNamespace = ricoNamespaceIri();

            boolean isRicoGraphLoaded = connection.hasStatement(null, null, null, false, ricoOntologyGraph);
            boolean isRicoDescriptorWritten =
                    connection.hasStatement(ricoNamespace, RDF.TYPE, typeOntologyNamespace(), false, metadataGraph)
                            && connection.hasStatement(ricoNamespace, pBuiltIn(), VALUE_FACTORY.createLiteral(true), false, metadataGraph)
                            && connection.hasStatement(ricoNamespace, pGraph(), ricoOntologyGraph, false, metadataGraph);

            if (isRicoGraphLoaded && isRicoDescriptorWritten) {
                return;
            }

            connection.begin();
            try {
                if (!isRicoGraphLoaded) {
                    loadRicoGraphFromClasspath(connection, ricoOntologyGraph);
                }

                writeRicoOntologyDescriptor(connection, ricoNamespace, metadataGraph, ricoOntologyGraph);
                connection.commit();
            } catch (RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }



    private void loadRicoGraphFromClasspath(RepositoryConnection connection, IRI ricoOntologyGraph) {
        ClassPathResource resource = new ClassPathResource(RICO_RESOURCE_PATH);
        if (!resource.exists()) {
            throw new RuntimeException("Fichier ontologique introuvable dans resources : " + RICO_RESOURCE_PATH);
        }

        connection.clear(ricoOntologyGraph);

        try (InputStream inputStream = resource.getInputStream()) {
            connection.add(inputStream, "https://www.ica.org/standards/RiC/ontology", RDFFormat.RDFXML, ricoOntologyGraph);
        } catch (IOException e) {
            throw new RuntimeException("Impossible de lire le fichier RiC-O : " + RICO_RESOURCE_PATH, e);
        }
    }

    private void writeRicoOntologyDescriptor(RepositoryConnection connection, IRI ricoNamespace, IRI metadataGraph, IRI ricoOntologyGraph) {
        connection.remove(ricoNamespace, RDF.TYPE, null, metadataGraph);
        connection.remove(ricoNamespace, RDFS.LABEL, null, metadataGraph);
        connection.remove(ricoNamespace, pGraph(), null, metadataGraph);
        connection.remove(ricoNamespace, pBuiltIn(), null, metadataGraph);

        connection.add(ricoNamespace, RDF.TYPE, typeOntologyNamespace(), metadataGraph);
        connection.add(ricoNamespace, RDFS.LABEL, VALUE_FACTORY.createLiteral(RICO_LABEL), metadataGraph);
        connection.add(ricoNamespace, pGraph(), ricoOntologyGraph, metadataGraph);
        connection.add(ricoNamespace, pBuiltIn(), VALUE_FACTORY.createLiteral(true), metadataGraph);
    }


}
