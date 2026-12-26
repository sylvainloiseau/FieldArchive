package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** One property of an entity and its values. */
public class EntityPropertyDto {
    /** The full IRI of the predicate. */
    public String predicateIri;
    /**
     * Read: the kind of the first value read. In a request: the kind of the values that give none. Each value has its
     * own {@link EntityPropertyValueDto#valueKind}: a property may hold literals and IRIs.
     */
    public ValueKind valueKind;
    public List<EntityPropertyValueDto> values = new ArrayList<>();
    /**
     * Read: the number of values, when {@link #values} only has the first of them (the files an Instantiation includes);
     * null when it has them all.
     */
    public Integer valueCount;
    /** The ontology's definition of the property (cardinality, range, domain…); null if unknown. */
    public OntologyPropertyDto propertyDefinition;
}
