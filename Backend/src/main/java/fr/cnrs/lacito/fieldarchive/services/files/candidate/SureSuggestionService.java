package fr.cnrs.lacito.fieldarchive.services.files.candidate;

import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.files.*;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FolderAssociation;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService.RecognizedTranscription;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The files whose description is not ambiguous, to accept together (files-page.md §3.3): the path that an Instantiation
 * gives, the folder of an Instantiation, the parts of a split recording, the transcriptions of a known recording. A file
 * is in one suggestion only, the first of this order.
 */
@Service
public class SureSuggestionService {

    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;
    private final TranscriptionService transcriptionService;
    private final SureSuggestionWriter sureSuggestionWriter;

    public SureSuggestionService(FileIndexService fileIndexService, FolderScanService folderScanService, TranscriptionService transcriptionService, SureSuggestionWriter sureSuggestionWriter) {
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
        this.transcriptionService = transcriptionService;
        this.sureSuggestionWriter = sureSuggestionWriter;
    }

    /** Empty until the folder is scanned. */
    public List<SureSuggestionDto> listSureSuggestions(String definedFolderIri) {
        FolderSnapshot snapshot = folderScanService.snapshotOf(definedFolderIri);
        if (snapshot == null) return List.of();
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        FileAssociationIndex associationIndex = indexes.associations();
        List<ScannedItem> filesToAssociate = snapshot.files().stream().filter(file -> !associationIndex.isFileAssociated(definedFolderIri, file.relativePath())).toList();
        Set<String> suggestedPaths = new HashSet<>();
        List<SureSuggestionDto> sureSuggestions = new ArrayList<>();
        addSamePaths(sureSuggestions, suggestedPaths, definedFolderIri, filesToAssociate, indexes);
        addSameLocations(sureSuggestions, suggestedPaths, definedFolderIri, filesToAssociate, indexes);
        addSplitRecordings(sureSuggestions, suggestedPaths, definedFolderIri, snapshot, indexes);
        addTranscriptions(sureSuggestions, suggestedPaths, definedFolderIri, filesToAssociate, snapshot, indexes);
        return sureSuggestions;
    }

    private static SureSuggestionDto suggestionOf(SureSuggestionKind kind, String definedFolderIri, List<String> relativePaths, DescribedEntityDto entity, String recordingName, String explanation) {
        return new SureSuggestionDto(kind + ":" + relativePaths.get(0), kind, definedFolderIri, relativePaths, entity, recordingName, explanation);
    }

    /** One Instantiation gives the path of the file, and no other file of the folder has a path that fits it as well. */
    private static void addSamePaths(List<SureSuggestionDto> sureSuggestions, Set<String> suggestedPaths, String definedFolderIri, List<ScannedItem> filesToAssociate, FileIndexService.FileIndexes indexes) {
        Map<String, List<DescribableEntity>> instantiationsByFileName = new HashMap<>();
        for (DescribableEntity instantiation : indexes.describableEntities().entitiesOfLevel(DescriptionLevel.INSTANTIATION)) {
            if (!indexes.associations().filesOfInstantiation(instantiation.iri()).isEmpty()) continue;
            for (String identifier : instantiation.identifiers()) {
                instantiationsByFileName.computeIfAbsent(TextNormalizer.fold(RelativePathNames.lastSegmentOf(identifier)), absentName -> new ArrayList<>()).add(instantiation);
            }
        }
        Map<DescribableEntity, List<ScannedItem>> filesByInstantiation = new LinkedHashMap<>();
        Map<ScannedItem, Set<DescribableEntity>> instantiationsByFile = new LinkedHashMap<>();
        for (ScannedItem file : filesToAssociate) {
            for (DescribableEntity instantiation : instantiationsByFileName.getOrDefault(TextNormalizer.fold(file.name()), List.of())) {
                if (instantiation.identifiers().stream().noneMatch(identifier -> DescriptionCandidateService.isSamePath(identifier, file.relativePath()))) continue;
                if (instantiationsByFile.computeIfAbsent(file, absentFile -> new LinkedHashSet<>()).add(instantiation)) {
                    filesByInstantiation.computeIfAbsent(instantiation, absentInstantiation -> new ArrayList<>()).add(file);
                }
            }
        }
        instantiationsByFile.forEach((file, instantiations) -> {
            DescribableEntity instantiation = instantiations.iterator().next();
            if (instantiations.size() != 1 || filesByInstantiation.get(instantiation).size() != 1) return;
            suggestedPaths.add(file.relativePath());
            sureSuggestions.add(suggestionOf(SureSuggestionKind.SAME_PATH, definedFolderIri, List.of(file.relativePath()), instantiation.toDto(), null, "same path"));
        });
    }

    /** The files of a folder that is one Instantiation, which it does not include; a transcription is not one of them. */
    private void addSameLocations(List<SureSuggestionDto> sureSuggestions, Set<String> suggestedPaths, String definedFolderIri, List<ScannedItem> filesToAssociate, FileIndexService.FileIndexes indexes) {
        Map<FolderAssociation, List<String>> pathsByFolder = new LinkedHashMap<>();
        for (ScannedItem file : filesToAssociate) {
            if (suggestedPaths.contains(file.relativePath())) continue;
            for (String folder = RelativePath.parentOf(file.relativePath()); folder != null; folder = RelativePath.parentOf(folder)) {
                FolderAssociation folderAssociation = indexes.associations().folderAssociationsAt(definedFolderIri, folder).stream()
                        .filter(association -> association.folderRole() == FolderRole.INSTANTIATION).findFirst().orElse(null);
                if (folderAssociation == null) continue;
                pathsByFolder.computeIfAbsent(folderAssociation, absentFolder -> new ArrayList<>()).add(file.relativePath());
                break;
            }
        }
        pathsByFolder.forEach((folderAssociation, relativePaths) -> {
            DescribableEntity instantiation = indexes.describableEntities().entityOf(folderAssociation.entity());
            if (instantiation == null) return;
            suggestedPaths.addAll(relativePaths);
            sureSuggestions.add(suggestionOf(SureSuggestionKind.SAME_LOCATION, definedFolderIri, relativePaths, instantiation.toDto(), null, "in the folder of " + instantiation.name()));
        });
    }

    private static void addSplitRecordings(List<SureSuggestionDto> sureSuggestions, Set<String> suggestedPaths, String definedFolderIri, FolderSnapshot snapshot, FileIndexService.FileIndexes indexes) {
        for (List<ScannedItem> splitRecording : SplitRecordingDetector.splitRecordingsAmong(snapshot.files())) {
            if (splitRecording.stream().anyMatch(part -> suggestedPaths.contains(part.relativePath()))) continue;
            Set<DescribableEntity> instantiations = new LinkedHashSet<>();
            List<String> pathsToAssociate = new ArrayList<>();
            boolean isAmbiguous = false;
            for (ScannedItem part : splitRecording) {
                List<FileEntity> files = indexes.associations().filesAt(definedFolderIri, part.relativePath()).stream().filter(FileEntity::isIncluded).toList();
                if (files.isEmpty()) pathsToAssociate.add(part.relativePath());
                for (FileEntity file : files) {
                    file.inclusions.forEach(inclusion -> instantiations.add(indexes.describableEntities().entityOf(inclusion.instantiation())));
                    isAmbiguous |= file.inclusions.size() > 1;
                }
            }
            if (pathsToAssociate.isEmpty() || isAmbiguous || instantiations.size() > 1 || instantiations.contains(null)) continue;
            suggestedPaths.addAll(pathsToAssociate);
            sureSuggestions.add(suggestionOf(SureSuggestionKind.SPLIT_RECORDING, definedFolderIri, pathsToAssociate, instantiations.isEmpty() ? null : instantiations.iterator().next().toDto(), null,
                    "consecutive parts of one recording"));
        }
    }

    /** The recording is known by its name, and its files have at most one Record: no choice is left. */
    private void addTranscriptions(List<SureSuggestionDto> sureSuggestions, Set<String> suggestedPaths, String definedFolderIri, List<ScannedItem> filesToAssociate, FolderSnapshot snapshot,
                                   FileIndexService.FileIndexes indexes) {
        Map<String, RecognizedTranscription> transcriptions = transcriptionService.transcriptionsIn(snapshot);
        for (ScannedItem file : filesToAssociate) {
            RecognizedTranscription transcription = transcriptions.get(file.relativePath());
            if (transcription == null || !transcription.isSure() || suggestedPaths.contains(file.relativePath())) continue;
            List<String> recordingPaths = transcription.foundRecordings().recordingRelativePaths();
            Set<DescribableEntity> records = new LinkedHashSet<>();
            Set<String> baseNames = new HashSet<>();
            for (String recordingPath : recordingPaths) {
                baseNames.add(TextNormalizer.fold(FileNames.baseNameOf(recordingPath)));
                indexes.associations().filesAt(definedFolderIri, recordingPath).forEach(recording -> recording.inclusions.forEach(inclusion ->
                        records.addAll(indexes.describableEntities().recordResourcesOfInstantiation(inclusion.instantiation()))));
            }
            if (records.size() > 1 || records.isEmpty() && baseNames.size() > 1) continue;
            String recordingName = RelativePath.nameOf(recordingPaths.get(0));
            boolean isNamedInFile = transcription.foundRecordings().reason() == CandidateReason.NAMED_IN_FILE;
            suggestedPaths.add(file.relativePath());
            sureSuggestions.add(suggestionOf(SureSuggestionKind.TRANSCRIPTION, definedFolderIri, List.of(file.relativePath()), records.isEmpty() ? null : records.iterator().next().toDto(),
                    recordingName, isNamedInFile ? file.name() + " names " + recordingName : "same base name as " + recordingName));
        }
    }

    // =========================
    //  Accepting
    // =========================

    /** Accepts the suggestions ticked, in one change. They are computed again: one that no longer holds is refused. */
    public FileAssociationResultDto acceptSureSuggestions(AcceptSureSuggestionsRequest request, boolean isDryRun) {
        Set<String> suggestionIds = request.suggestionIds() == null ? Set.of() : new LinkedHashSet<>(request.suggestionIds());
        if (suggestionIds.isEmpty()) throw new BadRequestException("No suggestion is chosen.");
        List<SureSuggestionDto> suggestions = listSureSuggestions(request.definedFolderIri()).stream().filter(suggestion -> suggestionIds.contains(suggestion.suggestionId())).toList();
        if (suggestions.size() != suggestionIds.size()) throw new BadRequestException("Some suggestions no longer hold: open the list again.");
        return sureSuggestionWriter.write(request.definedFolderIri(), suggestions, isDryRun);
    }
}
