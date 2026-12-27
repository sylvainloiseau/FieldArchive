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
 * @param relationClasses     the relation classes of the ontology (RiC-O only; empty for the others), with the
 *                            configured labels
 * @param mainRelationClassIris the configured main relations ({@code mainRelations}), in configuration order; null when absent
 * @param mainPropertiesByRelationClassLocalName the configured main properties of each main relation (full IRIs);
 *                            null when absent
 * @param relationTypeIris    the "Relation types" section of the TypeNavigator: the main relations, then the
 *                            relation types used in the project (left out of {@code usedTypeIris})
 * @param relationValuedPropertyIris the properties never shown nor offered because the relation rows replace them:
 *                            role properties and object properties whose range is a relation type
 * @param arePropertiesApplicableToAnyType the configured {@code arePropertiesApplicableToAnyType}: the properties
 *                            declared without a domain apply to any entity, and the ontology's tab offers them even to
 *                            an entity with no type of the ontology (Dublin Core); false when absent
 * @param borrowedPropertyIris the properties of other vocabularies used with this ontology and shown in its tab
 *                            ({@code borrowedProperties}: "includes" and {@code rdf:value} with PREMIS), on
 *                            any entity or on those of their domains only
 *                            ({@link OntologyPropertyDto#isShownForDomainsOnly()}); their definitions are among
 *                            {@code propertyDefinitions}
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
        Map<String, String> datatypeChoiceByPropertyLocalName,
        List<RelationClassDto> relationClasses,
        List<String> mainRelationClassIris,
        Map<String, List<String>> mainPropertiesByRelationClassLocalName,
        List<String> relationTypeIris,
        List<String> relationValuedPropertyIris,
        boolean arePropertiesApplicableToAnyType,
        List<String> borrowedPropertyIris
) {}
