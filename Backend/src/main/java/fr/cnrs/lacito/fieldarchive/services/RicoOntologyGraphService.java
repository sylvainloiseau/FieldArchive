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
    private static final ValueFactory vf = SimpleValueFactory.getInstance();
    private static final String RICO_LABEL = "RIC-O";
    private static final String RICO_RESOURCE_PATH = "ontologies/rico.rdf";

    private IRI metaCtx() {
        return vf.createIRI(NamedGraphs.METADATA_GRAPH_IRI);
    }

    private IRI ricoCtx() {
        return vf.createIRI(NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI);
    }

    private IRI ontologyType() {
        return vf.createIRI(RdfNamespaces.APP_NAMESPACE, "OntologyNamespace");
    }

    private IRI pGraph() {
        return vf.createIRI(RdfNamespaces.APP_NAMESPACE, "graph");
    }

    private IRI pBuiltIn() {
        return vf.createIRI(RdfNamespaces.APP_NAMESPACE, "builtIn");
    }

    private IRI ricoOntologyIri() {
        return vf.createIRI(RdfNamespaces.RICO_NAMESPACE);
    }

    private void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) {
            throw new BadRequestException("Aucun projet ouvert.");
        }
    }

    public void ensureRicoLoaded() {
        requireProjectOpen();

        try (RepositoryConnection conn = ProjectContext.getOpenProjectRepository().getConnection()) {
            IRI ctxMeta = metaCtx();
            IRI ctxRico = ricoCtx();
            IRI rico = ricoOntologyIri();

            boolean graphLoaded = conn.hasStatement(null, null, null, false, ctxRico);
            boolean metadataReady =
                    conn.hasStatement(rico, RDF.TYPE, ontologyType(), false, ctxMeta)
                            && conn.hasStatement(rico, pBuiltIn(), vf.createLiteral(true), false, ctxMeta)
                            && conn.hasStatement(rico, pGraph(), ctxRico, false, ctxMeta);

            if (graphLoaded && metadataReady) {
                return;
            }

            conn.begin();
            try {
                if (!graphLoaded) {
                    loadRicoGraphFromClasspath(conn, ctxRico);
                }

                upsertRicoMetadata(conn, rico, ctxMeta, ctxRico);
                conn.commit();
            } catch (RuntimeException e) {
                conn.rollback();
                throw e;
            }
        }
    }



    private void loadRicoGraphFromClasspath(RepositoryConnection conn, IRI ctxRico) {
        ClassPathResource resource = new ClassPathResource(RICO_RESOURCE_PATH);
        if (!resource.exists()) {
            throw new RuntimeException("Fichier ontologique introuvable dans resources : " + RICO_RESOURCE_PATH);
        }

        conn.clear(ctxRico);

        try (InputStream inputStream = resource.getInputStream()) {
            conn.add(inputStream, "https://www.ica.org/standards/RiC/ontology", RDFFormat.RDFXML, ctxRico);
        } catch (IOException e) {
            throw new RuntimeException("Impossible de lire le fichier RiC-O : " + RICO_RESOURCE_PATH, e);
        }
    }

    private void upsertRicoMetadata(RepositoryConnection conn, IRI rico, IRI ctxMeta, IRI ctxRico) {
        conn.remove(rico, RDF.TYPE, null, ctxMeta);
        conn.remove(rico, RDFS.LABEL, null, ctxMeta);
        conn.remove(rico, pGraph(), null, ctxMeta);
        conn.remove(rico, pBuiltIn(), null, ctxMeta);

        conn.add(rico, RDF.TYPE, ontologyType(), ctxMeta);
        conn.add(rico, RDFS.LABEL, vf.createLiteral(RICO_LABEL), ctxMeta);
        conn.add(rico, pGraph(), ctxRico, ctxMeta);
        conn.add(rico, pBuiltIn(), vf.createLiteral(true), ctxMeta);
    }


}
