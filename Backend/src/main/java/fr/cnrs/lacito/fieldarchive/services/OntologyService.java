package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.core.RicoRelationTerms;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;
import org.eclipse.rdf4j.rio.RDFFormat;
import org.eclipse.rdf4j.rio.RDFParseException;
import org.eclipse.rdf4j.rio.Rio;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.*;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import java.util.stream.Collectors;

@Service
public class OntologyService {

    private static final Logger LOGGER = LoggerFactory.getLogger(OntologyService.class);

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    /**
     * Parses an ontology file from the classpath, guessing the RDF format from its file name.
     * Never throws: a missing resource or a parse failure is logged (with, when detectable, a
     * hint about *why* it failed) and reported as an empty result, so that one broken or
     * unsupported ontology file never prevents the application from starting or from serving
     * the other, well-formed ontologies.
     */
    /**
     * Parses an ontology file. The namespace is the base IRI: a file using relative IRIs (bio.rdf
     * has rdf:about="") cannot be parsed against an empty base.
     */
    private Optional<Model> parseOntologyModel(String ontologyClasspathFile, String namespace) {
        ClassPathResource ontologyResource = new ClassPathResource(ontologyClasspathFile);
        if (!ontologyResource.exists()) {
            return Optional.empty(); // no local definition shipped for this ontology, nothing to add
        }

        RDFFormat format = Rio.getParserFormatForFileName(ontologyClasspathFile).orElse(RDFFormat.RDFXML);

        try (InputStream ontologyStream = ontologyResource.getInputStream()) {
            return Optional.of(Rio.parse(ontologyStream, IriNames.withoutTrailingSeparator(namespace), format));
        } catch (RDFParseException e) {
            LOGGER.warn("Ontology file '{}' could not be parsed as {} (line {}, column {}): {}{}", ontologyClasspathFile,
                    format.getName(), e.getLineNumber(), e.getColumnNumber(), e.getMessage(), owlXmlHint(ontologyResource));
            return Optional.empty();
        } catch (Exception e) {
            LOGGER.warn("Ontology file '{}' could not be read: {}", ontologyClasspathFile, e.getMessage());
            return Optional.empty();
        }
    }

    /**
     * RDF4J's Rio only parses RDF serializations (RDF/XML, Turtle, ...); it has no parser for
     * OWL/XML, OWL's native "Functional-Style XML" syntax, whose root element is a bare
     * {@code <Ontology>} rather than {@code <rdf:RDF>} — that file is structurally not RDF/XML at
     * all, so failing to parse it is expected, not a bug. Detect that shape and say so plainly,
     * instead of leaving only a cryptic low-level parser error. Converting the file to RDF/XML
     * (RDF4J ships no OWL/XML parser to switch to) is the only fix.
     */
    private String owlXmlHint(ClassPathResource resource) {
        try (InputStream ontologyStream = resource.getInputStream()) {
            String fileStart = new String(ontologyStream.readNBytes(2048), StandardCharsets.UTF_8);
            if (fileStart.contains("<Ontology ") && fileStart.contains("www.w3.org/2002/07/owl#")) {
                return " -- this file looks like OWL/XML (Functional-Style XML) syntax, which RDF4J cannot parse;"
                        + " re-export it as RDF/XML to fix this.";
            }
        } catch (Exception ignored) {
            // best-effort hint only
        }
        return "";
    }


    private final RicoOntologyModel ricoOntologyModel;

    public OntologyService(RicoOntologyModel ricoOntologyModel) {
        this.ricoOntologyModel = ricoOntologyModel;
        loadOntologiesParameters();
        preloadOntologySchemas();
        indexPropertyDefinitions();
        buildDirectSubclassIndex();
        indexRelationClasses();
        readMainRelations();
    }


    private Map<String, Object> ontologiesParameters;


    private void loadOntologiesParameters() {
        try {
            ObjectMapper jsonMapper = new ObjectMapper();
            InputStream parametersStream = new ClassPathResource("ontologies/configuration.json").getInputStream();

            ontologiesParameters = jsonMapper.readValue(parametersStream, Map.class);

        } catch (Exception e) {
            LOGGER.error("Cannot read ontologies/configuration.json: no ontology is defined", e);
        }
    }






    // =============================
    // ALL USED TYPES GROUPED BY ONTOLOGY
    // =============================

    /**
     * The ontology catalog, keyed by namespace (as written in configuration.json). With no open
     * project, no type is used: everything else does not depend on a project.
     */
    public Map<String, OntologyCatalogEntryDto> getOntologyCatalog() {

        String usedTypesQuery = """
        PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>

        SELECT DISTINCT ?type WHERE {
            ?s rdf:type ?type .
        }
        """;

        List<String> usedTypeIris = new ArrayList<>();

        if (ProjectContext.isProjectOpen()) {
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                TupleQuery tupleQuery = connection.prepareTupleQuery(usedTypesQuery);
                try (TupleQueryResult result = tupleQuery.evaluate()) {
                    while (result.hasNext()) {
                        BindingSet bindingSet = result.next();
                        Value usedType = bindingSet.getValue("type");
                        usedTypeIris.add(usedType.stringValue());
                    }
                }
            }
        }

        Map<String, List<String>> usedTypeIrisByNormalizedNamespace = usedTypeIris.stream()
                .collect(Collectors.groupingBy(
                        typeIri -> IriNames.normalizedNamespaceOf(typeIri),
                        Collectors.mapping(Function.identity(), Collectors.toList())
                ));

        Map<String, Object> ontologyParametersByNamespaceKey = (Map<String, Object>) ontologiesParameters.get("ontologies");
        Map<String, OntologyCatalogEntryDto> ontologyCatalog = new HashMap<>();

        ontologyParametersByNamespaceKey.forEach((namespaceKey, rawOntologyParameters) -> {
            String normalizedNamespace = IriNames.withoutTrailingSeparator(namespaceKey);
            Map<String, Object> ontologyParameters = (Map<String, Object>) rawOntologyParameters;

            List<String> usedTypeIrisOfOntology = usedTypeIrisByNormalizedNamespace.getOrDefault(normalizedNamespace, List.of());

            // Types already offered under "Main Types" or "Main Terminologies" are not repeated under "Used Types".
            Set<String> mainTypeAndTerminologyIris = new HashSet<>(configuredIrisOf(ontologyParameters, "mainTypes"));
            mainTypeAndTerminologyIris.addAll(configuredIrisOf(ontologyParameters, "mainTerminologies"));
            List<String> usedTypeIrisNotConfigured = usedTypeIrisOfOntology.stream()
                    .filter(typeIri -> !mainTypeAndTerminologyIris.contains(typeIri))
                    .collect(Collectors.toList());

            // Relation classes (configured, or used in the project) have their own section, "Relation types"
            Map<String, MainRelation> mainRelationByClassIri = mainRelationsByNamespaceKey.getOrDefault(namespaceKey, Map.of());
            List<String> relationTypeIris = new ArrayList<>(mainRelationByClassIri.keySet());
            usedTypeIrisNotConfigured.stream()
                    .filter(usedTypeIri -> relationTypeIriSet.contains(usedTypeIri) && !relationTypeIris.contains(usedTypeIri))
                    .forEach(relationTypeIris::add);
            usedTypeIrisNotConfigured = usedTypeIrisNotConfigured.stream()
                    .filter(usedTypeIri -> !relationTypeIris.contains(usedTypeIri))
                    .collect(Collectors.toList());

            Set<String> alreadyCoveredLocalNames = new HashSet<>();
            usedTypeIrisOfOntology.forEach(usedTypeIri -> alreadyCoveredLocalNames.add(IriNames.localNameOf(usedTypeIri)));
            relationTypeIris.forEach(relationTypeIri -> alreadyCoveredLocalNames.add(IriNames.localNameOf(relationTypeIri)));
            alreadyCoveredLocalNames.addAll(configuredLocalNamesOf(ontologyParameters, "mainTypes"));
            alreadyCoveredLocalNames.addAll(configuredLocalNamesOf(ontologyParameters, "mainTerminologies"));

            OntologySchemaDto ontologySchemaDto = this.getOntologySchema(namespaceKey);

            List<OntologyTypeDto> otherDefinedTypes = ontologySchemaDto.getTypes().stream()
                    .filter(typeIri -> !alreadyCoveredLocalNames.contains(typeIri.getLocalName()))
                    .collect(Collectors.toList());

            Map<String, List<String>> superclassIrisByClassIri = ontologySchemaDto.getSuperclassIrisByClassIri();

            ontologyCatalog.put(namespaceKey, new OntologyCatalogEntryDto(
                    (String) ontologyParameters.get("name"),
                    (String) ontologyParameters.get("url"),
                    (String) ontologyParameters.get("description"),
                    configuredValuesOrNullWhenAbsent(ontologyParameters, "mainTypes"),
                    configuredValuesOrNullWhenAbsent(ontologyParameters, "mainTerminologies"),
                    (Map<String, List<String>>) ontologyParameters.get("mainProperties"),
                    usedTypeIrisNotConfigured,
                    otherDefinedTypes,
                    ontologySchemaDto.getPropertyDefinitions(),
                    superclassIrisByClassIri != null ? superclassIrisByClassIri : Map.of(),
                    configuredValuesOrNullWhenAbsent(ontologyParameters, "hiddenPropertyLocalNames"),
                    datatypeChoiceByPropertyLocalNameOrNullWhenAbsent(ontologyParameters),
                    relationClassesOfOntology(normalizedNamespace, mainRelationByClassIri),
                    ontologyParameters.containsKey("mainRelations") ? List.copyOf(mainRelationByClassIri.keySet()) : null,
                    ontologyParameters.containsKey("mainRelations") ? mainPropertiesByRelationClassLocalName(mainRelationByClassIri) : null,
                    relationTypeIris,
                    relationValuedPropertyIris.stream().filter(propertyIri -> IriNames.normalizedNamespaceOf(propertyIri).equals(normalizedNamespace)).sorted().toList(),
                    Boolean.TRUE.equals(ontologyParameters.get("arePropertiesApplicableToAnyType")),
                    ontologyParameters.get("borrowedProperties") instanceof Map<?, ?> borrowedProperties
                            ? borrowedProperties.keySet().stream().map(String::valueOf).toList() : List.of()));
        });

        return ontologyCatalog;
    }

    /** The {@code datatypeHints} section (property local name → datatype choice); null when absent. */
    private static Map<String, String> datatypeChoiceByPropertyLocalNameOrNullWhenAbsent(Map<String, Object> ontologyParameters) {
        if (!(ontologyParameters.get("datatypeHints") instanceof Map<?, ?> rawHints)) return null;
        Map<String, String> datatypeChoiceByPropertyLocalName = new java.util.LinkedHashMap<>();
        rawHints.forEach((propertyLocalName, datatypeChoice) ->
                datatypeChoiceByPropertyLocalName.put(String.valueOf(propertyLocalName), String.valueOf(datatypeChoice)));
        return datatypeChoiceByPropertyLocalName;
    }

    /** The values of a configuration list; null when the ontology's configuration has no such section. */
    private static List<String> configuredValuesOrNullWhenAbsent(Map<String, Object> ontologyParameters, String sectionKey) {
        return ontologyParameters.get(sectionKey) == null ? null : configuredSectionValues(ontologyParameters.get(sectionKey));
    }

    /** The values of a configuration list (a JSON array of IRIs or local names); empty when absent. */
    public static List<String> configuredSectionValues(Object configurationSection) {
        if (!(configurationSection instanceof List<?> rawValues)) return List.of();
        return rawValues.stream().map(String::valueOf).collect(Collectors.toList());
    }

    private Set<String> configuredLocalNamesOf(Map<String, Object> ontologyParameters, String sectionKey) {
        return configuredIrisOf(ontologyParameters, sectionKey).stream()
                .map(IriNames::localNameOf)
                .collect(Collectors.toSet());
    }

    /** The IRIs listed in a configuration section. */
    private Set<String> configuredIrisOf(Map<String, Object> ontologyParameters, String sectionKey) {
        return new HashSet<>(configuredSectionValues(ontologyParameters.get(sectionKey)));
    }







    /**
     * The entries of {@code configuration.json}, keyed by namespace as written in the file
     * (name, mainTypes, mainTerminologies, mainProperties…), read-only.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Map<String, Object>> getOntologyParametersByNamespaceKey() {
        if (ontologiesParameters == null) return Map.of();
        Map<String, Object> ontologyParametersByNamespaceKey = (Map<String, Object>) ontologiesParameters.get("ontologies");
        if (ontologyParametersByNamespaceKey == null) return Map.of();
        Map<String, Map<String, Object>> parametersByNamespaceKey = new LinkedHashMap<>();
        ontologyParametersByNamespaceKey.forEach((namespaceKey, ontologyParameters) -> parametersByNamespaceKey.put(namespaceKey, Collections.unmodifiableMap((Map<String, Object>) ontologyParameters)));
        return Collections.unmodifiableMap(parametersByNamespaceKey);
    }

    /**
     * The definition of a property of a defined ontology, or null. A property declared on several
     * domains has one definition per domain: this is the first one of its ontology's schema.
     */
    public OntologyPropertyDto getPropertyDefinition(String propertyIri) {
        if (propertyIri == null || propertyIri.isBlank()) return null;
        return propertyDefinitionByPropertyIri.get(propertyIri);
    }

    /** Filled once by {@link #indexPropertyDefinitions()}, read-only afterwards. */
    private final Map<String, OntologyPropertyDto> propertyDefinitionByPropertyIri = new HashMap<>();

    @SuppressWarnings("unchecked")
    private void indexPropertyDefinitions() {
        if (ontologiesParameters == null) return;
        Map<String, Object> ontologyParametersByNamespaceKey = (Map<String, Object>) ontologiesParameters.get("ontologies");
        if (ontologyParametersByNamespaceKey == null) return;
        for (String namespaceKey : ontologyParametersByNamespaceKey.keySet()) {
            List<OntologyPropertyDto> propertyDefinitions = getOntologySchema(namespaceKey).getPropertyDefinitions();
            if (propertyDefinitions == null) continue;
            for (OntologyPropertyDto propertyDefinition : propertyDefinitions) {
                propertyDefinitionByPropertyIri.putIfAbsent(propertyDefinition.getIri(), propertyDefinition);
                if (propertyDefinition.isReadOnly() && propertyDefinition.getDomainIri() != null) {
                    typeIrisOfReadOnlyDomainsByPropertyIri.computeIfAbsent(propertyDefinition.getIri(), absentPropertyIri -> new HashSet<>())
                            .add(propertyDefinition.getDomainIri());
                }
            }
        }
    }

    @SuppressWarnings("unchecked")
    private void preloadOntologySchemas() {
        if (ontologiesParameters == null) return;
        Map<String, Object> ontologyParametersByNamespaceKey = (Map<String, Object>) ontologiesParameters.get("ontologies");
        if (ontologyParametersByNamespaceKey == null) return;
        ontologyParametersByNamespaceKey.keySet().forEach(this::getOntologySchema);
    }
    private final Map<String, OntologySchemaDto> ontologySchemaByNamespaceKey = new ConcurrentHashMap<>();

    /**
     * The schema of a defined ontology. Takes a namespace key exactly as written in configuration.json
     * (see {@link #getOntologyParametersByNamespaceKey()}), never a normalized namespace: any other
     * string gets an empty schema.
     */
    @SuppressWarnings("unchecked")
    public OntologySchemaDto getOntologySchema(String namespaceKey) {
        Map<String, Object> ontologyParametersByNamespaceKey = ontologiesParameters == null ? null : (Map<String, Object>) ontologiesParameters.get("ontologies");
        if (ontologyParametersByNamespaceKey == null || namespaceKey == null || !ontologyParametersByNamespaceKey.containsKey(namespaceKey)) {
            return new OntologySchemaDto(List.of(), List.of(), Map.of()); // not cached: not a namespace key
        }
        return ontologySchemaByNamespaceKey.computeIfAbsent(namespaceKey, uncachedNamespaceKey -> {
            Map<String, Object> ontologyParameters = (Map<String, Object>) ontologyParametersByNamespaceKey.get(uncachedNamespaceKey);
            if (ontologyParameters == null) return new OntologySchemaDto(List.of(), List.of(), Map.of());

            String ontologyFile = (String) ontologyParameters.get("file");
            if (ontologyFile == null || ontologyFile.isBlank()) return new OntologySchemaDto(List.of(), List.of(), Map.of());

            Model ontologyModel = isRicoNamespaceKey(uncachedNamespaceKey)
                    ? ricoOntologyModel.model() // parsed once for the whole application
                    : parseOntologyModel(ontologyFile, uncachedNamespaceKey).orElse(null);
            if (ontologyModel == null) return new OntologySchemaDto(List.of(), List.of(), Map.of());

            OntologySchemaDto ontologySchema = OntologySchemaExtractor.extractOntologySchema(ontologyModel, IriNames.withoutTrailingSeparator(uncachedNamespaceKey));
            List<OntologyPropertyDto> borrowedPropertyDefinitions = borrowedPropertyDefinitionsOf(ontologyParameters);
            if (borrowedPropertyDefinitions.isEmpty()) return ontologySchema;
            List<OntologyPropertyDto> propertyDefinitions = new ArrayList<>(ontologySchema.getPropertyDefinitions());
            propertyDefinitions.addAll(borrowedPropertyDefinitions);
            return new OntologySchemaDto(ontologySchema.getTypes(), propertyDefinitions, ontologySchema.getSuperclassIrisByClassIri());
        });
    }

    /**
     * The {@code borrowedProperties} section: the properties of other vocabularies used with this ontology, which no
     * installed file defines ("includes" and {@code rdf:value} with PREMIS). One definition per (property, domain), as
     * for the ontology's own properties; a property with ranges is an object property, else a data property.
     */
    @SuppressWarnings("unchecked")
    private static List<OntologyPropertyDto> borrowedPropertyDefinitionsOf(Map<String, Object> ontologyParameters) {
        if (!(ontologyParameters.get("borrowedProperties") instanceof Map<?, ?> rawBorrowedProperties)) return List.of();
        List<OntologyPropertyDto> borrowedPropertyDefinitions = new ArrayList<>();
        rawBorrowedProperties.forEach((rawPropertyIri, rawParameters) -> {
            String propertyIri = String.valueOf(rawPropertyIri);
            Map<String, Object> parameters = rawParameters instanceof Map<?, ?> ? (Map<String, Object>) rawParameters : Map.of();
            List<String> rangeIris = configuredSectionValues(parameters.get("ranges"));
            for (String domainIri : configuredSectionValues(parameters.get("domains"))) {
                OntologyPropertyDto propertyDefinition = new OntologyPropertyDto();
                propertyDefinition.setIri(propertyIri);
                propertyDefinition.setLocalName(IriNames.localNameOf(propertyIri));
                propertyDefinition.setLabel(parameters.get("label") instanceof String label ? label : IriNames.localNameOf(propertyIri));
                propertyDefinition.setInverseLabel(parameters.get("inverseLabel") instanceof String inverseLabel ? inverseLabel : null);
                propertyDefinition.setReadOnly(Boolean.TRUE.equals(parameters.get("isReadOnly")));
                propertyDefinition.setShownForDomainsOnly(Boolean.TRUE.equals(parameters.get("isShownForDomainsOnly")));
                propertyDefinition.setDomainIri(domainIri);
                propertyDefinition.setDomainLocalName(IriNames.localNameOf(domainIri));
                propertyDefinition.setCardinality(new CardinalityDto());
                if (rangeIris.isEmpty()) {
                    propertyDefinition.setKind(PropertyKind.DATA_PROPERTY);
                    propertyDefinition.setDatatypeCategory(DatatypeCategory.LITERAL);
                } else {
                    propertyDefinition.setKind(PropertyKind.OBJECT_PROPERTY);
                    propertyDefinition.setRangeTypes(rangeIris.stream().map(rangeIri -> new RangeTypeDto(rangeIri, IriNames.localNameOf(rangeIri))).collect(Collectors.toList()));
                }
                borrowedPropertyDefinitions.add(propertyDefinition);
            }
        });
        return borrowedPropertyDefinitions;
    }

    /**
     * Whether the entity editor must not change this property on an entity of these types: a read-only borrowed property
     * whose domain is one of the types. The Files page writes it ({@code services/files/}).
     */
    public boolean isReadOnlyPropertyOfTypes(String propertyIri, Collection<String> typeIris) {
        return typeIrisOfReadOnlyDomainsByPropertyIri.getOrDefault(propertyIri, Set.of()).stream().anyMatch(typeIris::contains);
    }

    /** Read-only borrowed property IRI → its domains; filled once by {@link #indexPropertyDefinitions()}. */
    private final Map<String, Set<String>> typeIrisOfReadOnlyDomainsByPropertyIri = new HashMap<>();

    private static boolean isRicoNamespaceKey(String namespaceKey) {
        return IriNames.withoutTrailingSeparator(namespaceKey).equals(RicoOntologyModel.RICO_BASE_IRI);
    }

    private Map<String, Set<String>> directSubclassIrisBySuperclassIri; // superclass URI -> direct subclass URIs

    @SuppressWarnings("unchecked")
    private void buildDirectSubclassIndex() {
        directSubclassIrisBySuperclassIri = new HashMap<>();
        Map<String, Object> ontologyParametersByNamespaceKey = (Map<String, Object>) ontologiesParameters.get("ontologies");
        if (ontologyParametersByNamespaceKey == null) return;
        for (String namespaceKey : ontologyParametersByNamespaceKey.keySet()) {
            Map<String, List<String>> superclassIrisByClassIri = getOntologySchema(namespaceKey).getSuperclassIrisByClassIri();
            if (superclassIrisByClassIri == null) continue;
            superclassIrisByClassIri.forEach((classIri, superclassIris) -> superclassIris.forEach(superclassIri ->
                    directSubclassIrisBySuperclassIri.computeIfAbsent(superclassIri, absentSuperclassIri -> new LinkedHashSet<>()).add(classIri)));
        }
    }

    /** Returns typeIri plus every transitive subclass known from the loaded ontology schemas. */
    public Set<String> typeIriAndSubtypeIris(String typeIri) {
        Set<String> typeIriAndSubtypeIris = new LinkedHashSet<>();
        Deque<String> toVisit = new ArrayDeque<>();
        typeIriAndSubtypeIris.add(typeIri);
        toVisit.push(typeIri);
        while (!toVisit.isEmpty()) {
            for (String subtypeIri : directSubclassIrisBySuperclassIri.getOrDefault(toVisit.pop(), Set.of())) {
                if (typeIriAndSubtypeIris.add(subtypeIri)) toVisit.push(subtypeIri);
            }
        }
        return typeIriAndSubtypeIris;
    }


    // =============================
    // RELATION CLASSES (RiC-O)
    // =============================

    /** A configured main relation ({@code mainRelations}), its main properties as full IRIs. */
    private record MainRelation(String relationClassIri, List<String> mainPropertyIris, String label) {}

    /** The relation classes of RiC-O, sorted by local name; filled once by {@link #indexRelationClasses()}. */
    private List<RelationClassDto> relationClasses = List.of();
    private Map<String, RelationClassDto> relationClassByIri = Map.of();
    private Map<String, DirectLinkKind> directLinkKindByPropertyIri = Map.of();
    /** {@code rico:Relation} and all its subclasses, with or without a known shape. */
    private Set<String> relationTypeIriSet = Set.of();
    /** The role properties of the relation classes, and the object properties whose range is a relation type. */
    private Set<String> relationValuedPropertyIris = Set.of();
    /** Namespace key → the configured main relations, by relation class IRI, in configuration order. */
    private Map<String, Map<String, MainRelation>> mainRelationsByNamespaceKey = Map.of();

    private void indexRelationClasses() {
        try {
            relationClasses = RelationClassExtractor.extractRelationClasses(ricoOntologyModel.model());
        } catch (RuntimeException e) {
            LOGGER.error("Cannot read the relation classes of RiC-O: none is offered", e);
            relationClasses = List.of();
        }
        Map<String, RelationClassDto> relationClassesByIri = new LinkedHashMap<>();
        Map<String, DirectLinkKind> directLinkKindsByPropertyIri = new HashMap<>();
        Set<String> relationValuedProperties = new HashSet<>();
        for (RelationClassDto relationClass : relationClasses) {
            relationClassesByIri.put(relationClass.iri(), relationClass);
            if (relationClass.equivalentPropertyIri() != null) {
                directLinkKindsByPropertyIri.putIfAbsent(relationClass.equivalentPropertyIri(), new DirectLinkKind(relationClass.iri(),
                        relationClass.shape() == RelationShape.DIRECTED ? DirectLinkKind.Direction.FORWARD : DirectLinkKind.Direction.CONNECTING));
            }
            if (relationClass.inverseEquivalentPropertyIri() != null) {
                directLinkKindsByPropertyIri.putIfAbsent(relationClass.inverseEquivalentPropertyIri(), new DirectLinkKind(relationClass.iri(), DirectLinkKind.Direction.INVERSE));
            }
            if (relationClass.rolePropertyIri() != null) relationValuedProperties.add(relationClass.rolePropertyIri());
        }
        relationTypeIriSet = Set.copyOf(typeIriAndSubtypeIris(RicoRelationTerms.RELATION_CLASS_IRI));
        for (String namespaceKey : getOntologyParametersByNamespaceKey().keySet()) {
            for (OntologyPropertyDto propertyDefinition : getOntologySchema(namespaceKey).getPropertyDefinitions()) {
                List<RangeTypeDto> rangeTypes = propertyDefinition.getRangeTypes();
                if (propertyDefinition.getKind() == PropertyKind.OBJECT_PROPERTY && rangeTypes != null && !rangeTypes.isEmpty()
                        && rangeTypes.stream().allMatch(rangeType -> relationTypeIriSet.contains(rangeType.getIri()))) {
                    relationValuedProperties.add(propertyDefinition.getIri());
                }
            }
        }
        relationClassByIri = Collections.unmodifiableMap(relationClassesByIri);
        directLinkKindByPropertyIri = Map.copyOf(directLinkKindsByPropertyIri);
        relationValuedPropertyIris = Set.copyOf(relationValuedProperties);
        LOGGER.info("RiC-O relation classes: {} ({} direct properties)", relationClasses.size(), directLinkKindByPropertyIri.size());
    }

    /**
     * Reads and checks the {@code mainRelations} section of each ontology: a key that is not a relation
     * class, or a main property that is not defined with the relation class (or a superclass) as domain,
     * is logged and skipped.
     */
    @SuppressWarnings("unchecked")
    private void readMainRelations() {
        Map<String, Map<String, MainRelation>> mainRelationsOfAllOntologies = new HashMap<>();
        getOntologyParametersByNamespaceKey().forEach((namespaceKey, ontologyParameters) -> {
            if (!(ontologyParameters.get("mainRelations") instanceof Map<?, ?> rawMainRelations)) return;
            String normalizedNamespace = IriNames.withoutTrailingSeparator(namespaceKey);
            Map<String, MainRelation> mainRelationByClassIri = new LinkedHashMap<>();
            rawMainRelations.forEach((rawRelationClassKey, rawMainRelation) -> {
                String relationClassKey = String.valueOf(rawRelationClassKey);
                RelationClassDto relationClass = relationClasses.stream()
                        .filter(candidateClass -> candidateClass.iri().equals(relationClassKey)
                                || (candidateClass.localName().equals(relationClassKey) && IriNames.normalizedNamespaceOf(candidateClass.iri()).equals(normalizedNamespace)))
                        .findFirst().orElse(null);
                if (relationClass == null) {
                    LOGGER.warn("configuration.json, {} mainRelations: '{}' is not a relation class of a known shape, skipped", namespaceKey, relationClassKey);
                    return;
                }
                Map<String, Object> mainRelationParameters = rawMainRelation instanceof Map<?, ?> rawParameters ? (Map<String, Object>) rawParameters : Map.of();
                Set<String> relationClassAndSuperclassIris = typeIriAndSuperclassIris(relationClass.iri());
                List<String> mainPropertyIris = new ArrayList<>();
                for (String configuredProperty : configuredSectionValues(mainRelationParameters.get("mainProperties"))) {
                    Optional<String> mainPropertyIri = getOntologySchema(namespaceKey).getPropertyDefinitions().stream()
                            .filter(definition -> definition.getIri().equals(configuredProperty) || definition.getLocalName().equals(configuredProperty))
                            .filter(definition -> definition.getDomainIri() == null || relationClassAndSuperclassIris.contains(definition.getDomainIri()))
                            .map(OntologyPropertyDto::getIri)
                            .findFirst();
                    if (mainPropertyIri.isEmpty()) {
                        LOGGER.warn("configuration.json, mainRelations {}: '{}' is not a property defined for this relation class, skipped", relationClass.localName(), configuredProperty);
                    } else if (!mainPropertyIris.contains(mainPropertyIri.get())) {
                        mainPropertyIris.add(mainPropertyIri.get());
                    }
                }
                String configuredLabel = mainRelationParameters.get("label") instanceof String label && !label.isBlank() ? label : null;
                mainRelationByClassIri.put(relationClass.iri(), new MainRelation(relationClass.iri(), List.copyOf(mainPropertyIris), configuredLabel));
            });
            mainRelationsOfAllOntologies.put(namespaceKey, Collections.unmodifiableMap(mainRelationByClassIri));
        });
        mainRelationsByNamespaceKey = Map.copyOf(mainRelationsOfAllOntologies);
    }

    /** A class and all its superclasses known from the loaded ontology schemas. */
    private Set<String> typeIriAndSuperclassIris(String typeIri) {
        Map<String, List<String>> superclassIrisByClassIri = new HashMap<>();
        getOntologyParametersByNamespaceKey().keySet().forEach(namespaceKey ->
                superclassIrisByClassIri.putAll(getOntologySchema(namespaceKey).getSuperclassIrisByClassIri()));
        Set<String> typeIriAndSuperclassIris = new LinkedHashSet<>(List.of(typeIri));
        Deque<String> classIrisToVisit = new ArrayDeque<>(List.of(typeIri));
        while (!classIrisToVisit.isEmpty()) {
            for (String superclassIri : superclassIrisByClassIri.getOrDefault(classIrisToVisit.pop(), List.of())) {
                if (typeIriAndSuperclassIris.add(superclassIri)) classIrisToVisit.push(superclassIri);
            }
        }
        return typeIriAndSuperclassIris;
    }

    /** The relation classes of one ontology for its catalog entry, with the configured labels. */
    private List<RelationClassDto> relationClassesOfOntology(String normalizedNamespace, Map<String, MainRelation> mainRelationByClassIri) {
        return relationClasses.stream()
                .filter(relationClass -> IriNames.normalizedNamespaceOf(relationClass.iri()).equals(normalizedNamespace))
                .map(relationClass -> {
                    MainRelation mainRelation = mainRelationByClassIri.get(relationClass.iri());
                    return mainRelation != null && mainRelation.label() != null ? relationClass.withLabel(mainRelation.label()) : relationClass;
                })
                .toList();
    }

    private static Map<String, List<String>> mainPropertiesByRelationClassLocalName(Map<String, MainRelation> mainRelationByClassIri) {
        Map<String, List<String>> mainPropertiesByRelationClassLocalName = new LinkedHashMap<>();
        mainRelationByClassIri.values().forEach(mainRelation ->
                mainPropertiesByRelationClassLocalName.put(IriNames.localNameOf(mainRelation.relationClassIri()), mainRelation.mainPropertyIris()));
        return mainPropertiesByRelationClassLocalName;
    }

    /** Every relation class of a known shape (RiC-O), sorted by local name. */
    public List<RelationClassDto> getRelationClasses() {
        return relationClasses;
    }

    /** The relation class of this IRI, or empty. */
    public Optional<RelationClassDto> getRelationClass(String relationClassIri) {
        return Optional.ofNullable(relationClassByIri.get(relationClassIri));
    }

    /** The most specific relation class among an entity's types (one that is not a superclass of another), or empty. */
    public Optional<RelationClassDto> relationClassOfTypes(Collection<String> typeIris) {
        List<RelationClassDto> relationClassesOfTypes = typeIris.stream().distinct()
                .map(relationClassByIri::get).filter(Objects::nonNull).toList();
        return relationClassesOfTypes.stream()
                .filter(candidateClass -> relationClassesOfTypes.stream().noneMatch(otherClass -> otherClass != candidateClass
                        && typeIriAndSubtypeIris(candidateClass.iri()).contains(otherClass.iri())))
                .findFirst()
                .or(() -> relationClassesOfTypes.stream().findFirst());
    }

    /** Whether this type is {@code rico:Relation} or one of its subclasses. */
    public boolean isRelationType(String typeIri) {
        return relationTypeIriSet.contains(typeIri);
    }

    /** A role property of a relation class, or an object property whose range is a relation type: never offered to the user. */
    public boolean isRelationValuedProperty(String propertyIri) {
        return relationValuedPropertyIris.contains(propertyIri);
    }

    /** What a direct property is for the relation classes, or empty when it is the equivalent property of none. */
    public Optional<DirectLinkKind> directLinkKindOf(String propertyIri) {
        return Optional.ofNullable(directLinkKindByPropertyIri.get(propertyIri));
    }

    /** The {@code owl:inverseOf} of a property of a defined ontology (declared either way), or null. */
    public String inversePropertyIriOf(String propertyIri) {
        OntologyPropertyDto propertyDefinition = getPropertyDefinition(propertyIri);
        return propertyDefinition != null ? propertyDefinition.getInversePropertyIri() : null;
    }

    /** Whether the property is declared {@code owl:SymmetricProperty} in its ontology file. */
    public boolean isSymmetricProperty(String propertyIri) {
        OntologyPropertyDto propertyDefinition = getPropertyDefinition(propertyIri);
        return propertyDefinition != null && propertyDefinition.isSymmetric();
    }
}