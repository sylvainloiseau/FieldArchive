package fr.cnrs.lacito.fieldarchive.services.question;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceDto;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionClarificationDto;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionHistoryEntryDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.EntityPropertyValueDto;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.ProjectService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.question.agent.LlmAgent.ContextBudget;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.query.BindingSet;
import org.eclipse.rdf4j.query.QueryLanguage;
import org.eclipse.rdf4j.query.TupleQuery;
import org.eclipse.rdf4j.query.TupleQueryResult;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.util.*;

/**
 * Builds the three parts of an agent's input, in a fixed order so the stable parts can be
 * prompt-cached: {@code staticSystem} (instructions + RiC-O digest, identical for every project
 * and question), {@code projectSystem} (prefixes, configuration, usage profile, samples, graph
 * layout; changes only with the data) and the user message (history examples, decisions,
 * question). The local model gets a compact form (no digest, smaller profile, fewer examples).
 */
@Component
public class AgentPromptBuilder {

    private static final Logger LOGGER = LoggerFactory.getLogger(AgentPromptBuilder.class);

    private final RicoDigestService ricoDigestService;
    private final UsageProfileService usageProfileService;
    private final QuestionHistoryService questionHistoryService;
    private final OntologyService ontologyService;
    private final DataSourceService dataSourceService;
    private final ProjectService projectService;
    private final RdfEntityService rdfEntityService;
    /** The number of main types shown with their fullest entity in the prompt (0: no real record is sent). */
    private final int sampleEntityTypeCount;

    public AgentPromptBuilder(RicoDigestService ricoDigestService, UsageProfileService usageProfileService, QuestionHistoryService questionHistoryService,
                           OntologyService ontologyService, DataSourceService dataSourceService, ProjectService projectService,
                           RdfEntityService rdfEntityService,
                           @Value("${fieldarchive.nlquery.sample-entity-types:-1}") int sampleEntityTypesProperty,
                           @Value("${fieldarchive.nlquery.sample-entities:1}") int formerSampleEntitiesProperty) {
        this.ricoDigestService = ricoDigestService;
        this.usageProfileService = usageProfileService;
        this.questionHistoryService = questionHistoryService;
        this.ontologyService = ontologyService;
        this.dataSourceService = dataSourceService;
        this.projectService = projectService;
        this.rdfEntityService = rdfEntityService;
        // the former property was a switch: 0 = none, anything else = 5 types
        this.sampleEntityTypeCount = sampleEntityTypesProperty >= 0 ? sampleEntityTypesProperty : (formerSampleEntitiesProperty > 0 ? 5 : 0);
    }

    public record AgentPrompt(String staticSystemPart, String projectSystemPart, String userMessage,
                              Map<String, String> namespaceByPrefix, List<QuestionHistoryEntryDto> historyExamples) {}

    public AgentPrompt buildPrompt(String question, List<QuestionClarificationDto> clarifications, ContextBudget contextBudget) {
        UsageProfileService.UsageProfile usageProfile = usageProfileService.currentUsageProfile();
        boolean isFullContext = contextBudget == ContextBudget.FULL;
        List<QuestionHistoryEntryDto> historyExamples = questionHistoryService.selectExampleEntries(question, isFullContext ? 8 : 3);
        return new AgentPrompt(buildStaticSystemPart(isFullContext), buildProjectSystemPart(usageProfile, isFullContext), buildUserMessage(question, clarifications, historyExamples),
                usageProfile.namespaceByPrefix, historyExamples);
    }

    // =========================
    //  Static part
    // =========================

    private String buildStaticSystemPart(boolean isFullContext) {
        List<String> namePredicateCuries = new ArrayList<>();
        for (String namePredicate : RdfEntityService.NAME_PREDICATES) namePredicateCuries.add(NamespacePrefixes.toCurieOrBracketedIri(namePredicate, RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX));

        StringBuilder staticSystemPart = new StringBuilder();
        staticSystemPart.append("""
                You translate questions and instructions about a linguistic fieldwork archive into SPARQL for an RDF4J triplestore. \
                The archive is described mainly with RiC-O (Records in Contexts). You work inside FieldArchive, a desktop application: \
                the user sees your query and your explanation, and nothing runs until they confirm.

                # What to answer
                Your final answer is a JSON object following the given schema:
                - queryType SELECT for questions (reading), UPDATE for changes (create, modify, delete), CLARIFY when the user must decide something first.
                - sparql: the complete query with its PREFIX declarations (empty for CLARIFY).
                - explanation: one to three sentences for the user, in the language of the question: what the query does, and what it is based on. For CLARIFY, the question to ask.
                - newEntities, targetEntityIri, clarifyKind, candidateIris, encodingOptions: as described in the schema; empty when they don't apply.

                # Rules for queries
                - SELECT reads all graphs (the default graph is the union of all graphs). Add LIMIT 200 unless the user asks for everything or a count. \
                Return readable columns: for entities, also their name with OPTIONAL.
                - In an UPDATE, the INSERT and DELETE templates must use GRAPH <internal graph> { … } explicitly. Never use WITH (it would also hide the \
                external graphs from the WHERE clause). The WHERE clause may read any graph.
                - Use DELETE { … } INSERT { … } WHERE { … } for edits, INSERT DATA for pure creations.
                - To delete an entity, remove its triples and the triples that point to it, in the internal graph only (as the application's own delete does).
                - Never write dcterms:created or dcterms:modified: the application maintains them.
                - New entities: never invent IRIs. Use the placeholders <urn:fieldarchive:new:1>, <urn:fieldarchive:new:2>, … and list each one in newEntities \
                with its class and name; the application replaces them with real IRIs. Give every new entity an rdf:type and a rico:name.
                - Existing entities: use only IRIs you have seen in a tool result or a history example. For an UPDATE, find the entity with search_entities \
                and write its IRI; never select it with a FILTER on its name.
                - Do not put comments (#) in the query.

                # Names
                An entity's name is its rico:name literal (the application sets one on every entity it creates), not a rico:hasOrHadName → rico:Name node. \
                To read a name, use the first present of: """).append(String.join(", ", namePredicateCuries)).append("""
                . This rule is fixed: it is not subject to the precedence rule below.

                # How to use the tools
                When the request refers to specific existing entities by name or description, look them up with search_entities before writing any query, \
                and write UPDATEs against the IRIs you found. Use describe_entity to see which properties an entity actually uses and where each value comes \
                from. If no candidate, or several plausible candidates, are found, answer CLARIFY with clarifyKind ENTITY and the candidate IRIs (none if \
                nothing was found, explaining it). A value whose source is external is read-only: to change it, add an internal value and say so in the \
                explanation.

                # How to choose an encoding
                To record a piece of information (a gender, a language, a role, a date…), decide which property and which kind of value to use in this order:
                1. a history example marked "corrected by the user" or "decided by the user";
                2. how this project's data already records it: the usage profile, or find_usage. If existing values fit, reuse them: link to the existing \
                vocabulary entity, or use the existing literal form, matching across languages ('masculine' = 'masculin' = 'male'), rather than adding a new variant;
                3. the main properties and main terminologies of the configuration;
                4. the RiC-O definitions (search_ontology when needed), for entities that have a RiC-O type.
                Only RiC-O is described to you. Properties of other ontologies may be used only as the project data already uses them: never introduce a \
                property from another ontology that the usage profile or find_usage does not show. Do not add a type from another ontology to an entity just \
                to be able to use one of its properties.
                If after these steps two or more encodings remain plausible, or none is found, answer CLARIFY with clarifyKind ENCODING, giving each option \
                with its basis ("project data", "configuration" or "RiC-O"), an example triple, and a one-sentence statement of the decision.
                If the chosen encoding points to a vocabulary entity that does not exist yet (for example no rico:DemographicGroup named 'masculine'), \
                create it in the same UPDATE with a placeholder IRI, its type and a rico:name, and say so in the explanation.

                # History examples
                Examples from this project's history show a question and the query that was actually run for it. Reuse their encodings: which class, \
                property and graph pattern express which wording. Do not reuse their IRIs unless the same entity is clearly meant, and even then confirm it \
                with search_entities. An example marked "corrected by the user" or "decided by the user" overrides any conflicting example or schema guess. \
                When two examples disagree, prefer the newer one.

                # Decisions already made
                Statements under "Decided by the user" in the message are the user's answers to your earlier questions: follow them and do not ask again.
                """);
        if (isFullContext) {
            staticSystemPart.append("\n# RiC-O\n").append(ricoDigestService.digestText());
        } else {
            staticSystemPart.append("\n# RiC-O\nThe RiC-O ontology is not listed here: use search_ontology to find its classes and properties.\n");
        }
        return staticSystemPart.toString();
    }

    // =========================
    //  Project part
    // =========================

    private String buildProjectSystemPart(UsageProfileService.UsageProfile usageProfile, boolean isFullContext) {
        String projectName = ProjectContext.getOpenProjectName();
        StringBuilder projectSystemPart = new StringBuilder("# This project\n");
        projectSystemPart.append("Project: ").append(projectName).append('\n');

        String internalGraphIri = dataSourceService.internalDataSourceGraphIri().stringValue();
        projectSystemPart.append("\n## Graphs\n");
        projectSystemPart.append("- internal graph (the only one you may write to): <").append(internalGraphIri).append(">\n");
        for (DataSourceDto dataSource : dataSourceService.listDataSources()) {
            if (dataSource.graphIri == null || dataSource.graphIri.equals(internalGraphIri)) continue;
            projectSystemPart.append("- external data source \"").append(dataSource.shortName).append("\" (read-only): <").append(dataSource.graphIri).append(">\n");
        }
        projectSystemPart.append("- data matching (read-only): <").append(NamedGraphs.SAME_AS_GRAPH_IRI)
                .append("> holds owl:sameAs links between IRIs of different sources that denote the same entity;"
                        + " use it to merge information across sources, never write to it\n");
        projectSystemPart.append("- never touch: <").append(NamedGraphs.METADATA_GRAPH_IRI).append(">, <")
                .append(projectService.projectPropertyGraphCtx(projectName, SimpleValueFactory.getInstance()).stringValue())
                .append("> (application metadata) and <").append(NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI).append("> (the RiC-O ontology itself)\n");

        projectSystemPart.append("\n## Prefixes\n").append(NamespacePrefixes.sparqlPrefixDeclarations(usageProfile.namespaceByPrefix));

        projectSystemPart.append("\n## Configuration\n").append(configurationSection(usageProfile.namespaceByPrefix));

        projectSystemPart.append("\n## Usage profile (how this project's data records things; counts are numbers of entities)\n");
        projectSystemPart.append(usageProfileService.renderForPrompt(usageProfile, isFullContext ? 30 : 10));

        if (isFullContext && sampleEntityTypeCount > 0) {
            String sampleEntitiesText = sampleEntitiesSection(usageProfile);
            if (!sampleEntitiesText.isEmpty()) projectSystemPart.append("\n## Sample entities (the fullest entity of some main types)\n").append(sampleEntitiesText);
        }
        return projectSystemPart.toString();
    }

    @SuppressWarnings("unchecked")
    private String configurationSection(Map<String, String> namespaceByPrefix) {
        StringBuilder configurationText = new StringBuilder();
        ontologyService.getOntologyParametersByNamespaceKey().forEach((namespaceKey, ontologyParameters) -> {
            String namespaceWithSeparator = (namespaceKey.endsWith("#") || namespaceKey.endsWith("/")) ? namespaceKey : namespaceKey + "#";
            boolean isRico = namespaceWithSeparator.equals(RdfNamespaces.RICO_NAMESPACE);
            List<String> mainTypes = configuredSectionCuries(ontologyParameters.get("mainTypes"), namespaceWithSeparator, isRico, namespaceByPrefix);
            List<String> mainTerminologies = configuredSectionCuries(ontologyParameters.get("mainTerminologies"), namespaceWithSeparator, isRico, namespaceByPrefix);
            List<String> mainPropertyLines = new ArrayList<>();
            if (ontologyParameters.get("mainProperties") instanceof Map<?, ?> mainPropertiesByType) {
                for (Map.Entry<?, ?> typeAndProperties : mainPropertiesByType.entrySet()) {
                    List<String> mainPropertyCuries = configuredSectionCuries(typeAndProperties.getValue(), namespaceWithSeparator, isRico, namespaceByPrefix);
                    if (!mainPropertyCuries.isEmpty()) mainPropertyLines.add(typeAndProperties.getKey() + ": " + String.join(", ", mainPropertyCuries));
                }
            }
            if (mainTypes.isEmpty() && mainTerminologies.isEmpty() && mainPropertyLines.isEmpty()) return;
            configurationText.append(ontologyParameters.getOrDefault("name", namespaceKey)).append(":\n");
            if (!mainTypes.isEmpty()) configurationText.append("  main types: ").append(String.join(", ", mainTypes)).append('\n');
            if (!mainTerminologies.isEmpty()) configurationText.append("  main terminologies (controlled vocabularies of reusable entities): ")
                    .append(String.join(", ", mainTerminologies)).append('\n');
            if (!mainPropertyLines.isEmpty()) configurationText.append("  main properties by type: ").append(String.join("; ", mainPropertyLines)).append('\n');
        });
        return configurationText.isEmpty() ? "(none)\n" : configurationText.toString();
    }

    /** Values of a configuration list, expanded with the ontology's namespace; RiC-O entries that don't exist are left out. */
    private List<String> configuredSectionCuries(Object configuredValuesNode, String namespaceWithSeparator, boolean isRico, Map<String, String> namespaceByPrefix) {
        List<String> configuredValues = OntologyService.configuredSectionValues(configuredValuesNode);
        List<String> curies = new ArrayList<>();
        for (Object configuredValue : configuredValues) {
            String configuredText = String.valueOf(configuredValue);
            String iri = configuredText.contains("://") ? configuredText : namespaceWithSeparator + configuredText;
            if (isRico && iri.startsWith(RdfNamespaces.RICO_NAMESPACE) && ricoDigestService.entryOf(iri) == null) {
                LOGGER.warn("configuration.json entry {} is not a RiC-O term; left out of the agent's prompt", configuredText);
                continue;
            }
            curies.add(NamespacePrefixes.toCurieOrBracketedIri(iri, namespaceByPrefix));
        }
        return curies;
    }

    @SuppressWarnings("unchecked")
    private String sampleEntitiesSection(UsageProfileService.UsageProfile usageProfile) {
        Set<String> mainTypes = new LinkedHashSet<>();
        ontologyService.getOntologyParametersByNamespaceKey().forEach((namespaceKey, ontologyParameters) -> {
            String namespaceWithSeparator = (namespaceKey.endsWith("#") || namespaceKey.endsWith("/")) ? namespaceKey : namespaceKey + "#";
            for (String configuredMainType : OntologyService.configuredSectionValues(ontologyParameters.get("mainTypes"))) {
                mainTypes.add(configuredMainType.contains("://") ? configuredMainType : namespaceWithSeparator + configuredMainType);
            }
        });
        StringBuilder samplesText = new StringBuilder();
        int shownTypeCount = 0;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (UsageProfileService.TypeUsage typeUsage : usageProfile.typeUsages) {
                if (shownTypeCount >= sampleEntityTypeCount) break;
                if (!mainTypes.contains(typeUsage.typeIri)) continue;
                String fullestEntityIri = null;
                TupleQuery query = connection.prepareTupleQuery(QueryLanguage.SPARQL,
                        "SELECT ?s (COUNT(*) AS ?n) WHERE { ?s a <" + typeUsage.typeIri + "> . ?s ?p ?o } GROUP BY ?s ORDER BY DESC(?n) LIMIT 1");
                query.setMaxExecutionTime(10);
                try (TupleQueryResult queryResult = query.evaluate()) {
                    if (queryResult.hasNext()) {
                        BindingSet bindingSet = queryResult.next();
                        fullestEntityIri = bindingSet.getValue("s").stringValue();
                    }
                }
                if (fullestEntityIri == null) continue;
                EntityDto fullestEntity = rdfEntityService.getEntity(SimpleValueFactory.getInstance().createIRI(fullestEntityIri));
                samplesText.append(NamespacePrefixes.toCurieOrBracketedIri(typeUsage.typeIri, usageProfile.namespaceByPrefix)).append(" example <").append(fullestEntity.iri).append(">:\n");
                int shownValueCount = 0;
                for (EntityPropertyDto property : fullestEntity.properties) {
                    for (EntityPropertyValueDto propertyValue : property.values) {
                        if (shownValueCount++ >= 25) break;
                        String renderedValue = propertyValue.valueKind == ValueKind.IRI ? "<" + propertyValue.value + ">" + (propertyValue.linkedEntityName != null && !propertyValue.linkedEntityName.isBlank() ? " (\"" + propertyValue.linkedEntityName + "\")" : "")
                                : "\"" + (propertyValue.value.length() > 120 ? propertyValue.value.substring(0, 120) + "…" : propertyValue.value) + "\"";
                        samplesText.append("  ").append(NamespacePrefixes.toCurieOrBracketedIri(property.predicateIri, usageProfile.namespaceByPrefix)).append(' ').append(renderedValue).append('\n');
                    }
                }
                shownTypeCount++;
            }
        } catch (RuntimeException e) {
            return "";
        }
        return samplesText.toString();
    }

    // =========================
    //  User message
    // =========================

    private String buildUserMessage(String question, List<QuestionClarificationDto> clarifications, List<QuestionHistoryEntryDto> historyExamples) {
        StringBuilder userMessage = new StringBuilder();
        if (!historyExamples.isEmpty()) {
            userMessage.append("# Examples from this project's history\n").append(questionHistoryService.renderForPrompt(historyExamples));
        }
        if (clarifications != null && !clarifications.isEmpty()) {
            userMessage.append("# Decided by the user\n");
            for (QuestionClarificationDto clarification : clarifications) {
                userMessage.append("- ").append(clarification.statement != null && !clarification.statement.isBlank() ? clarification.statement
                        : "the entity meant is <" + clarification.entityIri + ">").append('\n');
            }
            userMessage.append('\n');
        }
        userMessage.append("# Question\n").append(question.trim()).append('\n');
        return userMessage.toString();
    }
}
