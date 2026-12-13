package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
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

            Set<String> alreadyCoveredLocalNames = new HashSet<>();
            usedTypeIrisOfOntology.forEach(usedTypeIri -> alreadyCoveredLocalNames.add(IriNames.localNameOf(usedTypeIri)));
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
                    datatypeChoiceByPropertyLocalNameOrNullWhenAbsent(ontologyParameters)));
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

            return OntologySchemaExtractor.extractOntologySchema(ontologyModel, IriNames.withoutTrailingSeparator(uncachedNamespaceKey));
        });
    }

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

}