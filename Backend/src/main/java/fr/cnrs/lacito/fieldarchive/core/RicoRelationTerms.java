package fr.cnrs.lacito.fieldarchive.core;

/** The RiC-O terms that wire a relation entity to the entities it links. */
public final class RicoRelationTerms {
    private RicoRelationTerms() {}

    public static final String RELATION_CLASS_IRI = RdfNamespaces.RICO_NAMESPACE + "Relation";

    public static final String RELATION_HAS_SOURCE_IRI = RdfNamespaces.RICO_NAMESPACE + "relationHasSource";
    public static final String RELATION_HAS_TARGET_IRI = RdfNamespaces.RICO_NAMESPACE + "relationHasTarget";
    public static final String RELATION_CONNECTS_IRI = RdfNamespaces.RICO_NAMESPACE + "relationConnects";

    /** The inverses of the three above, which data may assert instead. */
    public static final String THING_IS_SOURCE_OF_RELATION_IRI = RdfNamespaces.RICO_NAMESPACE + "thingIsSourceOfRelation";
    public static final String THING_IS_TARGET_OF_RELATION_IRI = RdfNamespaces.RICO_NAMESPACE + "thingIsTargetOfRelation";
    public static final String THING_IS_CONNECTED_TO_RELATION_IRI = RdfNamespaces.RICO_NAMESPACE + "thingIsConnectedToRelation";
}
