package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;
import java.util.Map;

/**
 * One ontology of the ontology catalog ({@code GET /ontologies/catalog}, keyed by namespace): its
 * configuration from {@code ontologies/configuration.json}, the types used in the project, and the
 * parsed definitions of its types and properties.
 *
 * @param mainTypeIris        the configured types to surface first in the TypeNavigator
 * @param mainTerminologyIris the configured taxonomy types (controlled vocabularies)
 * @param mainPropertiesByTypeLocalName the configured shortlist of properties per type local name
 *                            (property IRIs or local names)
 * @param usedTypeIris        types of the ontology used in the project, except the main types and terminologies
 * @param otherDefinedTypes   the defined types that are neither main, terminology nor used
 * @param propertyDefinitions one per (property, domain) pair
 * @param superclassIrisByClassIri the direct named superclasses of each class
 * @param hiddenPropertyLocalNames properties never offered by the property selector
 * @param datatypeChoiceByPropertyLocalName the configured datatype hints ({@code datatypeHints}): the datatype
 *                            choice of the entity editor ("date", "edtfDate", "integer"…) offered first for the
 *                            new values of a property whose range does not fix a datatype; null when absent
 */
public record OntologyCatalogEntryDto(
        String name,
        String url,
        String description,
        List<String> mainTypeIris,
        List<String> mainTerminologyIris,
        Map<String, List<String>> mainPropertiesByTypeLocalName,
        List<String> usedTypeIris,
        List<OntologyTypeDto> otherDefinedTypes,
        List<OntologyPropertyDto> propertyDefinitions,
        Map<String, List<String>> superclassIrisByClassIri,
        List<String> hiddenPropertyLocalNames,
        Map<String, String> datatypeChoiceByPropertyLocalName
) {}
