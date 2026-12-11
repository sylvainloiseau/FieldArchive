package fr.cnrs.lacito.fieldarchive.services.matching.config;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.OntologyTypeDto;
import fr.cnrs.lacito.fieldarchive.dtos.OntologyPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.OntologySchemaDto;
import fr.cnrs.lacito.fieldarchive.dtos.PropertyKind;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchLink;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConceptDto;
import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.matching.DataSourceDescriptorReader;
import fr.cnrs.lacito.fieldarchive.services.matching.MatchingFileStore;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.XSD;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * What the matching settings page offers: the types and predicates known to the ontologies or
 * used in the data (with usage counts per source), the coverage of a group's concepts, and the
 * data facts used for the validation warnings.
 */
@Service
public class MatchingVocabularyService {

    private static final int MAX_ROWS = 200_000;
    private static final Set<String> DATE_TYPES = Set.of(XSD.DATE.stringValue(), XSD.DATETIME.stringValue(),
            XSD.GYEAR.stringValue(), XSD.GYEARMONTH.stringValue());
    private static final Set<String> NUMBER_TYPES = Set.of(XSD.INTEGER.stringValue(), XSD.INT.stringValue(),
            XSD.LONG.stringValue(), XSD.DECIMAL.stringValue(), XSD.DOUBLE.stringValue(), XSD.FLOAT.stringValue(),
            XSD.NON_NEGATIVE_INTEGER.stringValue(), XSD.POSITIVE_INTEGER.stringValue(), XSD.SHORT.stringValue());

    private final OntologyService ontologyService;
    private final DataSourceDescriptorReader dataSourceDescriptorReader;
    private final MatchingFileStore matchingFileStore;
    private final MatchingConfigurationService matchingConfigurationService;

    private Set<String> cachedUsedTypeIris;
    private Set<String> cachedUsedPredicateIris;
    private String cachedProjectName;

    public MatchingVocabularyService(OntologyService ontologyService, DataSourceDescriptorReader dataSourceDescriptorReader, MatchingFileStore matchingFileStore,
                                     MatchingConfigurationService matchingConfigurationService) {
        this.ontologyService = ontologyService;
        this.dataSourceDescriptorReader = dataSourceDescriptorReader;
        this.matchingFileStore = matchingFileStore;
        this.matchingConfigurationService = matchingConfigurationService;
    }

    @EventListener
    public synchronized void onProjectDataChanged(ProjectDataChangedEvent event) {
        cachedUsedTypeIris = null;
        cachedUsedPredicateIris = null;
    }

    // =========================
    //  Validation context
    // =========================

    public MatchingConfigurationValidator.ProjectVocabulary projectVocabulary() {
        if (!ProjectContext.isProjectOpen()) return null;
        Set<String> definedTypeIris = definedTypeByIri().keySet();
        Set<String> usedTypeIris = usedTypeIris();
        Set<String> usedPredicateIris = usedPredicateIris();
        Set<String> referencedTypeGroupIds = new HashSet<>();
        for (MatchLink link : matchingFileStore.readMatchingFile(ProjectContext.getOpenProjectName()).links) {
            if (link.typeGroupId != null) referencedTypeGroupIds.add(link.typeGroupId);
        }
        return new MatchingConfigurationValidator.ProjectVocabulary() {
            public Set<String> definedTypeIris() { return definedTypeIris; }
            public Set<String> usedTypeIris() { return usedTypeIris; }
            public Set<String> usedPredicateIris() { return usedPredicateIris; }
            public Set<String> typeGroupIdsReferencedByLinks() { return referencedTypeGroupIds; }
        };
    }

    private synchronized Set<String> usedTypeIris() {
        refreshCaches();
        return cachedUsedTypeIris;
    }

    private synchronized Set<String> usedPredicateIris() {
        refreshCaches();
        return cachedUsedPredicateIris;
    }

    private void refreshCaches() {
        String project = ProjectContext.getOpenProjectName();
        if (cachedUsedTypeIris != null && Objects.equals(project, cachedProjectName)) return;
        Set<String> typeIris = new HashSet<>(), predicateIris = new HashSet<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor s : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                String g = s.graphIri().stringValue();
                for (BindingSet bs : selectRows(connection, "SELECT DISTINCT ?t WHERE { GRAPH <" + g + "> { ?s a ?t } }")) {
                    typeIris.add(bs.getValue("t").stringValue());
                }
                for (BindingSet bs : selectRows(connection, "SELECT DISTINCT ?p WHERE { GRAPH <" + g + "> { ?s ?p ?o } }")) {
                    predicateIris.add(bs.getValue("p").stringValue());
                }
            }
        }
        cachedUsedTypeIris = typeIris;
        cachedUsedPredicateIris = predicateIris;
        cachedProjectName = project;
    }

    // =========================
    //  Types
    // =========================

    public List<TypeCandidateDto> listTypeCandidates() {
        requireProjectOpen();
        Map<String, String> namespaceByPrefix = namespaceByPrefix();
        Map<String, TypeCandidateDto> out = new LinkedHashMap<>();
        definedTypeByIri().forEach((iri, info) -> {
            TypeCandidateDto t = new TypeCandidateDto();
            t.iri = iri;
            t.curie = MatchingConfigurationWriter.compactToCurie(iri, namespaceByPrefix);
            t.label = info[0];
            t.ontologyNamespace = info[1];
            t.isDefined = true;
            out.put(iri, t);
        });
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor s : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                String q = "SELECT ?t (COUNT(DISTINCT ?s) AS ?n) WHERE { GRAPH <" + s.graphIri().stringValue()
                        + "> { ?s a ?t } FILTER(isIRI(?t)) } GROUP BY ?t";
                for (BindingSet bs : selectRows(connection, q)) {
                    String iri = bs.getValue("t").stringValue();
                    TypeCandidateDto t = out.computeIfAbsent(iri, k -> {
                        TypeCandidateDto x = new TypeCandidateDto();
                        x.iri = k;
                        x.curie = MatchingConfigurationWriter.compactToCurie(k, namespaceByPrefix);
                        return x;
                    });
                    t.usageCountByDataSourceShortName.put(s.shortName(), longValueOf(bs.getValue("n")));
                }
            }
        }
        List<TypeCandidateDto> list = new ArrayList<>(out.values());
        list.sort(Comparator.comparingLong((TypeCandidateDto t) -> -totalUsageCount(t.usageCountByDataSourceShortName)).thenComparing(t -> t.curie));
        return list;
    }

    /** IRI → [label, ontology namespace] of every class of the DefinedOntologies. */
    private Map<String, String[]> definedTypeByIri() {
        Map<String, String[]> out = new LinkedHashMap<>();
        for (String ns : ontologyService.getOntologyParametersByNamespaceKey().keySet()) {
            OntologySchemaDto schema = ontologyService.getOntologySchema(ns);
            if (schema == null || schema.getTypes() == null) continue;
            for (OntologyTypeDto c : schema.getTypes()) {
                if (c.iri != null) out.putIfAbsent(c.iri, new String[]{c.label, ns});
            }
        }
        return out;
    }

    // =========================
    //  Predicates
    // =========================

    public List<PredicateCandidateDto> listPredicateCandidates(List<String> typeIris) {
        requireProjectOpen();
        Map<String, String> namespaceByPrefix = namespaceByPrefix();
        Set<String> expandedTypeIris = expandTypeIris(typeIris, namespaceByPrefix, true);
        Map<String, PredicateCandidateDto> out = new LinkedHashMap<>();
        Map<String, long[]> lengths = new HashMap<>();          // predicate → [total length, literal count]
        Map<String, Map<String, Integer>> kinds = new HashMap<>();

        if (!expandedTypeIris.isEmpty()) {
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                for (DataSourceDescriptorReader.DataSourceDescriptor s : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                    String q = "SELECT ?s ?p ?o WHERE { GRAPH <" + s.graphIri().stringValue() + "> { ?s a ?t . VALUES ?t { "
                            + sparqlIriList(expandedTypeIris) + "} ?s ?p ?o } } LIMIT " + MAX_ROWS;
                    Map<String, Set<String>> subjects = new HashMap<>();
                    for (BindingSet bs : selectRows(connection, q)) {
                        String p = bs.getValue("p").stringValue();
                        if (p.equals(RDF.TYPE.stringValue())) continue;
                        Value o = bs.getValue("o");
                        subjects.computeIfAbsent(p, k -> new HashSet<>()).add(bs.getValue("s").stringValue());
                        PredicateCandidateDto d = out.computeIfAbsent(p, k -> newPredicateCandidate(k, namespaceByPrefix));
                        String kind = o instanceof IRI ? "iri"
                                : o instanceof Literal l ? "literal:" + MatchingConfigurationWriter.compactToCurie(
                                l.getDatatype().stringValue(), namespaceByPrefix) : "other";
                        kinds.computeIfAbsent(p, k -> new HashMap<>()).merge(kind, 1, Integer::sum);
                        if (o instanceof Literal l) {
                            long[] acc = lengths.computeIfAbsent(p, k -> new long[2]);
                            acc[0] += l.getLabel().length();
                            acc[1]++;
                        }
                        if (d.sampleValues.size() < 3) {
                            String sample = o instanceof Literal l ? l.getLabel() : MatchingConfigurationWriter.compactToCurie(o.stringValue(), namespaceByPrefix);
                            if (!d.sampleValues.contains(sample)) d.sampleValues.add(sample.length() > 80 ? sample.substring(0, 80) + "…" : sample);
                        }
                    }
                    subjects.forEach((p, subs) -> out.get(p).usageCountByDataSourceShortName.put(s.shortName(), (long) subs.size()));
                }
            }
        }
        for (PredicateCandidateDto d : out.values()) {
            Map<String, Integer> k = kinds.getOrDefault(d.iri, Map.of());
            d.kind = k.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("unknown");
            long[] acc = lengths.get(d.iri);
            d.averageLength = acc != null && acc[1] > 0 ? (double) acc[0] / acc[1] : null;
        }

        // properties declared on these types (or their superclasses) by the DefinedOntologies
        Set<String> domains = withSuperclassIris(expandedTypeIris);
        for (String ns : ontologyService.getOntologyParametersByNamespaceKey().keySet()) {
            OntologySchemaDto schema = ontologyService.getOntologySchema(ns);
            if (schema == null || schema.getPropertyDefinitions() == null) continue;
            for (OntologyPropertyDto p : schema.getPropertyDefinitions()) {
                if (p.getIri() == null || p.getDomainIri() == null || !domains.contains(p.getDomainIri())) continue;
                PredicateCandidateDto d = out.computeIfAbsent(p.getIri(), k -> {
                    PredicateCandidateDto x = newPredicateCandidate(k, namespaceByPrefix);
                    x.kind = p.getKind() == PropertyKind.OBJECT_PROPERTY ? "iri"
                            : p.getDatatypeIri() != null ? "literal:" + MatchingConfigurationWriter.compactToCurie(p.getDatatypeIri(), namespaceByPrefix)
                            : "unknown";
                    return x;
                });
                d.isDefined = true;
                if (d.label == null) d.label = p.getLabel();
            }
        }
        for (PredicateCandidateDto d : out.values()) d.suggestedComparator = suggestComparatorFor(d);

        List<PredicateCandidateDto> list = new ArrayList<>(out.values());
        list.sort(Comparator.comparingLong((PredicateCandidateDto d) -> -totalUsageCount(d.usageCountByDataSourceShortName)).thenComparing(d -> d.curie));
        return list;
    }

    private static PredicateCandidateDto newPredicateCandidate(String iri, Map<String, String> namespaceByPrefix) {
        PredicateCandidateDto d = new PredicateCandidateDto();
        d.iri = iri;
        d.curie = MatchingConfigurationWriter.compactToCurie(iri, namespaceByPrefix);
        return d;
    }

    static String suggestComparatorFor(PredicateCandidateDto d) {
        String kind = d.kind == null ? "unknown" : d.kind;
        if (kind.equals("iri")) return ComparatorKind.LINKED_ENTITY.jsonName();
        if (kind.startsWith("literal:")) {
            String datatype = MatchingConfigurationLoader.expandCurie(kind.substring("literal:".length()), Map.of());
            if (DATE_TYPES.contains(datatype)) return ComparatorKind.DATE.jsonName();
            if (NUMBER_TYPES.contains(datatype)) return ComparatorKind.NUMBER.jsonName();
        }
        if (RdfEntityService.NAME_PREDICATES.contains(d.iri)) return ComparatorKind.NAME.jsonName();
        if (d.averageLength != null && d.averageLength > 100) return ComparatorKind.TEXT.jsonName();
        return ComparatorKind.STRING.jsonName();
    }

    // =========================
    //  Coverage
    // =========================

    public GroupCoverageDto computeTypeGroupCoverage(CoverageRequest request) {
        requireProjectOpen();
        if (request == null || request.group == null) throw new BadRequestException("A group is required.");
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>(namespaceByPrefix());
        if (request.prefixes != null) namespaceByPrefix.putAll(request.prefixes);
        boolean subclasses = request.includeSubclasses == null || request.includeSubclasses;
        Set<String> typeIris = expandTypeIris(request.group.equivalentTypes, namespaceByPrefix, subclasses);
        GroupCoverageDto out = new GroupCoverageDto();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor s : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                SourceCoverageDto sc = new SourceCoverageDto();
                sc.dataSourceShortName = s.shortName();
                String g = s.graphIri().stringValue();
                if (!typeIris.isEmpty()) {
                    String typed = "GRAPH <" + g + "> { ?s a ?t . VALUES ?t { " + sparqlIriList(typeIris) + "} }";
                    sc.entityCount = countResult(connection, "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { " + typed + " }");
                    if (request.group.concepts != null) {
                        for (Map.Entry<String, MatchingConceptDto> e : request.group.concepts.entrySet()) {
                            ConceptCoverageDto cc = new ConceptCoverageDto();
                            List<String> predicateIris = new ArrayList<>();
                            if (e.getValue() != null && e.getValue().predicates != null) {
                                for (String p : e.getValue().predicates) {
                                    String iri = MatchingConfigurationLoader.expandCurie(p, namespaceByPrefix);
                                    if (MatchingConfigurationLoader.isAbsoluteIri(iri)) predicateIris.add(iri);
                                }
                            }
                            if (!predicateIris.isEmpty() && sc.entityCount > 0) {
                                cc.entitiesWithValue = countResult(connection, "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { " + typed
                                        + " GRAPH <" + g + "> { ?s ?p ?o . VALUES ?p { " + sparqlIriList(new LinkedHashSet<>(predicateIris)) + "} } }");
                                cc.percent = Math.round(1000.0 * cc.entitiesWithValue / sc.entityCount) / 10.0;
                            }
                            sc.concepts.put(e.getKey(), cc);
                        }
                    }
                }
                out.sources.add(sc);
            }
        }
        return out;
    }

    // =========================
    //  Helpers
    // =========================

    private Map<String, String> namespaceByPrefix() {
        Map<String, String> out = new LinkedHashMap<>(MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX);
        try {
            out.putAll(matchingConfigurationService.currentConfigurationDto().prefixes);
        } catch (RuntimeException ignored) {
            // an unreadable project configuration: the implicit prefixes are enough here
        }
        return out;
    }

    private Set<String> expandTypeIris(List<String> typeIris, Map<String, String> namespaceByPrefix, boolean subclasses) {
        Set<String> out = new LinkedHashSet<>();
        if (typeIris == null) return out;
        for (String t : typeIris) {
            String iri = MatchingConfigurationLoader.expandCurie(t, namespaceByPrefix);
            if (!MatchingConfigurationLoader.isAbsoluteIri(iri)) continue;
            if (subclasses) out.addAll(ontologyService.typeIriAndSubtypeIris(iri));
            else out.add(iri);
        }
        return out;
    }

    /** The types and every superclass known from the DefinedOntologies. */
    private Set<String> withSuperclassIris(Set<String> typeIris) {
        Map<String, List<String>> supers = new HashMap<>();
        for (String ns : ontologyService.getOntologyParametersByNamespaceKey().keySet()) {
            OntologySchemaDto schema = ontologyService.getOntologySchema(ns);
            if (schema != null && schema.getSuperclassIrisByClassIri() != null) {
                schema.getSuperclassIrisByClassIri().forEach((c, s) -> supers.computeIfAbsent(c, k -> new ArrayList<>()).addAll(s));
            }
        }
        Set<String> out = new LinkedHashSet<>(typeIris);
        Deque<String> todo = new ArrayDeque<>(typeIris);
        while (!todo.isEmpty()) {
            for (String s : supers.getOrDefault(todo.pop(), List.of())) if (out.add(s)) todo.push(s);
        }
        return out;
    }

    private static String sparqlIriList(Collection<String> iris) {
        StringBuilder sb = new StringBuilder();
        for (String i : iris) sb.append('<').append(i).append("> ");
        return sb.toString();
    }

    private static List<BindingSet> selectRows(RepositoryConnection connection, String q) {
        List<BindingSet> out = new ArrayList<>();
        try (TupleQueryResult r = connection.prepareTupleQuery(q).evaluate()) {
            for (BindingSet bs : r) out.add(bs);
        }
        return out;
    }

    private static long countResult(RepositoryConnection connection, String q) {
        List<BindingSet> rows = selectRows(connection, q);
        return rows.isEmpty() ? 0 : longValueOf(rows.get(0).getValue("n"));
    }

    private static long longValueOf(Value v) {
        return v instanceof Literal l ? l.longValue() : 0;
    }

    private static long totalUsageCount(Map<String, Long> usage) {
        long n = 0;
        for (long v : usage.values()) n += v;
        return n;
    }

    private static void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
    }
}
