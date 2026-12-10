package fr.cnrs.lacito.fieldarchive.services;

import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfContexts;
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

    private static final Logger log = LoggerFactory.getLogger(OntologyService.class);

    private static final ValueFactory vf = SimpleValueFactory.getInstance();

    private IRI metaCtx() {
        return vf.createIRI(RdfContexts.CTX_META);
    }

    private IRI ontologyType() {
        return vf.createIRI(RdfNamespaces.APP, "OntologyNamespace");
    }

//    private final Map<String, List<Map<String, String>>> definedTypesCache = new ConcurrentHashMap<>();

//    private List<Map<String, String>> getDefinedTypes(String namespacePrefix, Map<String, Object> ontologyData) {
//        return definedTypesCache.computeIfAbsent(namespacePrefix, p -> {
//            String file = (String) ontologyData.get("file");
//            if (file == null || file.isBlank()) {
//                return List.of();
//            }
//            return loadDefinedTypesFromFile(file, namespacePrefix);
//        });
//    }

    private List<Map<String, String>> loadDefinedTypesFromFile(String classpathFile, String namespacePrefix) {
        Model model = parseOntologyModel(classpathFile, namespacePrefix).orElse(null);
        if (model == null) {
            return List.of();
        }

        IRI owlClass = vf.createIRI("http://www.w3.org/2002/07/owl#Class");
        IRI rdfsClass = vf.createIRI("http://www.w3.org/2000/01/rdf-schema#Class");

        Set<Resource> classSubjects = new LinkedHashSet<>();
        classSubjects.addAll(model.filter(null, RDF.TYPE, owlClass).subjects());
        classSubjects.addAll(model.filter(null, RDF.TYPE, rdfsClass).subjects());

        List<Map<String, String>> result = new ArrayList<>();
        for (Resource subject : classSubjects) {
            if (!(subject instanceof IRI typeIri)) continue;
            if (!typeIri.stringValue().startsWith(namespacePrefix)) continue;

            String label = model.filter(typeIri, RDFS.LABEL, null).stream()
                    .map(Statement::getObject)
                    .filter(v -> v instanceof Literal)
                    .map(v -> (Literal) v)
                    .filter(lit -> {
                        String lang = lit.getLanguage().orElse("");
                        return lang.isEmpty() || lang.equals("en") || lang.equals("fr");
                    })
                    .findFirst()
                    .map(Literal::getLabel)
                    .orElse(extractType(typeIri.stringValue()));

            Map<String, String> entry = new HashMap<>();
            entry.put("uri", typeIri.stringValue());
            entry.put("localName", extractType(typeIri.stringValue()));
            entry.put("label", label);
            result.add(entry);
        }

        result.sort(Comparator.comparing(m -> m.get("localName")));
        return result;
    }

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
    private Optional<Model> parseOntologyModel(String classpathFile, String namespace) {
        ClassPathResource resource = new ClassPathResource(classpathFile);
        if (!resource.exists()) {
            return Optional.empty(); // no local definition shipped for this ontology, nothing to add
        }

        RDFFormat format = Rio.getParserFormatForFileName(classpathFile).orElse(RDFFormat.RDFXML);

        try (InputStream is = resource.getInputStream()) {
            return Optional.of(Rio.parse(is, normalizeNamespace(namespace), format));
        } catch (RDFParseException e) {
            log.warn("Ontology file '{}' could not be parsed as {} (line {}, column {}): {}{}", classpathFile,
                    format.getName(), e.getLineNumber(), e.getColumnNumber(), e.getMessage(), owlXmlHint(resource));
            return Optional.empty();
        } catch (Exception e) {
            log.warn("Ontology file '{}' could not be read: {}", classpathFile, e.getMessage());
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
        try (InputStream is = resource.getInputStream()) {
            String head = new String(is.readNBytes(2048), StandardCharsets.UTF_8);
            if (head.contains("<Ontology ") && head.contains("www.w3.org/2002/07/owl#")) {
                return " -- this file looks like OWL/XML (Functional-Style XML) syntax, which RDF4J cannot parse;"
                        + " re-export it as RDF/XML to fix this.";
            }
        } catch (Exception ignored) {
            // best-effort hint only
        }
        return "";
    }


    public OntologyService() {
        loadConfig();
        preloadSchemas();
        buildDescendantsIndex();
    }


    private Map<String, Object> ontologyConfig;

    private static String extractPrefix(String uri) {
        if (uri.contains("#")) {
            return uri.substring(0, uri.indexOf("#"));
        } else {
            int lastSlash = uri.lastIndexOf("/");
            return (lastSlash != -1) ? uri.substring(0, lastSlash) : uri;
        }
    }
    private static String extractType(String uri) {
        if (uri.contains("#")) {
            return uri.substring(uri.indexOf("#") +1);
        } else {
            int lastSlash = uri.lastIndexOf("/");
            return (lastSlash != -1) ? uri.substring(lastSlash+1) : uri;
        }
    }

    private void loadConfig() {
        try {
            ObjectMapper mapper = new ObjectMapper();
            InputStream is = new ClassPathResource("ontologies/configuration.json").getInputStream();

            ontologyConfig = mapper.readValue(is, Map.class);

        } catch (Exception e) {
            e.printStackTrace();
        }
    }



    private void requireProjectOpen() {
        if (!ProjectContext.isOpen()) {
            throw new BadRequestException("Aucun projet ouvert.");
        }
    }




    // =============================
    // ALL USED TYPES GROUPED BY ONTOLOGY
    // =============================
    private static String normalizeNamespace(String ns) {
        if (ns != null && (ns.endsWith("#") || ns.endsWith("/"))) {
            return ns.substring(0, ns.length() - 1);
        }
        return ns;
    }

    /** The ontology catalog, keyed by namespace (as written in configuration.json). */
    public Map<String, OntologyCatalogEntryDto> getOntologyCatalog() {

        String query = """
        PREFIX rdf: <http://www.w3.org/1999/02/22-rdf-syntax-ns#>

        SELECT DISTINCT ?type WHERE {
            ?s rdf:type ?type .
        }
        """;

        List<String> types = new ArrayList<>();

        try (RepositoryConnection conn =
                     ProjectContext.getRepository().getConnection()) {

            TupleQuery tupleQuery = conn.prepareTupleQuery(query);

            try (TupleQueryResult result = tupleQuery.evaluate()) {

                while (result.hasNext()) {
                    BindingSet binding = result.next();
                    Value type = binding.getValue("type");
                    types.add(type.stringValue());
                }
            }
        }

        Map<String, List<String>> grouped = types.stream()
                .collect(Collectors.groupingBy(
                        t -> normalizeNamespace(extractPrefix(t)),
                        Collectors.mapping(Function.identity(), Collectors.toList())
                ));

        Map<String, Object> ontologies = (Map<String, Object>) ontologyConfig.get("ontologies");
        Map<String, OntologyCatalogEntryDto> ontologyCatalog = new HashMap<>();

        ontologies.forEach((namespace, rawOntologyConfiguration) -> {
            String normalizedNamespace = normalizeNamespace(namespace);
            Map<String, Object> ontologyConfiguration = (Map<String, Object>) rawOntologyConfiguration;

            List<String> usedTypeIrisOfOntology = grouped.getOrDefault(normalizedNamespace, List.of());

            // Types already offered under "Main Types" or "Main Terminologies" are not repeated under "Used Types".
            Set<String> configuredIris = new HashSet<>(extractConfiguredIris(ontologyConfiguration, "mainTypes"));
            configuredIris.addAll(extractConfiguredIris(ontologyConfiguration, "mainTerminologies"));
            List<String> usedTypeIrisNotConfigured = usedTypeIrisOfOntology.stream()
                    .filter(t -> !configuredIris.contains(t))
                    .collect(Collectors.toList());

            Set<String> alreadyCoveredLocalNames = new HashSet<>();
            usedTypeIrisOfOntology.forEach(u -> alreadyCoveredLocalNames.add(extractType(u)));
            alreadyCoveredLocalNames.addAll(extractConfiguredNames(ontologyConfiguration, "mainTypes"));
            alreadyCoveredLocalNames.addAll(extractConfiguredNames(ontologyConfiguration, "mainTerminologies"));

            OntologySchemaDto ontologySchemaDto = this.getOntologySchema(namespace);

            List<OntologyTypeDto> otherDefinedTypes = ontologySchemaDto.getTypes().stream()
                    .filter(t -> !alreadyCoveredLocalNames.contains(t.getLocalName()))
                    .collect(Collectors.toList());

            Map<String, List<String>> superclassIrisByClassIri = ontologySchemaDto.getSuperclassIrisByClassIri();

            ontologyCatalog.put(namespace, new OntologyCatalogEntryDto(
                    (String) ontologyConfiguration.get("name"),
                    (String) ontologyConfiguration.get("url"),
                    (String) ontologyConfiguration.get("description"),
                    configuredValuesOrNullWhenAbsent(ontologyConfiguration, "mainTypes"),
                    configuredValuesOrNullWhenAbsent(ontologyConfiguration, "mainTerminologies"),
                    (Map<String, List<String>>) ontologyConfiguration.get("mainProperties"),
                    usedTypeIrisNotConfigured,
                    otherDefinedTypes,
                    ontologySchemaDto.getPropertyDefinitions(),
                    superclassIrisByClassIri != null ? superclassIrisByClassIri : Map.of(),
                    configuredValuesOrNullWhenAbsent(ontologyConfiguration, "hiddenPropertyLocalNames")));
        });

        return ontologyCatalog;
    }

    /** The values of a configuration list; null when the ontology's configuration has no such section. */
    private static List<String> configuredValuesOrNullWhenAbsent(Map<String, Object> ontologyConfiguration, String sectionKey) {
        return ontologyConfiguration.get(sectionKey) == null ? null : configuredValues(ontologyConfiguration.get(sectionKey));
    }

    /** The values of a configuration list (a JSON array of IRIs or local names); empty when absent. */
    public static List<String> configuredValues(Object configurationSection) {
        if (!(configurationSection instanceof List<?> rawValues)) return List.of();
        return rawValues.stream().map(String::valueOf).collect(Collectors.toList());
    }

    private Set<String> extractConfiguredNames(Map<String, Object> ontologyData, String sectionKey) {
        return extractConfiguredIris(ontologyData, sectionKey).stream()
                .map(OntologyService::extractType)
                .collect(Collectors.toSet());
    }

    /** The IRIs listed in a configuration section. */
    private Set<String> extractConfiguredIris(Map<String, Object> ontologyData, String sectionKey) {
        return new HashSet<>(configuredValues(ontologyData.get(sectionKey)));
    }







    /**
     * The entries of {@code configuration.json}, keyed by namespace as written in the file
     * (name, mainTypes, mainTerminologies, mainProperties…), read-only.
     */
    @SuppressWarnings("unchecked")
    public Map<String, Map<String, Object>> getConfiguredOntologies() {
        if (ontologyConfig == null) return Map.of();
        Map<String, Object> ontologies = (Map<String, Object>) ontologyConfig.get("ontologies");
        if (ontologies == null) return Map.of();
        Map<String, Map<String, Object>> out = new LinkedHashMap<>();
        ontologies.forEach((ns, data) -> out.put(ns, Collections.unmodifiableMap((Map<String, Object>) data)));
        return Collections.unmodifiableMap(out);
    }

    public OntologyPropertyDto getPropertyDefinitionByIri(String propertyUri) {
        if (propertyUri == null || propertyUri.isBlank()) return null;

        String namespace = normalizeNamespace(extractPrefix(propertyUri));

        OntologySchemaDto schema = getOntologySchema(namespace);
        if (schema == null || schema.getPropertyDefinitions() == null) return null;

        return schema.getPropertyDefinitions().stream()
                .filter(p -> propertyUri.equals(p.getIri()))
                .findFirst()
                .orElse(null);
    }



    @SuppressWarnings("unchecked")
    private void preloadSchemas() {
        if (ontologyConfig == null) return;
        Map<String, Object> ontologies = (Map<String, Object>) ontologyConfig.get("ontologies");
        if (ontologies == null) return;
        ontologies.keySet().forEach(this::getOntologySchema);
    }
    private final Map<String, OntologySchemaDto> schemaCache = new ConcurrentHashMap<>();

    @SuppressWarnings("unchecked")
    public OntologySchemaDto getOntologySchema(String namespacePrefix) {
        return schemaCache.computeIfAbsent(namespacePrefix, p -> {
            Map<String, Object> ontologies = (Map<String, Object>) ontologyConfig.get("ontologies");
            Map<String, Object> ontologyData = ontologies != null ? (Map<String, Object>) ontologies.get(p) : null;
            if (ontologyData == null) return new OntologySchemaDto(List.of(), List.of(), Map.of());

            String file = (String) ontologyData.get("file");
            if (file == null || file.isBlank()) return new OntologySchemaDto(List.of(), List.of(), Map.of());

            Model model = parseOntologyModel(file, p).orElse(null);
            if (model == null) return new OntologySchemaDto(List.of(), List.of(), Map.of());

            return OntologySchemaExtractor.extract(model, normalizeNamespace(p));
        });
    }

    private Map<String, Set<String>> descendantsIndex; // superclass URI -> direct subclass URIs

    @SuppressWarnings("unchecked")
    private void buildDescendantsIndex() {
        descendantsIndex = new HashMap<>();
        Map<String, Object> ontologies = (Map<String, Object>) ontologyConfig.get("ontologies");
        if (ontologies == null) return;
        for (String prefix : ontologies.keySet()) {
            Map<String, List<String>> hierarchy = getOntologySchema(prefix).getSuperclassIrisByClassIri();
            if (hierarchy == null) continue;
            hierarchy.forEach((child, supers) -> supers.forEach(sup ->
                    descendantsIndex.computeIfAbsent(sup, k -> new LinkedHashSet<>()).add(child)));
        }
    }

    /** Returns typeIri plus every transitive subclass known from the loaded ontology schemas. */
    public Set<String> expandWithSubtypes(String typeIri) {
        Set<String> result = new LinkedHashSet<>();
        Deque<String> toVisit = new ArrayDeque<>();
        result.add(typeIri);
        toVisit.push(typeIri);
        while (!toVisit.isEmpty()) {
            for (String child : descendantsIndex.getOrDefault(toVisit.pop(), Set.of())) {
                if (result.add(child)) toVisit.push(child);
            }
        }
        return result;
    }

}