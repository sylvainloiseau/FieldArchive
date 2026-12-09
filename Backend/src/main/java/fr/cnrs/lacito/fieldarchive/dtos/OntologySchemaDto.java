package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;
import java.util.Map;

/** What the parsing of one ontology file gives: its types, its properties and its class hierarchy. */
public class OntologySchemaDto {
    private final List<OntologyTypeDto> types;
    /** One per (property, domain) pair. */
    private final List<OntologyPropertyDto> propertyDefinitions;
    /** Class IRI → its direct named superclasses. */
    private final Map<String, List<String>> superclassIrisByClassIri;

    public OntologySchemaDto(List<OntologyTypeDto> types,
                             List<OntologyPropertyDto> propertyDefinitions,
                             Map<String, List<String>> superclassIrisByClassIri) {
        this.types = types;
        this.propertyDefinitions = propertyDefinitions;
        this.superclassIrisByClassIri = superclassIrisByClassIri;
    }

    public List<OntologyTypeDto> getTypes() { return types; }
    public List<OntologyPropertyDto> getPropertyDefinitions() { return propertyDefinitions; }
    public Map<String, List<String>> getSuperclassIrisByClassIri() { return superclassIrisByClassIri; }
}
