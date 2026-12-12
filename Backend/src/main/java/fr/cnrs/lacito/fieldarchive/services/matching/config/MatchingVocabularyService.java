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
        String projectName = ProjectContext.getOpenProjectName();
        if (cachedUsedTypeIris != null && Objects.equals(projectName, cachedProjectName)) return;
        Set<String> typeIris = new HashSet<>(), predicateIris = new HashSet<>();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                String graphValues = dataSourceDescriptor.graphIri().stringValue();
                for (BindingSet bindingSet : selectRows(connection, "SELECT DISTINCT ?t WHERE { GRAPH <" + graphValues + "> { ?s a ?t } }")) {
                    typeIris.add(bindingSet.getValue("t").stringValue());
                }
                for (BindingSet bindingSet : selectRows(connection, "SELECT DISTINCT ?p WHERE { GRAPH <" + graphValues + "> { ?s ?p ?o } }")) {
                    predicateIris.add(bindingSet.getValue("p").stringValue());
                }
            }
        }
        cachedUsedTypeIris = typeIris;
        cachedUsedPredicateIris = predicateIris;
        cachedProjectName = projectName;
    }

    // =========================
    //  Types
    // =========================

    public List<TypeCandidateDto> listTypeCandidates() {
        requireProjectOpen();
        Map<String, String> namespaceByPrefix = namespaceByPrefix();
        Map<String, TypeCandidateDto> typeCandidates = new LinkedHashMap<>();
        definedTypeByIri().forEach((iri, definedType) -> {
            TypeCandidateDto typeCandidate = new TypeCandidateDto();
            typeCandidate.iri = iri;
            typeCandidate.curie = MatchingConfigurationWriter.compactToCurie(iri, namespaceByPrefix);
            typeCandidate.label = definedType[0];
            typeCandidate.ontologyNamespace = definedType[1];
            typeCandidate.isDefined = true;
            typeCandidates.put(iri, typeCandidate);
        });
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                String typeUsageQuery = "SELECT ?t (COUNT(DISTINCT ?s) AS ?n) WHERE { GRAPH <" + dataSourceDescriptor.graphIri().stringValue()
                        + "> { ?s a ?t } FILTER(isIRI(?t)) } GROUP BY ?t";
                for (BindingSet bindingSet : selectRows(connection, typeUsageQuery)) {
                    String iri = bindingSet.getValue("t").stringValue();
                    TypeCandidateDto typeCandidate = typeCandidates.computeIfAbsent(iri, absentTypeIri -> {
                        TypeCandidateDto newTypeCandidate = new TypeCandidateDto();
                        newTypeCandidate.iri = absentTypeIri;
                        newTypeCandidate.curie = MatchingConfigurationWriter.compactToCurie(absentTypeIri, namespaceByPrefix);
                        return newTypeCandidate;
                    });
                    typeCandidate.usageCountByDataSourceShortName.put(dataSourceDescriptor.shortName(), longValueOf(bindingSet.getValue("n")));
                }
            }
        }
        List<TypeCandidateDto> sortedTypeCandidates = new ArrayList<>(typeCandidates.values());
        sortedTypeCandidates.sort(Comparator.comparingLong((TypeCandidateDto typeCandidate) -> -totalUsageCount(typeCandidate.usageCountByDataSourceShortName)).thenComparing(typeCandidate -> typeCandidate.curie));
        return sortedTypeCandidates;
    }

    /** IRI → [label, ontology namespace] of every class of the DefinedOntologies. */
    private Map<String, String[]> definedTypeByIri() {
        Map<String, String[]> definedTypeByIri = new LinkedHashMap<>();
        for (String namespaceKey : ontologyService.getOntologyParametersByNamespaceKey().keySet()) {
            OntologySchemaDto ontologySchema = ontologyService.getOntologySchema(namespaceKey);
            if (ontologySchema == null || ontologySchema.getTypes() == null) continue;
            for (OntologyTypeDto ontologyType : ontologySchema.getTypes()) {
                if (ontologyType.iri != null) definedTypeByIri.putIfAbsent(ontologyType.iri, new String[]{ontologyType.label, namespaceKey});
            }
        }
        return definedTypeByIri;
    }

    // =========================
    //  Predicates
    // =========================

    public List<PredicateCandidateDto> listPredicateCandidates(List<String> typeIris) {
        requireProjectOpen();
        Map<String, String> namespaceByPrefix = namespaceByPrefix();
        Set<String> expandedTypeIris = expandTypeIris(typeIris, namespaceByPrefix, true);
        Map<String, PredicateCandidateDto> predicateCandidates = new LinkedHashMap<>();
        Map<String, long[]> totalLengthAndLiteralCountByPredicateIri = new HashMap<>();          // predicate → [total length, literal count]
        Map<String, Map<String, Integer>> countByValueKindByPredicateIri = new HashMap<>();

        if (!expandedTypeIris.isEmpty()) {
            try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
                for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                    String predicateUsageQuery = "SELECT ?s ?p ?o WHERE { GRAPH <" + dataSourceDescriptor.graphIri().stringValue() + "> { ?s a ?t . VALUES ?t { "
                            + sparqlIriList(expandedTypeIris) + "} ?s ?p ?o } } LIMIT " + MAX_ROWS;
                    Map<String, Set<String>> subjectIrisByPredicateIri = new HashMap<>();
                    for (BindingSet bindingSet : selectRows(connection, predicateUsageQuery)) {
                        String predicateIri = bindingSet.getValue("p").stringValue();
                        if (predicateIri.equals(RDF.TYPE.stringValue())) continue;
                        Value object = bindingSet.getValue("o");
                        subjectIrisByPredicateIri.computeIfAbsent(predicateIri, absentPredicateIri -> new HashSet<>()).add(bindingSet.getValue("s").stringValue());
                        PredicateCandidateDto predicateCandidate = predicateCandidates.computeIfAbsent(predicateIri, absentPredicateIri -> newPredicateCandidate(absentPredicateIri, namespaceByPrefix));
                        String valueKind = object instanceof IRI ? "iri"
                                : object instanceof Literal literal ? "literal:" + MatchingConfigurationWriter.compactToCurie(
                                literal.getDatatype().stringValue(), namespaceByPrefix) : "other";
                        countByValueKindByPredicateIri.computeIfAbsent(predicateIri, absentPredicateIri -> new HashMap<>()).merge(valueKind, 1, Integer::sum);
                        if (object instanceof Literal literal) {
                            long[] totalLengthAndLiteralCount = totalLengthAndLiteralCountByPredicateIri.computeIfAbsent(predicateIri, absentPredicateIri -> new long[2]);
                            totalLengthAndLiteralCount[0] += literal.getLabel().length();
                            totalLengthAndLiteralCount[1]++;
                        }
                        if (predicateCandidate.sampleValues.size() < 3) {
                            String sample = object instanceof Literal literal ? literal.getLabel() : MatchingConfigurationWriter.compactToCurie(object.stringValue(), namespaceByPrefix);
                            if (!predicateCandidate.sampleValues.contains(sample)) predicateCandidate.sampleValues.add(sample.length() > 80 ? sample.substring(0, 80) + "…" : sample);
                        }
                    }
                    subjectIrisByPredicateIri.forEach((predicateIri, subjectIris) -> predicateCandidates.get(predicateIri).usageCountByDataSourceShortName.put(dataSourceDescriptor.shortName(), (long) subjectIris.size()));
                }
            }
        }
        for (PredicateCandidateDto predicateCandidate : predicateCandidates.values()) {
            Map<String, Integer> countByValueKind = countByValueKindByPredicateIri.getOrDefault(predicateCandidate.iri, Map.of());
            predicateCandidate.mostFrequentValueKind = countByValueKind.entrySet().stream().max(Map.Entry.comparingByValue()).map(Map.Entry::getKey).orElse("unknown");
            long[] totalLengthAndLiteralCount = totalLengthAndLiteralCountByPredicateIri.get(predicateCandidate.iri);
            predicateCandidate.averageLength = totalLengthAndLiteralCount != null && totalLengthAndLiteralCount[1] > 0 ? (double) totalLengthAndLiteralCount[0] / totalLengthAndLiteralCount[1] : null;
        }

        // properties declared on these types (or their superclasses) by the DefinedOntologies
        Set<String> domainTypeIris = withSuperclassIris(expandedTypeIris);
        for (String namespaceKey : ontologyService.getOntologyParametersByNamespaceKey().keySet()) {
            OntologySchemaDto ontologySchema = ontologyService.getOntologySchema(namespaceKey);
            if (ontologySchema == null || ontologySchema.getPropertyDefinitions() == null) continue;
            for (OntologyPropertyDto propertyDefinition : ontologySchema.getPropertyDefinitions()) {
                if (propertyDefinition.getIri() == null || propertyDefinition.getDomainIri() == null || !domainTypeIris.contains(propertyDefinition.getDomainIri())) continue;
                PredicateCandidateDto predicateCandidate = predicateCandidates.computeIfAbsent(propertyDefinition.getIri(), absentPredicateIri -> {
                    PredicateCandidateDto newPredicateCandidate = newPredicateCandidate(absentPredicateIri, namespaceByPrefix);
                    newPredicateCandidate.mostFrequentValueKind = propertyDefinition.getKind() == PropertyKind.OBJECT_PROPERTY ? "iri"
                            : propertyDefinition.getDatatypeIri() != null ? "literal:" + MatchingConfigurationWriter.compactToCurie(propertyDefinition.getDatatypeIri(), namespaceByPrefix)
                            : "unknown";
                    return newPredicateCandidate;
                });
                predicateCandidate.isDefined = true;
                if (predicateCandidate.label == null) predicateCandidate.label = propertyDefinition.getLabel();
            }
        }
        for (PredicateCandidateDto predicateCandidate : predicateCandidates.values()) predicateCandidate.suggestedComparator = suggestComparatorFor(predicateCandidate);

        List<PredicateCandidateDto> sortedPredicateCandidates = new ArrayList<>(predicateCandidates.values());
        sortedPredicateCandidates.sort(Comparator.comparingLong((PredicateCandidateDto predicateCandidate) -> -totalUsageCount(predicateCandidate.usageCountByDataSourceShortName)).thenComparing(predicateCandidate -> predicateCandidate.curie));
        return sortedPredicateCandidates;
    }

    private static PredicateCandidateDto newPredicateCandidate(String predicateIri, Map<String, String> namespaceByPrefix) {
        PredicateCandidateDto predicateCandidate = new PredicateCandidateDto();
        predicateCandidate.iri = predicateIri;
        predicateCandidate.curie = MatchingConfigurationWriter.compactToCurie(predicateIri, namespaceByPrefix);
        return predicateCandidate;
    }

    static String suggestComparatorFor(PredicateCandidateDto predicateCandidate) {
        String kind = predicateCandidate.mostFrequentValueKind == null ? "unknown" : predicateCandidate.mostFrequentValueKind;
        if (kind.equals("iri")) return ComparatorKind.LINKED_ENTITY.jsonName();
        if (kind.startsWith("literal:")) {
            String datatype = MatchingConfigurationLoader.expandCurie(kind.substring("literal:".length()), Map.of());
            if (DATE_TYPES.contains(datatype)) return ComparatorKind.DATE.jsonName();
            if (NUMBER_TYPES.contains(datatype)) return ComparatorKind.NUMBER.jsonName();
        }
        if (RdfEntityService.NAME_PREDICATES.contains(predicateCandidate.iri)) return ComparatorKind.NAME.jsonName();
        if (predicateCandidate.averageLength != null && predicateCandidate.averageLength > 100) return ComparatorKind.TEXT.jsonName();
        return ComparatorKind.STRING.jsonName();
    }

    // =========================
    //  Coverage
    // =========================

    public TypeGroupCoverageDto computeTypeGroupCoverage(CoverageRequest request) {
        requireProjectOpen();
        if (request == null || request.typeGroup == null) throw new BadRequestException("A group is required.");
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>(namespaceByPrefix());
        if (request.prefixes != null) namespaceByPrefix.putAll(request.prefixes);
        boolean areSubclassesIncluded = request.includeSubclasses == null || request.includeSubclasses;
        Set<String> typeIris = expandTypeIris(request.typeGroup.equivalentTypes, namespaceByPrefix, areSubclassesIncluded);
        TypeGroupCoverageDto coverage = new TypeGroupCoverageDto();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (DataSourceDescriptorReader.DataSourceDescriptor dataSourceDescriptor : dataSourceDescriptorReader.listDataSourceDescriptors()) {
                SourceCoverageDto sourceCoverage = new SourceCoverageDto();
                sourceCoverage.dataSourceShortName = dataSourceDescriptor.shortName();
                String typeGroupDto = dataSourceDescriptor.graphIri().stringValue();
                if (!typeIris.isEmpty()) {
                    String typed = "GRAPH <" + typeGroupDto + "> { ?s a ?t . VALUES ?t { " + sparqlIriList(typeIris) + "} }";
                    sourceCoverage.entityCount = countResult(connection, "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { " + typed + " }");
                    if (request.typeGroup.concepts != null) {
                        for (Map.Entry<String, MatchingConceptDto> conceptEntry : request.typeGroup.concepts.entrySet()) {
                            ConceptCoverageDto conceptCoverage = new ConceptCoverageDto();
                            List<String> predicateIris = new ArrayList<>();
                            if (conceptEntry.getValue() != null && conceptEntry.getValue().predicates != null) {
                                for (String predicateIri : conceptEntry.getValue().predicates) {
                                    String iri = MatchingConfigurationLoader.expandCurie(predicateIri, namespaceByPrefix);
                                    if (MatchingConfigurationLoader.isAbsoluteIri(iri)) predicateIris.add(iri);
                                }
                            }
                            if (!predicateIris.isEmpty() && sourceCoverage.entityCount > 0) {
                                conceptCoverage.entityWithValueCount = countResult(connection, "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { " + typed
                                        + " GRAPH <" + typeGroupDto + "> { ?s ?p ?o . VALUES ?p { " + sparqlIriList(new LinkedHashSet<>(predicateIris)) + "} } }");
                                conceptCoverage.percentageOfEntities = Math.round(1000.0 * conceptCoverage.entityWithValueCount / sourceCoverage.entityCount) / 10.0;
                            }
                            sourceCoverage.coverageByConceptName.put(conceptEntry.getKey(), conceptCoverage);
                        }
                    }
                }
                coverage.coverageOfDataSources.add(sourceCoverage);
            }
        }
        return coverage;
    }

    // =========================
    //  Helpers
    // =========================

    private Map<String, String> namespaceByPrefix() {
        Map<String, String> namespaceByPrefix = new LinkedHashMap<>(MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX);
        try {
            namespaceByPrefix.putAll(matchingConfigurationService.currentConfigurationDto().prefixes);
        } catch (RuntimeException ignored) {
            // an unreadable project configuration: the implicit prefixes are enough here
        }
        return namespaceByPrefix;
    }

    private Set<String> expandTypeIris(List<String> typeIris, Map<String, String> namespaceByPrefix, boolean areSubclassesIncluded) {
        Set<String> expandedTypeIris = new LinkedHashSet<>();
        if (typeIris == null) return expandedTypeIris;
        for (String typeIriOrCurie : typeIris) {
            String typeIri = MatchingConfigurationLoader.expandCurie(typeIriOrCurie, namespaceByPrefix);
            if (!MatchingConfigurationLoader.isAbsoluteIri(typeIri)) continue;
            if (areSubclassesIncluded) expandedTypeIris.addAll(ontologyService.typeIriAndSubtypeIris(typeIri));
            else expandedTypeIris.add(typeIri);
        }
        return expandedTypeIris;
    }

    /** The types and every superclass known from the DefinedOntologies. */
    private Set<String> withSuperclassIris(Set<String> typeIris) {
        Map<String, List<String>> supers = new HashMap<>();
        for (String namespaceKey : ontologyService.getOntologyParametersByNamespaceKey().keySet()) {
            OntologySchemaDto ontologySchema = ontologyService.getOntologySchema(namespaceKey);
            if (ontologySchema != null && ontologySchema.getSuperclassIrisByClassIri() != null) {
                ontologySchema.getSuperclassIrisByClassIri().forEach((c, superclassIri) -> supers.computeIfAbsent(c, classIri -> new ArrayList<>()).addAll(superclassIri));
            }
        }
        Set<String> typeIrisWithSuperclasses = new LinkedHashSet<>(typeIris);
        Deque<String> todo = new ArrayDeque<>(typeIris);
        while (!todo.isEmpty()) {
            for (String superclassIri : supers.getOrDefault(todo.pop(), List.of())) if (typeIrisWithSuperclasses.add(superclassIri)) todo.push(superclassIri);
        }
        return typeIrisWithSuperclasses;
    }

    private static String sparqlIriList(Collection<String> iris) {
        StringBuilder iriList = new StringBuilder();
        for (String iri : iris) iriList.append('<').append(iri).append("> ");
        return iriList.toString();
    }

    private static List<BindingSet> selectRows(RepositoryConnection connection, String query) {
        List<BindingSet> rows = new ArrayList<>();
        try (TupleQueryResult queryResult = connection.prepareTupleQuery(query).evaluate()) {
            for (BindingSet bindingSet : queryResult) rows.add(bindingSet);
        }
        return rows;
    }

    private static long countResult(RepositoryConnection connection, String countQuery) {
        List<BindingSet> rows = selectRows(connection, countQuery);
        return rows.isEmpty() ? 0 : longValueOf(rows.get(0).getValue("n"));
    }

    private static long longValueOf(Value value) {
        return value instanceof Literal l ? l.longValue() : 0;
    }

    private static long totalUsageCount(Map<String, Long> usageCountByDataSourceShortName) {
        long total = 0;
        for (long count : usageCountByDataSourceShortName.values()) total += count;
        return total;
    }

    private static void requireProjectOpen() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
    }
}
