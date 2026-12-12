package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import org.eclipse.rdf4j.model.Model;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.Rio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;

/**
 * The RiC-O ontology file {@code ontologies/rico.rdf}, parsed once (base IRI: the RiC-O namespace
 * without its '#') and shared, read-only, by everything that reads RiC-O: the RiC-O graph of each
 * project ({@link RicoOntologyGraphService}), its schema ({@link OntologyService}) and the digest
 * of the agents ({@code RicoDigestService}).
 */
@Component
public class RicoOntologyModel {

    private static final Logger LOGGER = LoggerFactory.getLogger(RicoOntologyModel.class);

    public static final String RICO_RESOURCE_PATH = "ontologies/rico.rdf";
    public static final String RICO_BASE_IRI = IriNames.withoutTrailingSeparator(RdfNamespaces.RICO_NAMESPACE);

    private volatile Model ricoModel;

    /**
     * The parsed file, unmodifiable.
     *
     * @throws IllegalStateException when the file is missing or cannot be parsed
     */
    public Model model() {
        Model parsedModel = ricoModel;
        if (parsedModel == null) {
            synchronized (this) {
                if (ricoModel == null) ricoModel = parseRicoFile();
                parsedModel = ricoModel;
            }
        }
        return parsedModel;
    }

    private static Model parseRicoFile() {
        ClassPathResource resource = new ClassPathResource(RICO_RESOURCE_PATH);
        if (!resource.exists()) throw new IllegalStateException("Ontology file not found in the resources: " + RICO_RESOURCE_PATH);
        try (InputStream ricoStream = resource.getInputStream()) {
            Model parsedModel = Rio.parse(ricoStream, RICO_BASE_IRI, RDFFormat.RDFXML).unmodifiable();
            LOGGER.info("RiC-O parsed: {} statements", parsedModel.size());
            return parsedModel;
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read the RiC-O file " + RICO_RESOURCE_PATH + ": " + e.getMessage(), e);
        }
    }
}
