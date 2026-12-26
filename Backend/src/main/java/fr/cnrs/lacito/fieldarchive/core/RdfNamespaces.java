package fr.cnrs.lacito.fieldarchive.core;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/** The namespaces the code names, and the standard prefixes every CURIE reader knows. */
public final class RdfNamespaces {
    private RdfNamespaces() {}

    // The application's own namespace
    public static final String APP_NAMESPACE = "http://cnrs.lacito/app#";
    // RiC-O
    public static final String RICO_NAMESPACE = "https://www.ica.org/standards/RiC/ontology#";

    public static final String RDF_NAMESPACE = "http://www.w3.org/1999/02/22-rdf-syntax-ns#";
    public static final String RDFS_NAMESPACE = "http://www.w3.org/2000/01/rdf-schema#";
    public static final String OWL_NAMESPACE = "http://www.w3.org/2002/07/owl#";
    public static final String XSD_NAMESPACE = "http://www.w3.org/2001/XMLSchema#";
    public static final String DCTERMS_NAMESPACE = "http://purl.org/dc/terms/";
    public static final String DC_ELEMENTS_NAMESPACE = "http://purl.org/dc/elements/1.1/";
    public static final String DCMI_TYPE_NAMESPACE = "http://purl.org/dc/dcmitype/";
    public static final String SKOS_NAMESPACE = "http://www.w3.org/2004/02/skos/core#";
    public static final String FOAF_NAMESPACE = "http://xmlns.com/foaf/0.1/";
    // PREMIS 3: files and where they are stored (see PremisTerms)
    public static final String PREMIS_NAMESPACE = "http://www.loc.gov/premis/rdf/v3/";
    /** The PREMIS relationships, a list of the Library of Congress ({@code inc}: "includes"). */
    public static final String PREMIS_RELATIONSHIP_NAMESPACE = "http://id.loc.gov/vocabulary/preservation/relationshipSubType/";

    /**
     * The standard prefixes, known to every reader of CURIEs (entity endpoints, matching
     * configuration, prompts); each reader adds its own (configured ontologies, data namespaces,
     * the prefixes declared by a configuration file).
     */
    public static final Map<String, String> STANDARD_NAMESPACE_BY_PREFIX;
    static {
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>();
        namespaceByPrefix.put("rdf", RDF_NAMESPACE);
        namespaceByPrefix.put("rdfs", RDFS_NAMESPACE);
        namespaceByPrefix.put("owl", OWL_NAMESPACE);
        namespaceByPrefix.put("xsd", XSD_NAMESPACE);
        namespaceByPrefix.put("dcterms", DCTERMS_NAMESPACE);
        namespaceByPrefix.put("dc", DC_ELEMENTS_NAMESPACE);
        namespaceByPrefix.put("dcmitype", DCMI_TYPE_NAMESPACE);
        namespaceByPrefix.put("skos", SKOS_NAMESPACE);
        namespaceByPrefix.put("foaf", FOAF_NAMESPACE);
        namespaceByPrefix.put("rico", RICO_NAMESPACE);
        namespaceByPrefix.put("premis", PREMIS_NAMESPACE);
        namespaceByPrefix.put("relSubType", PREMIS_RELATIONSHIP_NAMESPACE);
        STANDARD_NAMESPACE_BY_PREFIX = Collections.unmodifiableMap(namespaceByPrefix);
    }
}
