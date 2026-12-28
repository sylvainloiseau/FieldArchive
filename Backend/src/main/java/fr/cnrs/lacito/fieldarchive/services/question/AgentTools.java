package fr.cnrs.lacito.fieldarchive.services.question;

import fr.cnrs.lacito.fieldarchive.dtos.ValueKind;

import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.SparqlService;
import fr.cnrs.lacito.fieldarchive.services.question.agent.LlmAgent.ToolSpec;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.query.parser.ParsedTupleQuery;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Component;

import java.io.InputStream;
import java.util.*;
import java.util.regex.Pattern;

/**
 * The read-only tools of the natural-language agents. Definitions (names, descriptions,
 * parameter schemas) are in {@code nlquery/tools.json}, shared by every provider.
 */
@Component
public class AgentTools {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();
    private static final Pattern LIMIT_CLAUSE_PATTERN = Pattern.compile("(?i)\\blimit\\s+\\d+");

    private final RdfEntityService rdfEntityService;
    private final SparqlService sparqlService;
    private final RicoDigestService ricoDigestService;
    private final UsageProfileService usageProfileService;
    private final QuestionHistoryService questionHistoryService;

    private final List<ToolSpec> toolSpecs = new ArrayList<>();
    private final Map<String, JsonNode> parametersSchemaByToolName = new HashMap<>();
    private final JsonNode outputSchema;

    public AgentTools(RdfEntityService rdfEntityService, SparqlService sparqlService, RicoDigestService ricoDigestService,
                        UsageProfileService usageProfileService, QuestionHistoryService questionHistoryService) {
        this.rdfEntityService = rdfEntityService;
        this.sparqlService = sparqlService;
        this.ricoDigestService = ricoDigestService;
        this.usageProfileService = usageProfileService;
        this.questionHistoryService = questionHistoryService;
        try (InputStream toolsStream = new ClassPathResource("nlquery/tools.json").getInputStream();
             InputStream outputSchemaStream = new ClassPathResource("nlquery/output-schema.json").getInputStream()) {
            for (JsonNode toolDefinition : JSON_MAPPER.readTree(toolsStream)) {
                ToolSpec toolSpec = new ToolSpec(toolDefinition.get("name").asText(), toolDefinition.get("description").asText(), toolDefinition.get("parameters"));
                toolSpecs.add(toolSpec);
                parametersSchemaByToolName.put(toolSpec.toolName(), toolSpec.parametersSchema());
            }
            outputSchema = JSON_MAPPER.readTree(outputSchemaStream);
        } catch (Exception e) {
            throw new IllegalStateException("Cannot read nlquery/tools.json or output-schema.json", e);
        }
    }

    public List<ToolSpec> toolSpecs() { return toolSpecs; }

    public JsonNode outputSchema() { return outputSchema; }

    /** Result of one tool call: the text for the model, a one-line trace for the user. */
    public record ToolCallOutcome(String contentForAgent, boolean isError, String traceForUser) {}

    public ToolCallOutcome runTool(String toolName, String argumentsJson, int maxCharacters, Map<String, String> namespaceByPrefix) {
        JsonNode parametersSchema = parametersSchemaByToolName.get(toolName);
        if (parametersSchema == null) return new ToolCallOutcome("Unknown tool: " + toolName, true, toolName + " → unknown tool");
        JsonNode arguments;
        try {
            arguments = JSON_MAPPER.readTree(argumentsJson == null || argumentsJson.isBlank() ? "{}" : argumentsJson);
        } catch (Exception e) {
            return new ToolCallOutcome("Invalid JSON arguments: " + e.getMessage(), true, toolName + " → invalid arguments");
        }
        List<String> argumentProblems = JsonSchemaSubsetValidator.validate(arguments, parametersSchema);
        if (!argumentProblems.isEmpty()) {
            return new ToolCallOutcome("Invalid arguments: " + String.join("; ", argumentProblems), true, toolName + " → invalid arguments");
        }
        try {
            return switch (toolName) {
                case "search_entities" -> searchEntities(arguments.get("text").asText(), arguments.get("type").asText(), maxCharacters, namespaceByPrefix);
                case "describe_entity" -> describeEntity(arguments.get("iri").asText(), maxCharacters, namespaceByPrefix);
                case "run_select" -> runSelect(arguments.get("query").asText(), maxCharacters);
                case "search_ontology" -> searchOntology(arguments.get("text").asText(), maxCharacters);
                case "find_usage" -> findUsage(arguments.get("text_or_property").asText(), arguments.get("type").asText(), maxCharacters);
                case "search_history" -> searchHistory(arguments.get("text").asText(), maxCharacters);
                default -> new ToolCallOutcome("Unknown tool: " + toolName, true, toolName + " → unknown tool");
            };
        } catch (BadRequestException e) {
            return new ToolCallOutcome(e.getMessage(), true, toolName + " → error: " + e.getMessage());
        } catch (RuntimeException e) {
            return new ToolCallOutcome("Tool failed: " + e.getMessage(), true, toolName + " → error");
        }
    }

    private static String truncateToMaxCharacters(String text, int maxCharacters) {
        return text.length() <= maxCharacters ? text : text.substring(0, maxCharacters) + "\n… (truncated)";
    }

    private static String quoteShortened(String text) {
        return "\"" + (text.length() > 60 ? text.substring(0, 60) + "…" : text) + "\"";
    }

    private ToolCallOutcome searchEntities(String text, String typeIriOrCurie, int maxCharacters, Map<String, String> namespaceByPrefix) {
        String typeIri = typeIriOrCurie == null || typeIriOrCurie.isBlank() ? null : NamespacePrefixes.expandCurie(typeIriOrCurie, namespaceByPrefix);
        List<CandidateEntityDto> candidateEntities = rdfEntityService.searchEntitiesByName(text, typeIri, 20);
        StringBuilder toolOutput = new StringBuilder();
        if (candidateEntities.isEmpty()) toolOutput.append("No entity matches ").append(quoteShortened(text)).append('.');
        for (CandidateEntityDto candidateEntity : candidateEntities) {
            List<String> typeCuries = new ArrayList<>();
            for (String candidateTypeIri : candidateEntity.typeIris) typeCuries.add(NamespacePrefixes.toCurieOrBracketedIri(candidateTypeIri, namespaceByPrefix));
            toolOutput.append('<').append(candidateEntity.iri).append(">  \"").append(candidateEntity.displayName).append("\"  types: ").append(String.join(", ", typeCuries))
                    .append("  source: ").append(candidateEntity.dataSourceKind == DataSourceKind.INTERNAL ? "internal (editable)"
                            : "external" + (candidateEntity.dataSourceShortName != null ? " (" + candidateEntity.dataSourceShortName + ", read-only)" : " (read-only)"))
                    .append("  score: ").append(candidateEntity.nameMatchScore).append('\n');
        }
        String trace = "search_entities(" + quoteShortened(text) + (typeIri != null ? ", " + NamespacePrefixes.toCurieOrBracketedIri(typeIri, namespaceByPrefix) : "") + ") → "
                + candidateEntities.size() + (candidateEntities.size() == 1 ? " match" : " matches");
        return new ToolCallOutcome(truncateToMaxCharacters(toolOutput.toString(), maxCharacters), false, trace);
    }

    private ToolCallOutcome describeEntity(String iri, int maxCharacters, Map<String, String> namespaceByPrefix) {
        EntityDto entity;
        try {
            entity = rdfEntityService.getEntity(SimpleValueFactory.getInstance().createIRI(NamespacePrefixes.expandCurie(iri, namespaceByPrefix)));
        } catch (RuntimeException failure) {
            return new ToolCallOutcome("No entity <" + iri + ">.", true, "describe_entity(<" + iri + ">) → not found");
        }
        StringBuilder toolOutput = new StringBuilder("<").append(entity.iri).append(">  (").append(entity.dataSourceKind).append(")\n");
        for (EntityTypeDto entityType : entity.types) {
            toolOutput.append("  rdf:type ").append(NamespacePrefixes.toCurieOrBracketedIri(entityType.iri, namespaceByPrefix)).append("  [").append(entityType.dataSourceShortName).append("]\n");
        }
        for (EntityPropertyDto property : entity.properties) {
            for (EntityPropertyValueDto propertyValue : property.values) {
                String renderedValue = propertyValue.valueKind == ValueKind.IRI
                        ? "<" + propertyValue.value + ">" + (propertyValue.linkedEntityName != null && !propertyValue.linkedEntityName.isBlank() ? " (\"" + propertyValue.linkedEntityName + "\")" : "")
                        : "\"" + (propertyValue.value.length() > 200 ? propertyValue.value.substring(0, 200) + "…" : propertyValue.value) + "\""
                          + (propertyValue.languageTag != null ? "@" + propertyValue.languageTag : propertyValue.datatype != null && !propertyValue.datatype.endsWith("#string") ? "^^" + NamespacePrefixes.toCurieOrBracketedIri(propertyValue.datatype, namespaceByPrefix) : "");
                toolOutput.append("  ").append(NamespacePrefixes.toCurieOrBracketedIri(property.predicateIri, namespaceByPrefix)).append(' ').append(renderedValue)
                        .append("  [").append(propertyValue.dataSourceShortName).append("]\n");
            }
        }
        String name = rdfEntityService.displayNameOfExistingEntity(SimpleValueFactory.getInstance().createIRI(entity.iri));
        return new ToolCallOutcome(truncateToMaxCharacters(toolOutput.toString(), maxCharacters), false, "describe_entity(" + (name != null ? quoteShortened(name) : "<" + entity.iri + ">") + ")");
    }

    private ToolCallOutcome runSelect(String selectQuery, int maxCharacters) {
        if (!(SparqlService.parseSparqlOperation(selectQuery) instanceof ParsedTupleQuery)) {
            return new ToolCallOutcome("run_select only runs SELECT queries.", true, "run_select → rejected (not a SELECT)");
        }
        String selectWithLimit = LIMIT_CLAUSE_PATTERN.matcher(selectQuery).find() ? selectQuery : selectQuery + "\nLIMIT 50";
        List<Map<String, String>> resultRows = sparqlService.runSparqlSelectForAgent(selectWithLimit, 10);
        StringBuilder toolOutput = new StringBuilder();
        if (resultRows.isEmpty()) toolOutput.append("No results.");
        else toolOutput.append(String.join("\t", resultRows.get(0).keySet())).append('\n');
        for (Map<String, String> resultRow : resultRows.subList(0, Math.min(50, resultRows.size()))) {
            List<String> cells = new ArrayList<>();
            for (String cell : resultRow.values()) cells.add(cell == null ? "" : cell.length() > 150 ? cell.substring(0, 150) + "…" : cell);
            toolOutput.append(String.join("\t", cells)).append('\n');
        }
        return new ToolCallOutcome(truncateToMaxCharacters(toolOutput.toString(), maxCharacters), false, "run_select → " + resultRows.size() + (resultRows.size() == 1 ? " row" : " rows"));
    }

    private ToolCallOutcome searchOntology(String text, int maxCharacters) {
        List<RicoDigestService.RicoTermEntry> ricoTermEntries = ricoDigestService.searchEntries(text, 15);
        StringBuilder toolOutput = new StringBuilder();
        if (ricoTermEntries.isEmpty()) toolOutput.append("Nothing in RiC-O matches ").append(quoteShortened(text)).append('.');
        for (RicoDigestService.RicoTermEntry ricoTermEntry : ricoTermEntries) toolOutput.append(ricoTermEntry.renderedText);
        String firstCurie = ricoTermEntries.isEmpty() ? "" : " (" + ricoTermEntries.get(0).curie + (ricoTermEntries.size() > 1 ? ", …" : "") + ")";
        return new ToolCallOutcome(truncateToMaxCharacters(toolOutput.toString(), maxCharacters), false,
                "search_ontology(" + quoteShortened(text) + ") → " + ricoTermEntries.size() + " RiC-O terms" + firstCurie);
    }

    private ToolCallOutcome findUsage(String textOrProperty, String typeIriOrCurie, int maxCharacters) {
        String toolOutput = usageProfileService.findUsage(textOrProperty, typeIriOrCurie);
        return new ToolCallOutcome(truncateToMaxCharacters(toolOutput, maxCharacters), false, "find_usage(" + quoteShortened(textOrProperty) + ")");
    }

    private ToolCallOutcome searchHistory(String text, int maxCharacters) {
        List<QuestionHistoryEntryDto> historyEntries = questionHistoryService.searchEntries(text, 10);
        String toolOutput = historyEntries.isEmpty() ? "No history entry matches " + quoteShortened(text) + "." : questionHistoryService.renderForPrompt(historyEntries);
        return new ToolCallOutcome(truncateToMaxCharacters(toolOutput, maxCharacters), false, "search_history(" + quoteShortened(text) + ") → " + historyEntries.size() + " entries");
    }
}
