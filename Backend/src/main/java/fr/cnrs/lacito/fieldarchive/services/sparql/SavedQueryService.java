package fr.cnrs.lacito.fieldarchive.services.sparql;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.QueryPlaceholderDto;
import fr.cnrs.lacito.fieldarchive.dtos.SaveQueryRequest;
import fr.cnrs.lacito.fieldarchive.dtos.SavedQueryDto;
import fr.cnrs.lacito.fieldarchive.dtos.SparqlOperation;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
import fr.cnrs.lacito.fieldarchive.utils.BackedUpProjectFile;
import fr.cnrs.lacito.fieldarchive.utils.ProjectJsonFile;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.*;

/**
 * The saved queries of the open project, in {@code <project dir>/saved_sparql_queries.json}: SPARQL texts with a
 * unique name, a description and their run statistics. The rules (unique names, what a replacement keeps, which run
 * counts) are those of the manual, {@code Doc/Manual.md}, *Saved queries*. Part of the project's backup.
 */
@Service
public class SavedQueryService implements BackedUpProjectFile {

    public static final String FILE_NAME = "saved_sparql_queries.json";

    private final ProjectJsonFile<SavedQueriesFile> savedQueriesJsonFile;

    public SavedQueryService(ApplicationConfigurationDirectory applicationConfigurationDirectory) {
        this.savedQueriesJsonFile = new ProjectJsonFile<>(applicationConfigurationDirectory, FILE_NAME, SavedQueriesFile.class, SavedQueriesFile::new);
    }

    /** The on-disk shape of the file. */
    public static class SavedQueriesFile {
        public int formatVersion = 1;
        public List<SavedQueryDto> savedQueries = new ArrayList<>();
    }

    // =========================
    //  Backups
    // =========================

    @Override
    public String fileName() {
        return FILE_NAME;
    }

    @Override
    public byte[] rawBytesOrNull(String projectName) throws IOException {
        return savedQueriesJsonFile.rawBytesOrNull(projectName);
    }

    @Override
    public void restoreFromBackup(String projectName, byte[] fileBytes) throws IOException {
        savedQueriesJsonFile.restoreFromBackup(projectName, fileBytes);
    }

    // =========================
    //  Saved queries
    // =========================

    /** Every saved query, the most recently run first (never run: by name). */
    public synchronized List<SavedQueryDto> listSavedQueries() {
        List<SavedQueryDto> savedQueries = new ArrayList<>(readSavedQueriesFile(requireOpenProjectName()).savedQueries);
        savedQueries.sort(Comparator.comparing((SavedQueryDto savedQuery) -> savedQuery.lastRunAt() == null ? "" : savedQuery.lastRunAt()).reversed()
                .thenComparing(savedQuery -> savedQuery.name().toLowerCase(Locale.ROOT)));
        return savedQueries;
    }

    /**
     * Saves a new query. When another saved query has the name: a {@link ConflictException} carrying its id
     * ({@code existingSavedQueryId}), unless {@code replaceExisting}; then that saved query is updated in place
     * and keeps its id, its creation date and its run statistics ("the same query, corrected").
     */
    public synchronized SavedQueryDto createSavedQuery(SaveQueryRequest request, boolean replaceExisting) {
        String projectName = requireOpenProjectName();
        validate(request);
        SavedQueriesFile savedQueriesFile = readSavedQueriesFile(projectName);
        String now = nowAsIsoString();
        SavedQueryDto savedQueryOfSameName = savedQueryNamed(savedQueriesFile, request.name()).orElse(null);
        SavedQueryDto savedQuery;
        if (savedQueryOfSameName != null) {
            if (!replaceExisting) throw nameTakenConflict(savedQueryOfSameName);
            savedQuery = withContentOf(savedQueryOfSameName, request, now);
            replaceSavedQuery(savedQueriesFile, savedQueryOfSameName.id(), savedQuery);
        } else {
            savedQuery = new SavedQueryDto(UUID.randomUUID().toString(), request.name().trim(), descriptionOf(request), request.sparql(),
                    operationOf(request), placeholdersOf(request), now, now, null, null, 0, blankToNull(request.demoQueryId()));
            savedQueriesFile.savedQueries.add(savedQuery);
        }
        savedQueriesJsonFile.write(projectName, savedQueriesFile);
        return savedQuery;
    }

    /**
     * Updates a saved query (name, description, text…), keeping its run statistics. When the new name is that of
     * another saved query: a {@link ConflictException}, unless {@code replaceExisting}; then the other one is deleted,
     * with its statistics.
     */
    public synchronized SavedQueryDto updateSavedQuery(String savedQueryId, SaveQueryRequest request, boolean replaceExisting) {
        String projectName = requireOpenProjectName();
        validate(request);
        SavedQueriesFile savedQueriesFile = readSavedQueriesFile(projectName);
        SavedQueryDto existingSavedQuery = savedQueryWithId(savedQueriesFile, savedQueryId);
        SavedQueryDto otherSavedQueryOfSameName = savedQueryNamed(savedQueriesFile, request.name())
                .filter(savedQuery -> !savedQuery.id().equals(savedQueryId)).orElse(null);
        if (otherSavedQueryOfSameName != null) {
            if (!replaceExisting) throw nameTakenConflict(otherSavedQueryOfSameName);
            savedQueriesFile.savedQueries.removeIf(savedQuery -> savedQuery.id().equals(otherSavedQueryOfSameName.id()));
        }
        SavedQueryDto updatedSavedQuery = withContentOf(existingSavedQuery, request, nowAsIsoString());
        replaceSavedQuery(savedQueriesFile, savedQueryId, updatedSavedQuery);
        savedQueriesJsonFile.write(projectName, savedQueriesFile);
        return updatedSavedQuery;
    }

    public synchronized void deleteSavedQuery(String savedQueryId) {
        String projectName = requireOpenProjectName();
        SavedQueriesFile savedQueriesFile = readSavedQueriesFile(projectName);
        savedQueryWithId(savedQueriesFile, savedQueryId);
        savedQueriesFile.savedQueries.removeIf(savedQuery -> savedQuery.id().equals(savedQueryId));
        savedQueriesJsonFile.write(projectName, savedQueriesFile);
    }

    /**
     * Counts a run for the saved query of that name, if any (the name field of the SPARQL page held it when the
     * query was run, whatever the text): its first run date when it had none, its last run date, its run count.
     */
    public synchronized void recordRunOfSavedQueryNamed(String savedQueryName) {
        if (savedQueryName == null || savedQueryName.isBlank() || !ProjectContext.isProjectOpen()) return;
        String projectName = ProjectContext.getOpenProjectName();
        SavedQueriesFile savedQueriesFile = readSavedQueriesFile(projectName);
        Optional<SavedQueryDto> savedQueryOfName = savedQueryNamed(savedQueriesFile, savedQueryName);
        if (savedQueryOfName.isEmpty()) return;
        SavedQueryDto savedQuery = savedQueryOfName.get();
        String now = nowAsIsoString();
        SavedQueryDto savedQueryAfterRun = new SavedQueryDto(savedQuery.id(), savedQuery.name(), savedQuery.description(), savedQuery.sparql(),
                savedQuery.operation(), savedQuery.placeholders(), savedQuery.createdAt(), savedQuery.modifiedAt(),
                savedQuery.firstRunAt() != null ? savedQuery.firstRunAt() : now, now, savedQuery.runCount() + 1, savedQuery.demoQueryId());
        replaceSavedQuery(savedQueriesFile, savedQuery.id(), savedQueryAfterRun);
        savedQueriesJsonFile.write(projectName, savedQueriesFile);
    }

    // =========================
    //  Helpers
    // =========================

    /** Two names are the same when they differ only by case or by spaces at either end. */
    static String comparableNameOf(String name) {
        return name == null ? "" : name.trim().toLowerCase(Locale.ROOT);
    }

    private static Optional<SavedQueryDto> savedQueryNamed(SavedQueriesFile savedQueriesFile, String name) {
        String comparableName = comparableNameOf(name);
        return savedQueriesFile.savedQueries.stream().filter(savedQuery -> comparableNameOf(savedQuery.name()).equals(comparableName)).findFirst();
    }

    private static SavedQueryDto savedQueryWithId(SavedQueriesFile savedQueriesFile, String savedQueryId) {
        return savedQueriesFile.savedQueries.stream().filter(savedQuery -> savedQuery.id().equals(savedQueryId)).findFirst()
                .orElseThrow(() -> new NotFoundException("No saved query with the id " + savedQueryId + "."));
    }

    private static void replaceSavedQuery(SavedQueriesFile savedQueriesFile, String savedQueryId, SavedQueryDto replacement) {
        savedQueriesFile.savedQueries.replaceAll(savedQuery -> savedQuery.id().equals(savedQueryId) ? replacement : savedQuery);
    }

    /** The saved query with the request's content; its id, creation date and run statistics are kept. */
    private static SavedQueryDto withContentOf(SavedQueryDto savedQuery, SaveQueryRequest request, String now) {
        String demoQueryId = request.demoQueryId() != null ? blankToNull(request.demoQueryId()) : savedQuery.demoQueryId();
        return new SavedQueryDto(savedQuery.id(), request.name().trim(), descriptionOf(request), request.sparql(), operationOf(request),
                placeholdersOf(request), savedQuery.createdAt(), now, savedQuery.firstRunAt(), savedQuery.lastRunAt(), savedQuery.runCount(), demoQueryId);
    }

    private static ConflictException nameTakenConflict(SavedQueryDto savedQueryOfSameName) {
        return new ConflictException("A saved query named \"" + savedQueryOfSameName.name() + "\" already exists.",
                Map.of("existingSavedQueryId", savedQueryOfSameName.id()));
    }

    private static void validate(SaveQueryRequest request) {
        if (request == null || request.name() == null || request.name().isBlank()) throw new BadRequestException("A saved query needs a name.");
        if (request.sparql() == null || request.sparql().isBlank()) throw new BadRequestException("A saved query needs a SPARQL text.");
    }

    private static String descriptionOf(SaveQueryRequest request) {
        return request.description() == null ? "" : request.description().trim();
    }

    private static SparqlOperation operationOf(SaveQueryRequest request) {
        return request.operation() != null ? request.operation() : SparqlOperation.SELECT;
    }

    private static List<QueryPlaceholderDto> placeholdersOf(SaveQueryRequest request) {
        return request.placeholders() == null ? List.of() : List.copyOf(request.placeholders());
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }

    private static String nowAsIsoString() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS).toString();
    }

    private String requireOpenProjectName() {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        return ProjectContext.getOpenProjectName();
    }

    private SavedQueriesFile readSavedQueriesFile(String projectName) {
        SavedQueriesFile savedQueriesFile = savedQueriesJsonFile.read(projectName);
        if (savedQueriesFile.savedQueries == null) savedQueriesFile.savedQueries = new ArrayList<>();
        savedQueriesFile.savedQueries = new ArrayList<>(savedQueriesFile.savedQueries);
        savedQueriesFile.savedQueries.removeIf(savedQuery -> savedQuery == null || savedQuery.id() == null || savedQuery.name() == null);
        return savedQueriesFile;
    }
}
