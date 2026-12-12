package fr.cnrs.lacito.fieldarchive.services.question;

import org.slf4j.LoggerFactory;
import org.slf4j.Logger;
import fr.cnrs.lacito.fieldarchive.utils.BackedUpProjectFile;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlOperation;
import fr.cnrs.lacito.fieldarchive.dtos.ClarificationKind;
import com.fasterxml.jackson.annotation.JsonAlias;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionClarificationDto;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionContextDto;
import fr.cnrs.lacito.fieldarchive.dtos.MentionedEntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.QuestionHistoryEntryDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The per-project history of natural-language questions and the SPARQL actually run for them,
 * in {@code <project dir>/natural_language_query_history.json}. Past entries are given to the
 * agents as worked examples, so they reuse the RDF encodings the project has settled on.
 */
@Service
public class QuestionHistoryService implements BackedUpProjectFile {

    private static final Logger LOGGER = LoggerFactory.getLogger(QuestionHistoryService.class);

    public static final String FILE_NAME = "natural_language_query_history.json";

    private static final Pattern BRACKETED_IRI_PATTERN = Pattern.compile("<([^<>\\s]+)>");
    private static final List<String> VOCABULARY_NAMESPACES = List.of(
            RdfNamespaces.RICO_NAMESPACE, "http://www.w3.org/", "http://purl.org/", "http://xmlns.com/",
            "https://w3id.org/", "http://id.loc.gov/", "urn:datasource:", QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX, RdfNamespaces.APP_NAMESPACE);

    private final RdfEntityService rdfEntityService;
    private final ProjectJsonFile<QuestionHistoryFile> historyJsonFile;

    public QuestionHistoryService(ApplicationConfigurationDirectory applicationConfigurationDirectory, RdfEntityService rdfEntityService) {
        this.rdfEntityService = rdfEntityService;
        this.historyJsonFile = new ProjectJsonFile<>(applicationConfigurationDirectory, FILE_NAME, QuestionHistoryFile.class, QuestionHistoryFile::new);
    }

    // =========================
    //  Backups
    // =========================

    @Override
    public String fileName() {
        return FILE_NAME;
    }

    @Override
    public byte[] rawBytesOrNull(String projectName) throws java.io.IOException {
        return historyJsonFile.rawBytesOrNull(projectName);
    }

    @Override
    public void restoreFromBackup(String projectName, byte[] fileBytes) throws java.io.IOException {
        historyJsonFile.restoreFromBackup(projectName, fileBytes);
    }

    /** The on-disk shape of the file. */
    public static class QuestionHistoryFile {
        @JsonAlias("version")
        public int formatVersion = 1;
        public List<QuestionHistoryEntryDto> entries = new ArrayList<>();
    }

    // =========================
    //  File access
    // =========================

    private String requireOpenProjectName() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("Aucun projet ouvert.");
        return ProjectContext.getOpenProjectName();
    }

    private QuestionHistoryFile readHistory(String projectName) {
        QuestionHistoryFile history = historyJsonFile.read(projectName);
        if (history.entries == null) history.entries = new ArrayList<>();
        return history;
    }

    private void writeHistory(String projectName, QuestionHistoryFile history) {
        historyJsonFile.write(projectName, history);
    }

    // =========================
    //  Entries
    // =========================

    public List<QuestionHistoryEntryDto> listEntriesMostRecentFirst() {
        List<QuestionHistoryEntryDto> entries = new ArrayList<>(readHistory(requireOpenProjectName()).entries);
        entries.sort(Comparator.comparing((QuestionHistoryEntryDto e) -> e.lastUsedAt == null ? "" : e.lastUsedAt).reversed());
        return entries;
    }

    public synchronized void deleteEntry(String historyEntryId) {
        String projectName = requireOpenProjectName();
        QuestionHistoryFile history = readHistory(projectName);
        if (!history.entries.removeIf(entry -> Objects.equals(entry.id, historyEntryId))) {
            throw new NotFoundException("History entry not found: " + historyEntryId);
        }
        writeHistory(projectName, history);
    }

    public void recordQuestionRun(QuestionContextDto questionContext, String executedSparql, SparqlOperation sparqlOperation, Integer resultCount) {
        recordQuestionRun(questionContext, executedSparql, sparqlOperation, resultCount, null);
    }

    /**
     * Called after a query coming from a question ran successfully. Never throws.
     *
     * @param entitiesBefore entity labels read before an update ran (null: read them now)
     */
    public synchronized void recordQuestionRun(QuestionContextDto questionContext, String executedSparql, SparqlOperation sparqlOperation, Integer resultCount,
                                    List<MentionedEntityDto> mentionedEntitiesBeforeUpdate) {
        try {
            if (questionContext == null || questionContext.question == null || questionContext.question.isBlank()) return;
            String projectName = requireOpenProjectName();
            QuestionHistoryFile history = readHistory(projectName);

            String normalizedQuestion = String.join(" ", TextNormalizer.foldedTokens(questionContext.question));
            String normalizedExecutedSparql = collapseWhitespace(executedSparql);
            for (QuestionHistoryEntryDto entry : history.entries) {
                if (normalizedQuestion.equals(String.join(" ", TextNormalizer.foldedTokens(entry.question)))
                        && normalizedExecutedSparql.equals(collapseWhitespace(entry.executedSparql))) {
                    entry.useCount++;
                    entry.lastUsedAt = Instant.now().toString();
                    entry.resultCount = resultCount;
                    writeHistory(projectName, history);
                    return;
                }
            }

            QuestionHistoryEntryDto entry = new QuestionHistoryEntryDto();
            entry.id = UUID.randomUUID().toString();
            entry.lastUsedAt = Instant.now().toString();
            entry.question = questionContext.question.trim();
            entry.clarifications = questionContext.clarifications != null ? questionContext.clarifications : new ArrayList<>();
            entry.sparqlOperation = sparqlOperation;
            entry.executedSparql = executedSparql;
            boolean wasEdited = questionContext.generatedSparql != null && !collapseWhitespace(questionContext.generatedSparql).equals(normalizedExecutedSparql);
            entry.wasEditedBeforeRun = wasEdited;
            entry.generatedSparql = wasEdited ? questionContext.generatedSparql : null;
            entry.targetEntityIri = questionContext.targetEntityIri;
            entry.createdEntityIris = questionContext.createdEntityIris != null ? questionContext.createdEntityIris : new ArrayList<>();
            entry.resultCount = resultCount;
            entry.agentId = questionContext.agentId;
            entry.model = questionContext.model;
            entry.entitiesMentionedInSparql = new ArrayList<>(mentionedEntitiesBeforeUpdate != null ? mentionedEntitiesBeforeUpdate : entitiesMentionedIn(executedSparql));
            // entities created by this query only have a name now
            for (MentionedEntityDto mentionedEntity : entitiesMentionedIn(executedSparql)) {
                if (entry.entitiesMentionedInSparql.stream().noneMatch(alreadyMentioned -> alreadyMentioned.iri.equals(mentionedEntity.iri))) entry.entitiesMentionedInSparql.add(mentionedEntity);
            }
            history.entries.add(entry);
            writeHistory(projectName, history);
        } catch (RuntimeException failure) {
            LOGGER.warn("Could not record the natural-language history", failure);
        }
    }

    /** Entity IRIs written in a query (not vocabulary terms), with their current label. */
    public List<MentionedEntityDto> entitiesMentionedIn(String sparql) {
        List<MentionedEntityDto> mentionedEntities = new ArrayList<>();
        Set<String> seenIris = new HashSet<>();
        Matcher iriMatcher = BRACKETED_IRI_PATTERN.matcher(sparql == null ? "" : sparql);
        while (iriMatcher.find()) {
            String iri = iriMatcher.group(1);
            if (!seenIris.add(iri) || isVocabularyIri(iri) || !iri.contains(":")) continue;
            try {
                String name = rdfEntityService.displayNameOfExistingEntity(SimpleValueFactory.getInstance().createIRI(iri));
                if (name != null) mentionedEntities.add(new MentionedEntityDto(iri, name));
            } catch (IllegalArgumentException ignored) {
                // not an IRI
            }
        }
        return mentionedEntities;
    }

    private static boolean isVocabularyIri(String iri) {
        for (String vocabularyNamespace : VOCABULARY_NAMESPACES) if (iri.startsWith(vocabularyNamespace)) return true;
        return false;
    }

    public static String collapseWhitespace(String sparql) {
        return sparql == null ? "" : sparql.replaceAll("\\s+", " ").trim();
    }

    // =========================
    //  Examples for the agents
    // =========================

    private static boolean hasEncodingDecision(QuestionHistoryEntryDto entry) {
        return entry.clarifications != null && entry.clarifications.stream().anyMatch(clarification -> clarification.kind == ClarificationKind.ENCODING);
    }

    /** The {@code n} entries most relevant to a question; with fewer than 3 hits, filled up with the most recent. */
    public List<QuestionHistoryEntryDto> selectExampleEntries(String question, int maxEntryCount) {
        if (maxEntryCount <= 0 || !ProjectContext.isProjectOpen()) return List.of();
        List<QuestionHistoryEntryDto> allEntries = readHistory(requireOpenProjectName()).entries;
        List<QuestionHistoryEntryDto> rankedEntries = rankBySimilarityToQuestion(question, allEntries);
        List<QuestionHistoryEntryDto> examples = new ArrayList<>(rankedEntries.subList(0, Math.min(maxEntryCount, rankedEntries.size())));
        if (examples.size() < 3) {
            List<QuestionHistoryEntryDto> mostRecentFirst = new ArrayList<>(allEntries);
            mostRecentFirst.sort(Comparator.comparing((QuestionHistoryEntryDto entry) -> entry.lastUsedAt == null ? "" : entry.lastUsedAt).reversed());
            for (QuestionHistoryEntryDto entry : mostRecentFirst) {
                if (examples.size() >= Math.min(maxEntryCount, 3)) break;
                if (!examples.contains(entry)) examples.add(entry);
            }
        }
        return examples;
    }

    public List<QuestionHistoryEntryDto> searchEntries(String searchText, int maxEntryCount) {
        if (!ProjectContext.isProjectOpen()) return List.of();
        List<QuestionHistoryEntryDto> rankedEntries = rankBySimilarityToQuestion(searchText, readHistory(requireOpenProjectName()).entries);
        return rankedEntries.subList(0, Math.min(maxEntryCount, rankedEntries.size()));
    }

    private List<QuestionHistoryEntryDto> rankBySimilarityToQuestion(String text, List<QuestionHistoryEntryDto> entries) {
        Set<String> questionContentWords = TextNormalizer.foldedContentWords(text);
        Map<QuestionHistoryEntryDto, Double> scoreByEntry = new HashMap<>();
        String newestLastUsedAt = entries.stream().map(entry -> entry.lastUsedAt == null ? "" : entry.lastUsedAt).max(String::compareTo).orElse("");
        for (QuestionHistoryEntryDto entry : entries) {
            double entryScore = TextNormalizer.jaccardSimilarity(questionContentWords, TextNormalizer.foldedContentWords(entry.question));
            if (entryScore <= 0) continue;
            if (entry.wasEditedBeforeRun || hasEncodingDecision(entry)) entryScore += 0.15;
            entryScore += Math.min(0.05, 0.01 * entry.useCount);
            if (newestLastUsedAt.equals(entry.lastUsedAt)) entryScore += 0.01;
            scoreByEntry.put(entry, entryScore);
        }
        List<QuestionHistoryEntryDto> rankedEntries = new ArrayList<>(scoreByEntry.keySet());
        rankedEntries.sort((entryA, entryB) -> Double.compare(scoreByEntry.get(entryB), scoreByEntry.get(entryA)));
        return rankedEntries;
    }

    /**
     * Renders entries for the prompt. Entity labels are re-read now, so the model sees current
     * names; IRIs minted by a past "create" become placeholders, so they are never re-inserted.
     */
    public String renderForPrompt(List<QuestionHistoryEntryDto> entries) {
        StringBuilder renderedText = new StringBuilder();
        for (QuestionHistoryEntryDto entry : entries) {
            renderedText.append("Q: ").append(entry.question);
            if (entry.wasEditedBeforeRun) renderedText.append("   [corrected by the user]");
            if (entry.clarifications != null) {
                for (QuestionClarificationDto clarification : entry.clarifications) {
                    if (clarification.kind == ClarificationKind.ENCODING) renderedText.append("   [decided by the user: ").append(clarification.statement).append(']');
                }
            }
            renderedText.append("   [").append(entry.sparqlOperation);
            if (entry.resultCount != null) renderedText.append(", ").append(entry.resultCount).append(" results");
            renderedText.append("]\n");

            String sparql = replaceCreatedIrisWithPlaceholders(entry.executedSparql, entry.createdEntityIris);
            List<String> entityLines = new ArrayList<>();
            for (MentionedEntityDto mentionedEntity : entry.entitiesMentionedInSparql) {
                if (entry.createdEntityIris != null && entry.createdEntityIris.contains(mentionedEntity.iri)) continue;
                String currentName = null;
                try {
                    currentName = rdfEntityService.displayNameOfExistingEntity(SimpleValueFactory.getInstance().createIRI(mentionedEntity.iri));
                } catch (RuntimeException ignored) {
                    // leave null
                }
                entityLines.add("<" + mentionedEntity.iri + "> = " + (currentName == null ? "(no longer exists)" : "\"" + currentName + "\""));
            }
            if (!entityLines.isEmpty()) renderedText.append("Entities: ").append(String.join("; ", entityLines)).append('\n');
            renderedText.append("SPARQL run: ").append(collapseWhitespace(sparql)).append('\n');
            if (entry.wasEditedBeforeRun && entry.generatedSparql != null) {
                renderedText.append("(Generated before correction: ")
                        .append(collapseWhitespace(replaceCreatedIrisWithPlaceholders(entry.generatedSparql, entry.createdEntityIris))).append(")\n");
            }
            renderedText.append('\n');
        }
        return renderedText.toString();
    }

    public static String replaceCreatedIrisWithPlaceholders(String sparql, List<String> createdEntityIris) {
        if (sparql == null || createdEntityIris == null) return sparql;
        String sparqlWithPlaceholders = sparql;
        int placeholderNumber = 1;
        for (String iri : createdEntityIris) {
            sparqlWithPlaceholders = sparqlWithPlaceholders.replace("<" + iri + ">", "<" + QuestionTranslationService.NEW_ENTITY_PLACEHOLDER_PREFIX + placeholderNumber++ + ">");
        }
        return sparqlWithPlaceholders;
    }
}
