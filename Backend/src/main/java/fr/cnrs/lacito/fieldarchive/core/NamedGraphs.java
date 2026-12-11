package fr.cnrs.lacito.fieldarchive.core;
/**
 * An RDF context is a named graph,
 * corresponding to a DataSource
 * (InternalDataSource or ExternalDataSource) or
 * to a spacial named graph, hidden to the user,
 * that contains the properties of the ProjectContext
 * (such as the definition of the ExternalDataSource: name, description, etc.)
 */
public final class NamedGraphs {
    private NamedGraphs() {}

    /**
     * The IRI of the named graph that contains the properties of the ProjectContext
     * (such as the definition of the ExternalDataSource, the project description and name, etc.)
     */
    public static final String METADATA_GRAPH_IRI = RdfNamespaces.APP_NAMESPACE + "/context/metadata";
    public static final String RICO_ONTOLOGY_GRAPH_IRI = RdfNamespaces.APP_NAMESPACE + "/context/ontology/rico";
    /**
     * The {@code owl:sameAs} links between IRIs of different data sources that denote the same
     * entity, regenerated from the data matching decisions ({@code data_matching.json}).
     */
    public static final String SAME_AS_GRAPH_IRI = RdfNamespaces.APP_NAMESPACE + "/context/matching";
}
