package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceDto;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.InternalDataBookkeeping;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.QueryLanguage;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.util.*;
import java.util.concurrent.atomic.AtomicLong;

/**
 * How the project's data actually records things, for every namespace: per type, the
 * properties used, how many entities use them, the kind of value, and the recurring values.
 * It is the only way the properties of ontologies other than RiC-O become known to the
 * natural-language agents. Aggregates only: a literal value is shown only when it occurs at
 * least twice and is short, so names, notes and transcriptions never appear.
 */
@Service
public class UsageProfileService {

    private static final int MAX_TYPE_COUNT = 30;
    private static final int MAX_PREDICATE_COUNT_PER_TYPE = 25;
    private static final int MAX_RECURRING_VALUE_COUNT = 8;
    private static final int MAX_RECURRING_LITERAL_LENGTH = 40;
    private static final int QUERY_TIME_LIMIT_SECONDS = 10;

    private final DataSourceService dataSourceService;
    private final RdfEntityService rdfEntityService;
    private final RicoDigestService ricoDigestService;
    private final OntologyService ontologyService;
    private final NamespacePrefixes namespacePrefixes;

    private final AtomicLong dataChangeCount = new AtomicLong();
    private volatile CachedUsageProfile cachedUsageProfile;

    public UsageProfileService(DataSourceService dataSourceService, RdfEntityService rdfEntityService,
                               RicoDigestService ricoDigestService, OntologyService ontologyService, NamespacePrefixes namespacePrefixes) {
        this.dataSourceService = dataSourceService;
        this.rdfEntityService = rdfEntityService;
        this.ricoDigestService = ricoDigestService;
        this.ontologyService = ontologyService;
        this.namespacePrefixes = namespacePrefixes;
    }

    @EventListener
    public void onProjectDataChanged(ProjectDataChangedEvent event) {
        dataChangeCount.incrementAndGet();
    }

    // =========================
    //  Model
    // =========================

    public static final class RecurringValue {
        public String value;       // literal text or IRI
        public boolean isIri;
        public String entityName;       // for IRIs
        public long occurrenceCount;
    }

    public static final class PredicateUsage {
        public String predicateIri;
        public long subjectCount;
        public List<String> valueKinds = new ArrayList<>();         // e.g. "text", "xsd:date", "→ rico:DemographicGroup"
        public List<RecurringValue> recurringValues = new ArrayList<>();
        public Set<String> dataSourceLabels = new TreeSet<>();           // "internal" or the external source short names
    }

    public static final class TypeUsage {
        public String typeIri;
        public long entityCount;
        public List<PredicateUsage> predicateUsages = new ArrayList<>();
    }

    public static final class UsageProfile {
        public List<TypeUsage> typeUsages = new ArrayList<>();
        public Set<String> dataPredicateIris = new TreeSet<>();
        public Map<String, String> namespaceByPrefix = new LinkedHashMap<>();
    }

    private record CachedUsageProfile(Repository repository, long dataChangeCount, UsageProfile usageProfile) {}

    // =========================
    //  UsageProfile
    // =========================

    public UsageProfile currentUsageProfile() {
        Repository repository = ProjectContext.getOpenProjectRepository();
        long currentDataChangeCount = dataChangeCount.get();
        CachedUsageProfile cached = cachedUsageProfile;
        if (cached != null && cached.repository == repository && cached.dataChangeCount == currentDataChangeCount) return cached.usageProfile;
        UsageProfile usageProfile = computeUsageProfile();
        cachedUsageProfile = new CachedUsageProfile(repository, currentDataChangeCount, usageProfile);
        return usageProfile;
    }

    /** Data graphs: the internal and external data sources, never the metadata or ontology graphs. */
    private Map<String, String> dataSourceLabelByGraphIri() {
        Map<String, String> dataSourceLabelByGraphIri = new LinkedHashMap<>();
        for (DataSourceDto dataSource : dataSourceService.listDataSources()) {
            if (dataSource.graphIri == null) continue;
            dataSourceLabelByGraphIri.put(dataSource.graphIri, dataSource.dataSourceKind == DataSourceKind.INTERNAL ? "internal" : dataSource.shortName);
        }
        return dataSourceLabelByGraphIri;
    }

    private static String sparqlIriList(Collection<String> iris) {
        StringBuilder iriList = new StringBuilder();
        for (String iri : iris) iriList.append('<').append(iri).append("> ");
        return iriList.toString();
    }

    private static final String EXCLUDED_PREDICATES_FILTER = "FILTER(?p != <http://www.w3.org/1999/02/22-rdf-syntax-ns#type> && ?p != <"
            + InternalDataBookkeeping.DCTERMS_CREATED + "> && ?p != <" + InternalDataBookkeeping.DCTERMS_MODIFIED + ">) ";

    private List<BindingSet> selectRows(RepositoryConnection connection, String sparql) {
        TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL, sparql);
        query.setMaxExecutionTime(QUERY_TIME_LIMIT_SECONDS);
        List<BindingSet> rows = new ArrayList<>();
        try (TupleQueryResult queryResult = query.evaluate()) {
            while (queryResult.hasNext()) rows.add(queryResult.next());
        }
        return rows;
    }

    private static long longValueOf(BindingSet bindingSet, String bindingName) {
        Value value = bindingSet.getValue(bindingName);
        return value instanceof Literal literal ? literal.longValue() : 0;
    }

    private UsageProfile computeUsageProfile() {
        UsageProfile usageProfile = new UsageProfile();
        Map<String, String> dataSourceLabelByGraphIri = dataSourceLabelByGraphIri();
        if (dataSourceLabelByGraphIri.isEmpty()) return usageProfile;
        String graphValuesClause = "VALUES ?g { " + sparqlIriList(dataSourceLabelByGraphIri.keySet()) + "} ";
        Set<String> vocabularyTypeIris = vocabularyTypeIris();
        Set<String> namespacesSeen = new LinkedHashSet<>();

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (BindingSet bindingSet : selectRows(connection, "SELECT DISTINCT ?p WHERE { " + graphValuesClause + "GRAPH ?g { ?s ?p ?o } }")) {
                usageProfile.dataPredicateIris.add(bindingSet.getValue("p").stringValue());
            }

            List<BindingSet> typeRows = selectRows(connection, "SELECT ?type (COUNT(DISTINCT ?s) AS ?n) WHERE { " + graphValuesClause
                    + "GRAPH ?g { ?s a ?type } } GROUP BY ?type ORDER BY DESC(?n) LIMIT " + MAX_TYPE_COUNT);
            for (BindingSet typeRow : typeRows) {
                TypeUsage typeUsage = new TypeUsage();
                typeUsage.typeIri = typeRow.getValue("type").stringValue();
                typeUsage.entityCount = longValueOf(typeRow, "n");
                namespacesSeen.add(IriNames.namespaceWithSeparatorOf(typeUsage.typeIri));
                typeUsage.predicateUsages = predicateUsagesOfType(connection, graphValuesClause, dataSourceLabelByGraphIri, typeUsage.typeIri, null, vocabularyTypeIris, namespacesSeen);
                usageProfile.typeUsages.add(typeUsage);
            }
        }
        usageProfile.dataPredicateIris.forEach(predicateIri -> namespacesSeen.add(IriNames.namespaceWithSeparatorOf(predicateIri)));
        usageProfile.namespaceByPrefix = namespacePrefixes.withGeneratedPrefixesFor(namespacesSeen);
        return usageProfile;
    }

    /** Usage of every predicate (or of one, when {@code onlyPredicate} is set) on the entities of a type. */
    private List<PredicateUsage> predicateUsagesOfType(RepositoryConnection connection, String graphValuesClause, Map<String, String> dataSourceLabelByGraphIri, String typeIri,
                                              String onlyPredicateIri, Set<String> vocabularyTypeIris, Set<String> namespacesSeen) {
        String typedSubjectPattern = "?s a <" + typeIri + "> . ";
        String predicateFilter = onlyPredicateIri != null ? "VALUES ?p { <" + onlyPredicateIri + "> } " : "";
        String subjectAndGraphPattern = typedSubjectPattern + graphValuesClause + predicateFilter + "GRAPH ?g { ?s ?p ?o } " + EXCLUDED_PREDICATES_FILTER;

        Map<String, PredicateUsage> predicateUsageByPredicateIri = new LinkedHashMap<>();
        for (BindingSet bindingSet : selectRows(connection, "SELECT ?p (COUNT(DISTINCT ?s) AS ?n) WHERE { " + subjectAndGraphPattern
                + "} GROUP BY ?p ORDER BY DESC(?n) LIMIT " + MAX_PREDICATE_COUNT_PER_TYPE)) {
            PredicateUsage predicateUsage = new PredicateUsage();
            predicateUsage.predicateIri = bindingSet.getValue("p").stringValue();
            predicateUsage.subjectCount = longValueOf(bindingSet, "n");
            predicateUsageByPredicateIri.put(predicateUsage.predicateIri, predicateUsage);
            namespacesSeen.add(IriNames.namespaceWithSeparatorOf(predicateUsage.predicateIri));
        }
        if (predicateUsageByPredicateIri.isEmpty()) return List.of();

        for (BindingSet bindingSet : selectRows(connection, "SELECT DISTINCT ?p ?g WHERE { " + subjectAndGraphPattern + "}")) {
            PredicateUsage predicateUsage = predicateUsageByPredicateIri.get(bindingSet.getValue("p").stringValue());
            if (predicateUsage != null) predicateUsage.dataSourceLabels.add(dataSourceLabelByGraphIri.getOrDefault(bindingSet.getValue("g").stringValue(), "?"));
        }

        for (BindingSet bindingSet : selectRows(connection, "SELECT ?p ?k (COUNT(*) AS ?n) WHERE { " + subjectAndGraphPattern
                + "BIND(IF(isLiteral(?o), CONCAT(\"L|\", STR(DATATYPE(?o)), \"|\", LANG(?o)), \"I\") AS ?k) } GROUP BY ?p ?k ORDER BY DESC(?n)")) {
            PredicateUsage predicateUsage = predicateUsageByPredicateIri.get(bindingSet.getValue("p").stringValue());
            if (predicateUsage == null) continue;
            String valueKindKey = bindingSet.getValue("k").stringValue();
            if (valueKindKey.startsWith("L|")) {
                String[] valueKindParts = valueKindKey.split("\\|", -1);
                String datatypeIri = valueKindParts.length > 1 ? valueKindParts[1] : "";
                String languageTag = valueKindParts.length > 2 ? valueKindParts[2] : "";
                String valueKind = !languageTag.isEmpty() ? "text@" + languageTag
                        : datatypeIri.endsWith("#string") || datatypeIri.isEmpty() ? "text" : NamespacePrefixes.toCurieOrBracketedIri(datatypeIri, namespacePrefixes.standardAndConfigured());
                if (!predicateUsage.valueKinds.contains(valueKind)) predicateUsage.valueKinds.add(valueKind);
            }
        }

        for (BindingSet bindingSet : selectRows(connection, "SELECT ?p ?ot (COUNT(DISTINCT ?o) AS ?n) WHERE { " + subjectAndGraphPattern
                + "FILTER(isIRI(?o)) ?o a ?ot } GROUP BY ?p ?ot ORDER BY DESC(?n)")) {
            PredicateUsage predicateUsage = predicateUsageByPredicateIri.get(bindingSet.getValue("p").stringValue());
            if (predicateUsage == null) continue;
            String objectTypeIri = bindingSet.getValue("ot").stringValue();
            namespacesSeen.add(IriNames.namespaceWithSeparatorOf(objectTypeIri));
            String valueKind = "→ " + NamespacePrefixes.toCurieOrBracketedIri(objectTypeIri, namespacePrefixes.standardAndConfigured());
            if (!predicateUsage.valueKinds.contains(valueKind) && predicateUsage.valueKinds.stream().filter(existingKind -> existingKind.startsWith("→")).count() < 3) predicateUsage.valueKinds.add(valueKind);
        }
        for (PredicateUsage predicateUsage : predicateUsageByPredicateIri.values()) if (predicateUsage.valueKinds.isEmpty()) predicateUsage.valueKinds.add("→ entity");

        // recurring values (at least twice)
        for (BindingSet bindingSet : selectRows(connection, "SELECT ?p ?o (COUNT(*) AS ?n) WHERE { " + subjectAndGraphPattern
                + "} GROUP BY ?p ?o HAVING (COUNT(*) >= 2) ORDER BY ?p DESC(?n) LIMIT 2000")) {
            PredicateUsage predicateUsage = predicateUsageByPredicateIri.get(bindingSet.getValue("p").stringValue());
            if (predicateUsage == null || predicateUsage.recurringValues.size() >= MAX_RECURRING_VALUE_COUNT) continue;
            addRecurringValue(predicateUsage, bindingSet.getValue("o"), longValueOf(bindingSet, "n"));
        }
        // vocabulary entries, even when used once
        if (!vocabularyTypeIris.isEmpty()) {
            for (BindingSet bindingSet : selectRows(connection, "SELECT ?p ?o (COUNT(*) AS ?n) WHERE { " + subjectAndGraphPattern
                    + "FILTER(isIRI(?o)) ?o a ?vt . VALUES ?vt { " + sparqlIriList(vocabularyTypeIris) + "} } GROUP BY ?p ?o ORDER BY ?p DESC(?n) LIMIT 2000")) {
                PredicateUsage predicateUsage = predicateUsageByPredicateIri.get(bindingSet.getValue("p").stringValue());
                if (predicateUsage == null || predicateUsage.recurringValues.size() >= MAX_RECURRING_VALUE_COUNT) continue;
                String objectIri = bindingSet.getValue("o").stringValue();
                if (predicateUsage.recurringValues.stream().anyMatch(recurringValue -> recurringValue.value.equals(objectIri))) continue;
                addRecurringValue(predicateUsage, bindingSet.getValue("o"), longValueOf(bindingSet, "n"));
            }
        }
        return new ArrayList<>(predicateUsageByPredicateIri.values());
    }

    private void addRecurringValue(PredicateUsage predicateUsage, Value object, long occurrenceCount) {
        RecurringValue recurringValue = new RecurringValue();
        recurringValue.occurrenceCount = occurrenceCount;
        if (object instanceof IRI iri) {
            recurringValue.isIri = true;
            recurringValue.value = iri.stringValue();
            recurringValue.entityName = rdfEntityService.displayNameOfExistingEntity(iri);
        } else if (object instanceof Literal literal) {
            if (literal.getLabel().length() >= MAX_RECURRING_LITERAL_LENGTH) return;
            recurringValue.value = literal.getLabel();
        } else {
            return;
        }
        predicateUsage.recurringValues.add(recurringValue);
    }

    /** RiC-O vocabulary classes (rico:Type and subclasses), configured main terminologies, skos:Concept. */
    private Set<String> vocabularyTypeIris() {
        Set<String> vocabularyTypeIris = new LinkedHashSet<>(ricoDigestService.ricoTypeAndSubclassIris());
        vocabularyTypeIris.add("http://www.w3.org/2004/02/skos/core#Concept");
        ontologyService.getOntologyParametersByNamespaceKey().forEach((namespaceKey, ontologyParameters) -> {
            String namespaceWithSeparator = (namespaceKey.endsWith("#") || namespaceKey.endsWith("/")) ? namespaceKey : namespaceKey + "#";
            for (String configuredTerminology : OntologyService.configuredSectionValues(ontologyParameters.get("mainTerminologies"))) {
                vocabularyTypeIris.add(configuredTerminology.contains("://") ? configuredTerminology : namespaceWithSeparator + configuredTerminology);
            }
        });
        return vocabularyTypeIris;
    }

    // =========================
    //  Rendering
    // =========================

    public String renderForPrompt(UsageProfile usageProfile, int maxTypeCount) {
        if (usageProfile.typeUsages.isEmpty()) return "(the project has no typed entities yet)\n";
        StringBuilder renderedText = new StringBuilder();
        for (TypeUsage typeUsage : usageProfile.typeUsages.subList(0, Math.min(maxTypeCount, usageProfile.typeUsages.size()))) {
            renderedText.append(NamespacePrefixes.toCurieOrBracketedIri(typeUsage.typeIri, usageProfile.namespaceByPrefix)).append(" (").append(typeUsage.entityCount).append(")\n");
            for (PredicateUsage predicateUsage : typeUsage.predicateUsages) renderPredicateUsage(renderedText, predicateUsage, typeUsage.entityCount, usageProfile.namespaceByPrefix);
        }
        return renderedText.toString();
    }

    private void renderPredicateUsage(StringBuilder renderedText, PredicateUsage predicateUsage, long typeEntityCount, Map<String, String> namespaceByPrefix) {
        renderedText.append("  ").append(NamespacePrefixes.toCurieOrBracketedIri(predicateUsage.predicateIri, namespaceByPrefix)).append("  ").append(predicateUsage.subjectCount);
        if (typeEntityCount > 0) renderedText.append(" (").append(Math.round(100.0 * predicateUsage.subjectCount / typeEntityCount)).append("%)");
        renderedText.append("  ").append(String.join(" | ", predicateUsage.valueKinds));
        if (!predicateUsage.recurringValues.isEmpty()) {
            List<String> recurringValueTexts = new ArrayList<>();
            for (RecurringValue recurringValue : predicateUsage.recurringValues) {
                recurringValueTexts.add(recurringValue.isIri ? "\"" + (recurringValue.entityName == null ? IriNames.localNameOf(recurringValue.value) : recurringValue.entityName) + "\" <" + recurringValue.value + "> (" + recurringValue.occurrenceCount + ")"
                        : "\"" + recurringValue.value + "\" (" + recurringValue.occurrenceCount + ")");
            }
            renderedText.append(": ").append(String.join(", ", recurringValueTexts));
        }
        if (!predicateUsage.dataSourceLabels.contains("internal")) renderedText.append("   [external: ").append(String.join(", ", predicateUsage.dataSourceLabels)).append(']');
        renderedText.append('\n');
    }

    /**
     * The {@code find_usage} tool: how the data records a property, or a word. A word is turned
     * into candidate properties by predicate local names found in the data and by the RiC-O
     * digest (directly or through the range class) — never by reading another ontology.
     */
    public String findUsage(String textOrProperty, String typeFilter) {
        UsageProfile usageProfile = currentUsageProfile();
        Map<String, String> namespaceByPrefix = usageProfile.namespaceByPrefix;
        List<String> candidates = new ArrayList<>();
        String searchedText = textOrProperty == null ? "" : textOrProperty.trim();
        String expandedIri = NamespacePrefixes.expandCurie(searchedText, namespaceByPrefix);
        if (expandedIri.contains("://") || expandedIri.startsWith("urn:")) {
            candidates.add(expandedIri);
        } else {
            Set<String> searchWords = TextNormalizer.foldedContentWords(searchedText);
            for (String predicateIri : usageProfile.dataPredicateIris) {
                Set<String> localNameWords = TextNormalizer.foldedContentWords(TextNormalizer.splitLocalName(IriNames.localNameOf(predicateIri)));
                for (String searchWord : searchWords) {
                    boolean isMatch = localNameWords.stream().anyMatch(localNameWord -> localNameWord.equals(searchWord) || (searchWord.length() > 4 && TextNormalizer.levenshteinSimilarity(localNameWord, searchWord) >= 0.8));
                    if (isMatch && !candidates.contains(predicateIri)) candidates.add(predicateIri);
                }
            }
            for (String ricoPropertyIri : ricoDigestService.propertyIrisRelatedTo(searchedText, 6)) if (!candidates.contains(ricoPropertyIri)) candidates.add(ricoPropertyIri);
        }
        if (candidates.isEmpty()) return "No property found for \"" + searchedText + "\".";

        String typeIri = typeFilter == null || typeFilter.isBlank() ? null : NamespacePrefixes.expandCurie(typeFilter, namespaceByPrefix);
        Map<String, String> dataSourceLabelByGraphIri = dataSourceLabelByGraphIri();
        String graphValuesClause = "VALUES ?g { " + sparqlIriList(dataSourceLabelByGraphIri.keySet()) + "} ";
        Set<String> vocabularyTypeIris = vocabularyTypeIris();
        StringBuilder toolOutput = new StringBuilder();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            int shownPredicateCount = 0;
            for (String predicateIri : candidates) {
                if (shownPredicateCount >= 6) break;
                shownPredicateCount++;
                if (!usageProfile.dataPredicateIris.contains(predicateIri)) {
                    toolOutput.append(NamespacePrefixes.toCurieOrBracketedIri(predicateIri, namespaceByPrefix)).append(": not used in this project");
                    RicoDigestService.RicoTermEntry ricoEntry = ricoDigestService.entryOf(predicateIri);
                    if (ricoEntry != null) toolOutput.append(" (RiC-O: ").append(ricoEntry.renderedText.trim().replace("\n", " ")).append(")");
                    toolOutput.append('\n');
                    continue;
                }
                List<String> typeIris = new ArrayList<>();
                if (typeIri != null) {
                    typeIris.add(typeIri);
                } else {
                    for (BindingSet bindingSet : selectRows(connection, "SELECT ?t (COUNT(DISTINCT ?s) AS ?n) WHERE { " + graphValuesClause
                            + "GRAPH ?g { ?s <" + predicateIri + "> ?o } ?s a ?t } GROUP BY ?t ORDER BY DESC(?n) LIMIT 4")) {
                        typeIris.add(bindingSet.getValue("t").stringValue());
                    }
                }
                toolOutput.append(NamespacePrefixes.toCurieOrBracketedIri(predicateIri, namespaceByPrefix)).append(":\n");
                if (typeIris.isEmpty()) toolOutput.append("  used on untyped entities only\n");
                for (String typeIriOfUsage : typeIris) {
                    long typeEntityCount = 0;
                    for (BindingSet bindingSet : selectRows(connection, "SELECT (COUNT(DISTINCT ?s) AS ?n) WHERE { ?s a <" + typeIriOfUsage + "> }")) typeEntityCount = longValueOf(bindingSet, "n");
                    List<PredicateUsage> predicateUsages = predicateUsagesOfType(connection, graphValuesClause, dataSourceLabelByGraphIri, typeIriOfUsage, predicateIri, vocabularyTypeIris, new HashSet<>());
                    if (predicateUsages.isEmpty()) {
                        toolOutput.append("  on ").append(NamespacePrefixes.toCurieOrBracketedIri(typeIriOfUsage, namespaceByPrefix)).append(": not used\n");
                        continue;
                    }
                    toolOutput.append("  on ").append(NamespacePrefixes.toCurieOrBracketedIri(typeIriOfUsage, namespaceByPrefix)).append(" (").append(typeEntityCount).append("):");
                    StringBuilder renderedLine = new StringBuilder();
                    renderPredicateUsage(renderedLine, predicateUsages.get(0), typeEntityCount, namespaceByPrefix);
                    toolOutput.append(renderedLine.substring(renderedLine.indexOf(" ", 2)));
                }
            }
        }
        return toolOutput.toString();
    }
}
