package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** One property of an entity and its values. */
public class EntityPropertyDto {
    /** The full IRI of the predicate. */
    public String predicateIri;
    /** "literal" | "iri" | "other" */
    public String valueKind;
    public List<EntityPropertyValueDto> values = new ArrayList<>();
    /** The ontology's definition of the property (cardinality, range, domain…); null if unknown. */
    public OntologyPropertyDto propertyDefinition;
}
