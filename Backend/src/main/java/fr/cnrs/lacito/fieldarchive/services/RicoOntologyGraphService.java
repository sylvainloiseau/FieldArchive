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

    private IRI metaCtx() {
        return VALUE_FACTORY.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
    }

    private IRI ricoCtx() {
        return VALUE_FACTORY.createIRI(NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI);
    }

    private IRI ontologyType() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "OntologyNamespace");
    }

    private IRI pGraph() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "graph");
    }

    private IRI pBuiltIn() {
        return VALUE_FACTORY.createIRI(RdfNamespaces.APP_NAMESPACE, "builtIn");
    }

    private IRI ricoOntologyIri() {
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
            IRI ctxMeta = metaCtx();
            IRI ctxRico = ricoCtx();
            IRI rico = ricoOntologyIri();

            boolean graphLoaded = connection.hasStatement(null, null, null, false, ctxRico);
            boolean metadataReady =
                    connection.hasStatement(rico, RDF.TYPE, ontologyType(), false, ctxMeta)
                            && connection.hasStatement(rico, pBuiltIn(), VALUE_FACTORY.createLiteral(true), false, ctxMeta)
                            && connection.hasStatement(rico, pGraph(), ctxRico, false, ctxMeta);

            if (graphLoaded && metadataReady) {
                return;
            }

            connection.begin();
            try {
                if (!graphLoaded) {
                    loadRicoGraphFromClasspath(connection, ctxRico);
                }

                upsertRicoMetadata(connection, rico, ctxMeta, ctxRico);
                connection.commit();
            } catch (RuntimeException e) {
                connection.rollback();
                throw e;
            }
        }
    }



    private void loadRicoGraphFromClasspath(RepositoryConnection connection, IRI ctxRico) {
        ClassPathResource resource = new ClassPathResource(RICO_RESOURCE_PATH);
        if (!resource.exists()) {
            throw new RuntimeException("Fichier ontologique introuvable dans resources : " + RICO_RESOURCE_PATH);
        }

        connection.clear(ctxRico);

        try (InputStream inputStream = resource.getInputStream()) {
            connection.add(inputStream, "https://www.ica.org/standards/RiC/ontology", RDFFormat.RDFXML, ctxRico);
        } catch (IOException e) {
            throw new RuntimeException("Impossible de lire le fichier RiC-O : " + RICO_RESOURCE_PATH, e);
        }
    }

    private void upsertRicoMetadata(RepositoryConnection connection, IRI rico, IRI ctxMeta, IRI ctxRico) {
        connection.remove(rico, RDF.TYPE, null, ctxMeta);
        connection.remove(rico, RDFS.LABEL, null, ctxMeta);
        connection.remove(rico, pGraph(), null, ctxMeta);
        connection.remove(rico, pBuiltIn(), null, ctxMeta);

        connection.add(rico, RDF.TYPE, ontologyType(), ctxMeta);
        connection.add(rico, RDFS.LABEL, VALUE_FACTORY.createLiteral(RICO_LABEL), ctxMeta);
        connection.add(rico, pGraph(), ctxRico, ctxMeta);
        connection.add(rico, pBuiltIn(), VALUE_FACTORY.createLiteral(true), ctxMeta);
    }


}
