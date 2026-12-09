package fr.cnrs.lacito.fieldarchive.services.nlquery;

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
import fr.cnrs.lacito.fieldarchive.utils.ProjectsDirectory;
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
public class NlQueryHistoryService {

    public static final String FILE_NAME = "natural_language_query_history.json";
    public static final String PLACEHOLDER_PREFIX = "urn:fieldarchive:new:";

    private static final Pattern IRI_REF = Pattern.compile("<([^<>\\s]+)>");
    private static final List<String> VOCABULARY_NAMESPACES = List.of(
            RdfNamespaces.RICO, "http://www.w3.org/", "http://purl.org/", "http://xmlns.com/",
            "https://w3id.org/", "http://id.loc.gov/", "urn:datasource:", PLACEHOLDER_PREFIX, RdfNamespaces.APP);

    private final RdfEntityService rdfEntityService;
    private final ProjectJsonFile<HistoryFile> file;

    public NlQueryHistoryService(ProjectsDirectory projectsDirectory, RdfEntityService rdfEntityService) {
        this.rdfEntityService = rdfEntityService;
        this.file = new ProjectJsonFile<>(projectsDirectory, FILE_NAME, HistoryFile.class, HistoryFile::new);
    }

    /** The on-disk shape of the file. */
    public static class HistoryFile {
        @JsonAlias("version")
        public int formatVersion = 1;
        public List<QuestionHistoryEntryDto> entries = new ArrayList<>();
    }

    // =========================
    //  File access
    // =========================

    public Path fileOf(String projectName) {
        return file.fileOf(projectName);
    }

    private String currentProject() {
        if (!ProjectContext.isOpen()) throw new BadRequestException("Aucun projet ouvert.");
        return ProjectContext.getProjectName();
    }

    private HistoryFile read(String projectName) {
        HistoryFile h = file.read(projectName);
        if (h.entries == null) h.entries = new ArrayList<>();
        return h;
    }

    private void write(String projectName, HistoryFile h) {
        file.write(projectName, h);
    }

    /** Raw bytes of a project's history file, or null when there is none (for backups). */
    public byte[] rawContent(String projectName) {
        return file.rawContent(projectName);
    }

    /** Restores a project's history file from a backup. */
    public void restore(String projectName, byte[] content) throws IOException {
        file.restore(projectName, content);
    }

    // =========================
    //  Entries
    // =========================

    public List<QuestionHistoryEntryDto> list() {
        List<QuestionHistoryEntryDto> entries = new ArrayList<>(read(currentProject()).entries);
        entries.sort(Comparator.comparing((QuestionHistoryEntryDto e) -> e.lastUsedAt == null ? "" : e.lastUsedAt).reversed());
        return entries;
    }

    public synchronized void delete(String id) {
        String f = currentProject();
        HistoryFile h = read(f);
        if (!h.entries.removeIf(e -> Objects.equals(e.id, id))) {
            throw new NotFoundException("History entry not found: " + id);
        }
        write(f, h);
    }

    public void record(QuestionContextDto nl, String queryRun, String queryType, Integer resultCount) {
        record(nl, queryRun, queryType, resultCount, null);
    }

    /**
     * Called after a query coming from a question ran successfully. Never throws.
     *
     * @param entitiesBefore entity labels read before an update ran (null: read them now)
     */
    public synchronized void record(QuestionContextDto nl, String queryRun, String queryType, Integer resultCount,
                                    List<MentionedEntityDto> entitiesBefore) {
        try {
            if (nl == null || nl.question == null || nl.question.isBlank()) return;
            String f = currentProject();
            HistoryFile h = read(f);

            String normalizedQuestion = String.join(" ", TextNormalizer.tokens(nl.question));
            String normalizedRun = normalizeSparql(queryRun);
            for (QuestionHistoryEntryDto e : h.entries) {
                if (normalizedQuestion.equals(String.join(" ", TextNormalizer.tokens(e.question)))
                        && normalizedRun.equals(normalizeSparql(e.executedSparql))) {
                    e.useCount++;
                    e.lastUsedAt = Instant.now().toString();
                    e.resultCount = resultCount;
                    write(f, h);
                    return;
                }
            }

            QuestionHistoryEntryDto e = new QuestionHistoryEntryDto();
            e.id = UUID.randomUUID().toString();
            e.lastUsedAt = Instant.now().toString();
            e.question = nl.question.trim();
            e.clarifications = nl.clarifications != null ? nl.clarifications : new ArrayList<>();
            e.sparqlOperation = queryType;
            e.executedSparql = queryRun;
            boolean edited = nl.generatedSparql != null && !normalizeSparql(nl.generatedSparql).equals(normalizedRun);
            e.wasEditedBeforeRun = edited;
            e.generatedSparql = edited ? nl.generatedSparql : null;
            e.targetEntityIri = nl.targetEntityIri;
            e.createdEntityIris = nl.createdEntityIris != null ? nl.createdEntityIris : new ArrayList<>();
            e.resultCount = resultCount;
            e.agentId = nl.agentId;
            e.model = nl.model;
            e.entitiesMentionedInSparql = new ArrayList<>(entitiesBefore != null ? entitiesBefore : entitiesIn(queryRun));
            // entities created by this query only have a name now
            for (MentionedEntityDto ref : entitiesIn(queryRun)) {
                if (e.entitiesMentionedInSparql.stream().noneMatch(x -> x.iri.equals(ref.iri))) e.entitiesMentionedInSparql.add(ref);
            }
            h.entries.add(e);
            write(f, h);
        } catch (RuntimeException ex) {
            System.err.println("WARNING: could not record the natural-language history: " + ex.getMessage());
        }
    }

    /** Entity IRIs written in a query (not vocabulary terms), with their current label. */
    public List<MentionedEntityDto> entitiesIn(String sparql) {
        List<MentionedEntityDto> out = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        Matcher m = IRI_REF.matcher(sparql == null ? "" : sparql);
        while (m.find()) {
            String iri = m.group(1);
            if (!seen.add(iri) || isVocabulary(iri) || !iri.contains(":")) continue;
            try {
                String label = rdfEntityService.bestLabel(SimpleValueFactory.getInstance().createIRI(iri));
                if (label != null) out.add(new MentionedEntityDto(iri, label));
            } catch (IllegalArgumentException ignored) {
                // not an IRI
            }
        }
        return out;
    }

    private static boolean isVocabulary(String iri) {
        for (String ns : VOCABULARY_NAMESPACES) if (iri.startsWith(ns)) return true;
        return false;
    }

    public static String normalizeSparql(String sparql) {
        return sparql == null ? "" : sparql.replaceAll("\\s+", " ").trim();
    }

    // =========================
    //  Examples for the agents
    // =========================

    private static boolean isDecision(QuestionHistoryEntryDto e) {
        return e.clarifications != null && e.clarifications.stream().anyMatch(c -> "ENCODING".equals(c.kind));
    }

    /** The {@code n} entries most relevant to a question; with fewer than 3 hits, filled up with the most recent. */
    public List<QuestionHistoryEntryDto> selectExamples(String question, int n) {
        if (n <= 0 || !ProjectContext.isOpen()) return List.of();
        List<QuestionHistoryEntryDto> all = read(currentProject()).entries;
        List<QuestionHistoryEntryDto> ranked = rank(question, all);
        List<QuestionHistoryEntryDto> out = new ArrayList<>(ranked.subList(0, Math.min(n, ranked.size())));
        if (out.size() < 3) {
            List<QuestionHistoryEntryDto> recent = new ArrayList<>(all);
            recent.sort(Comparator.comparing((QuestionHistoryEntryDto e) -> e.lastUsedAt == null ? "" : e.lastUsedAt).reversed());
            for (QuestionHistoryEntryDto e : recent) {
                if (out.size() >= Math.min(n, 3)) break;
                if (!out.contains(e)) out.add(e);
            }
        }
        return out;
    }

    public List<QuestionHistoryEntryDto> search(String text, int n) {
        if (!ProjectContext.isOpen()) return List.of();
        List<QuestionHistoryEntryDto> ranked = rank(text, read(currentProject()).entries);
        return ranked.subList(0, Math.min(n, ranked.size()));
    }

    private List<QuestionHistoryEntryDto> rank(String text, List<QuestionHistoryEntryDto> entries) {
        Set<String> q = TextNormalizer.contentWords(text);
        Map<QuestionHistoryEntryDto, Double> score = new HashMap<>();
        String newest = entries.stream().map(e -> e.lastUsedAt == null ? "" : e.lastUsedAt).max(String::compareTo).orElse("");
        for (QuestionHistoryEntryDto e : entries) {
            double s = TextNormalizer.jaccard(q, TextNormalizer.contentWords(e.question));
            if (s <= 0) continue;
            if (e.wasEditedBeforeRun || isDecision(e)) s += 0.15;
            s += Math.min(0.05, 0.01 * e.useCount);
            if (newest.equals(e.lastUsedAt)) s += 0.01;
            score.put(e, s);
        }
        List<QuestionHistoryEntryDto> ranked = new ArrayList<>(score.keySet());
        ranked.sort((a, b) -> Double.compare(score.get(b), score.get(a)));
        return ranked;
    }

    /**
     * Renders entries for the prompt. Entity labels are re-read now, so the model sees current
     * names; IRIs minted by a past "create" become placeholders, so they are never re-inserted.
     */
    public String render(List<QuestionHistoryEntryDto> entries) {
        StringBuilder sb = new StringBuilder();
        for (QuestionHistoryEntryDto e : entries) {
            sb.append("Q: ").append(e.question);
            if (e.wasEditedBeforeRun) sb.append("   [corrected by the user]");
            if (e.clarifications != null) {
                for (QuestionClarificationDto c : e.clarifications) {
                    if ("ENCODING".equals(c.kind)) sb.append("   [decided by the user: ").append(c.statement).append(']');
                }
            }
            sb.append("   [").append(e.sparqlOperation);
            if (e.resultCount != null) sb.append(", ").append(e.resultCount).append(" results");
            sb.append("]\n");

            String sparql = withPlaceholders(e.executedSparql, e.createdEntityIris);
            List<String> ents = new ArrayList<>();
            for (MentionedEntityDto ref : e.entitiesMentionedInSparql) {
                if (e.createdEntityIris != null && e.createdEntityIris.contains(ref.iri)) continue;
                String label = null;
                try {
                    label = rdfEntityService.bestLabel(SimpleValueFactory.getInstance().createIRI(ref.iri));
                } catch (RuntimeException ignored) {
                    // leave null
                }
                ents.add("<" + ref.iri + "> = " + (label == null ? "(no longer exists)" : "\"" + label + "\""));
            }
            if (!ents.isEmpty()) sb.append("Entities: ").append(String.join("; ", ents)).append('\n');
            sb.append("SPARQL run: ").append(normalizeSparql(sparql)).append('\n');
            if (e.wasEditedBeforeRun && e.generatedSparql != null) {
                sb.append("(Generated before correction: ")
                        .append(normalizeSparql(withPlaceholders(e.generatedSparql, e.createdEntityIris))).append(")\n");
            }
            sb.append('\n');
        }
        return sb.toString();
    }

    public static String withPlaceholders(String sparql, List<String> createdIris) {
        if (sparql == null || createdIris == null) return sparql;
        String out = sparql;
        int i = 1;
        for (String iri : createdIris) {
            out = out.replace("<" + iri + ">", "<" + PLACEHOLDER_PREFIX + i++ + ">");
        }
        return out;
    }
}
