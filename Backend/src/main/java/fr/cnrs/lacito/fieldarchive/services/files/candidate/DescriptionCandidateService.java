package fr.cnrs.lacito.fieldarchive.services.files.candidate;

import fr.cnrs.lacito.fieldarchive.core.DateInterval;
import fr.cnrs.lacito.fieldarchive.core.PartialDate;
import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.CandidateReasonDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.DescriptionCandidateDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.files.*;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.*;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService.RecognizedTranscription;
import fr.cnrs.lacito.fieldarchive.utils.NaturalOrder;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.IRI;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

/**
 * The Instantiations, record resources and events proposed for a file or folder, best first, each with its reasons
 * (files-page.md §3.3). Without text it is a list of suggestions; with a text or dates, a search in the names of the
 * entities and of what is above them.
 */
@Service
public class DescriptionCandidateService {

    private static final int DEFAULT_SUGGESTION_COUNT = 8;
    private static final int DEFAULT_SEARCH_RESULT_COUNT = 50;
    private static final int MAXIMUM_RESULT_COUNT = 200;
    private static final double MINIMUM_NAME_SCORE = 0.6;
    private static final double MINIMUM_SIMILAR_NAME_SCORE = 0.75;

    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;
    private final FolderItemService folderItemService;
    private final FileContentComparer fileContentComparer;
    private final TranscriptionService transcriptionService;

    public DescriptionCandidateService(FileIndexService fileIndexService, FolderScanService folderScanService, FolderItemService folderItemService,
                                       FileContentComparer fileContentComparer, TranscriptionService transcriptionService) {
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
        this.folderItemService = folderItemService;
        this.fileContentComparer = fileContentComparer;
        this.transcriptionService = transcriptionService;
    }

    /** What a request asks for. @param level null: every level */
    public record CandidateQuery(String definedFolderIri, String relativePath, DescriptionLevel level, String searchText, LocalDate from, LocalDate to, Integer limit) {
        boolean isSearch() {
            return searchText != null && !searchText.isBlank() || from != null || to != null;
        }
    }

    public List<DescriptionCandidateDto> findCandidates(CandidateQuery query) {
        if (query.from() != null && query.to() != null && query.from().isAfter(query.to())) throw new BadRequestException("The first date is after the last one.");
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        Map<IRI, List<CandidateReasonDto>> reasonsByEntity = reasonsFor(query, indexes);
        List<DescriptionCandidateDto> candidates = query.isSearch() ? search(query, indexes, reasonsByEntity) : suggestions(query, indexes, reasonsByEntity);
        int defaultLimit = query.isSearch() ? DEFAULT_SEARCH_RESULT_COUNT : DEFAULT_SUGGESTION_COUNT;
        int limit = query.limit() == null ? defaultLimit : Math.min(Math.max(1, query.limit()), MAXIMUM_RESULT_COUNT);
        return candidates.stream().sorted(Comparator.comparingDouble(DescriptionCandidateDto::score).reversed()
                .thenComparing(candidate -> candidate.entity().name(), NaturalOrder.COMPARATOR)).limit(limit).toList();
    }

    private static List<DescriptionCandidateDto> suggestions(CandidateQuery query, FileIndexService.FileIndexes indexes, Map<IRI, List<CandidateReasonDto>> reasonsByEntity) {
        List<DescriptionCandidateDto> suggestions = new ArrayList<>();
        reasonsByEntity.forEach((iri, reasons) -> {
            DescribableEntity entity = indexes.describableEntities().entityOf(iri);
            if (entity != null && (query.level() == null || entity.level() == query.level())) suggestions.add(toDto(entity, reasons, scoreOf(reasons), indexes));
        });
        return suggestions;
    }

    /** The best reason decides; the others only separate equal ones. */
    private static double scoreOf(List<CandidateReasonDto> reasons) {
        double bestWeight = reasons.stream().mapToInt(reason -> reason.reason().weight).max().orElse(0);
        double sumOfWeights = reasons.stream().mapToInt(reason -> reason.reason().weight).sum();
        return bestWeight + (sumOfWeights - bestWeight) / 100;
    }

    private static List<DescriptionCandidateDto> search(CandidateQuery query, FileIndexService.FileIndexes indexes, Map<IRI, List<CandidateReasonDto>> reasonsByEntity) {
        DescribableEntityIndex entityIndex = indexes.describableEntities();
        String foldedText = query.searchText() == null ? "" : TextNormalizer.fold(query.searchText().trim());
        Set<String> searchWords = TextNormalizer.foldedContentWords(foldedText);
        List<DescriptionCandidateDto> results = new ArrayList<>();
        for (DescribableEntity entity : entityIndex.entities()) {
            if (query.level() != null && entity.level() != query.level()) continue;
            List<DescribableEntity> entitiesAbove = entitiesAbove(entity, entityIndex);
            if (!hasDateBetween(entity, entitiesAbove, query.from(), query.to())) continue;
            double nameScore = 1;
            if (!foldedText.isEmpty()) {
                nameScore = nameScoreOf(entity, foldedText, searchWords);
                // a parent's name finds its instantiations, after the entities that have the name themselves
                for (DescribableEntity entityAbove : entitiesAbove) nameScore = Math.max(nameScore, 0.8 * nameScoreOf(entityAbove, foldedText, searchWords));
                if (nameScore < MINIMUM_NAME_SCORE) continue;
            }
            List<CandidateReasonDto> reasons = reasonsByEntity.getOrDefault(entity.iri(), List.of());
            results.add(toDto(entity, reasons, 100 * nameScore + scoreOf(reasons) / 10, indexes));
        }
        return results;
    }

    private static double nameScoreOf(DescribableEntity entity, String foldedText, Set<String> searchWords) {
        double score = RdfEntityService.nameMatchScore(foldedText, searchWords, entity.name());
        for (String identifier : entity.identifiers()) score = Math.max(score, RdfEntityService.nameMatchScore(foldedText, searchWords, identifier));
        return score;
    }

    private static List<DescribableEntity> entitiesAbove(DescribableEntity entity, DescribableEntityIndex entityIndex) {
        Set<DescribableEntity> entitiesAbove = new LinkedHashSet<>();
        if (entity.level() == DescriptionLevel.INSTANTIATION) entitiesAbove.addAll(entityIndex.recordResourcesOfInstantiation(entity.iri()));
        List<DescribableEntity> recordResources = entity.level() == DescriptionLevel.RECORD_RESOURCE ? List.of(entity) : List.copyOf(entitiesAbove);
        for (DescribableEntity recordResource : recordResources) {
            entitiesAbove.addAll(entityIndex.containersOf(recordResource.iri()));
            entitiesAbove.addAll(entityIndex.eventsAbove(recordResource.iri()));
        }
        return List.copyOf(entitiesAbove);
    }

    private static boolean hasDateBetween(DescribableEntity entity, List<DescribableEntity> entitiesAbove, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        DateInterval searchedDates = new DateInterval(from == null ? LocalDate.MIN : from, to == null ? LocalDate.MAX : to, false);
        if (entity.date() != null) return entity.date().overlaps(searchedDates);
        return entitiesAbove.stream().anyMatch(entityAbove -> entityAbove.date() != null && entityAbove.date().overlaps(searchedDates));
    }

    private static DescriptionCandidateDto toDto(DescribableEntity entity, List<CandidateReasonDto> reasons, double score, FileIndexService.FileIndexes indexes) {
        DescribableEntityIndex entityIndex = indexes.describableEntities();
        List<DescribableEntity> recordResources = switch (entity.level()) {
            case INSTANTIATION -> entityIndex.recordResourcesOfInstantiation(entity.iri());
            case RECORD_RESOURCE -> entityIndex.containersOf(entity.iri());
            case EVENT -> List.of();
        };
        List<DescribableEntity> events = switch (entity.level()) {
            case INSTANTIATION -> recordResources.stream().flatMap(recordResource -> entityIndex.eventsAbove(recordResource.iri()).stream()).distinct().toList();
            case RECORD_RESOURCE -> entityIndex.eventsAbove(entity.iri());
            case EVENT -> List.of();
        };
        return new DescriptionCandidateDto(entity.toDto(), recordResources.stream().map(DescribableEntity::toDto).toList(), events.stream().map(DescribableEntity::toDto).toList(),
                reasons.stream().sorted(Comparator.comparingInt((CandidateReasonDto reason) -> reason.reason().weight).reversed()).toList(), score,
                entity.level() == DescriptionLevel.INSTANTIATION ? indexes.associations().filesOfInstantiation(entity.iri()).size() : 0);
    }

    // =========================
    //  Reasons
    // =========================

    private static final class Reasons {
        final Map<IRI, List<CandidateReasonDto>> reasonsByEntity = new LinkedHashMap<>();

        void add(IRI entity, CandidateReason reason, String detail) {
            List<CandidateReasonDto> reasons = reasonsByEntity.computeIfAbsent(entity, absentEntity -> new ArrayList<>());
            if (reasons.stream().noneMatch(knownReason -> knownReason.reason() == reason)) reasons.add(new CandidateReasonDto(reason, detail));
        }
    }

    private Map<IRI, List<CandidateReasonDto>> reasonsFor(CandidateQuery query, FileIndexService.FileIndexes indexes) {
        Reasons reasons = new Reasons();
        if (query.relativePath() == null) return reasons.reasonsByEntity; // a search without item
        FileAssociationIndex associationIndex = indexes.associations();
        DescribableEntityIndex entityIndex = indexes.describableEntities();
        String relativePath = RelativePath.normalize(query.relativePath());
        FolderSnapshot snapshot = folderScanService.snapshotOf(query.definedFolderIri());
        StoredDefinedFolder definedFolder = associationIndex.definedFolderByIri().get(query.definedFolderIri());
        if (definedFolder == null) throw new NotFoundException("No folder with this IRI in the project: " + query.definedFolderIri());
        ScannedItem item = folderItemService.findItem(definedFolder, snapshot, relativePath);
        boolean isFolder = item != null && item.isFolder();
        String name = relativePath.isEmpty() ? definedFolder.name() : RelativePath.nameOf(relativePath);

        // the entities that already describe the item are not proposed again
        Set<IRI> entitiesOfItem = new HashSet<>();
        associationIndex.filesAt(query.definedFolderIri(), relativePath).forEach(file -> file.inclusions.forEach(inclusion -> entitiesOfItem.add(inclusion.instantiation())));
        associationIndex.folderAssociationsAt(query.definedFolderIri(), relativePath).forEach(folder -> entitiesOfItem.add(folder.entity()));

        addReasonsOfNames(reasons, entityIndex, associationIndex, relativePath, name, isFolder);
        if (!isFolder) addReasonsOfFile(reasons, query.definedFolderIri(), relativePath, item, snapshot, associationIndex, entityIndex);
        addReasonsOfFolder(reasons, query.definedFolderIri(), relativePath, isFolder, snapshot, associationIndex, entityIndex);
        addReasonsOfDate(reasons, query.definedFolderIri(), relativePath, item, entityIndex);
        entitiesOfItem.forEach(reasons.reasonsByEntity::remove);
        return reasons.reasonsByEntity;
    }

    private static void addReasonsOfNames(Reasons reasons, DescribableEntityIndex entityIndex, FileAssociationIndex associationIndex, String relativePath, String name, boolean isFolder) {
        String foldedName = TextNormalizer.fold(name);
        String foldedBaseName = isFolder ? foldedName : TextNormalizer.fold(FileNames.baseNameOf(name));
        Set<String> wordsOfName = TextNormalizer.foldedContentWords(foldedBaseName);
        for (DescribableEntity entity : entityIndex.entities()) {
            if (entity.level() != DescriptionLevel.EVENT && entity.identifiers().stream().anyMatch(identifier -> isSamePath(identifier, relativePath))) reasons.add(entity.iri(), CandidateReason.SAME_PATH, null);
            boolean isNamedLikeFile = TextNormalizer.fold(entity.name()).equals(foldedName) || entity.identifiers().stream().anyMatch(identifier -> TextNormalizer.fold(RelativePathNames.lastSegmentOf(identifier)).equals(foldedName));
            boolean hasFileOfSameName = !isFolder && entity.level() == DescriptionLevel.INSTANTIATION && associationIndex.filesOfInstantiation(entity.iri()).stream()
                    .anyMatch(file -> TextNormalizer.fold(file.displayName()).equals(foldedName));
            if (isNamedLikeFile || hasFileOfSameName) reasons.add(entity.iri(), CandidateReason.SAME_FILE_NAME, null);
            else if (!wordsOfName.isEmpty() && RdfEntityService.nameMatchScore(foldedBaseName, wordsOfName, entity.name()) >= MINIMUM_SIMILAR_NAME_SCORE) reasons.add(entity.iri(), CandidateReason.SIMILAR_NAME, null);
        }
    }

    /** An identifier that is a path, from the defined folder or from a folder above or below it. */
    public static boolean isSamePath(String identifier, String relativePath) {
        if (!identifier.contains("/") && !identifier.contains("\\")) return false;
        String identifierPath = RelativePath.toNfc(identifier).replace('\\', '/').replaceFirst("^\\./", "").replaceFirst("^/", "");
        if (identifierPath.equalsIgnoreCase(relativePath)) return true;
        String lowerCaseIdentifier = "/" + identifierPath.toLowerCase(Locale.ROOT);
        String lowerCasePath = "/" + relativePath.toLowerCase(Locale.ROOT);
        return lowerCaseIdentifier.endsWith(lowerCasePath) && relativePath.contains("/") || lowerCasePath.endsWith(lowerCaseIdentifier);
    }

    private void addReasonsOfFile(Reasons reasons, String definedFolderIri, String relativePath, ScannedItem item, FolderSnapshot snapshot, FileAssociationIndex associationIndex,
                                  DescribableEntityIndex entityIndex) {
        String folder = RelativePath.parentOf(relativePath);
        String foldedBaseName = TextNormalizer.fold(FileNames.baseNameOf(RelativePath.nameOf(relativePath)));
        RecognizedTranscription transcription = snapshot == null ? null : transcriptionService.transcriptionsIn(snapshot).get(relativePath);

        // an Instantiation stored in a folder above, that does not include this file
        for (String folderAbove = folder; folderAbove != null; folderAbove = RelativePath.parentOf(folderAbove)) {
            for (FolderAssociation folderAssociation : associationIndex.folderAssociationsAt(definedFolderIri, folderAbove)) {
                if (folderAssociation.folderRole() == FolderRole.INSTANTIATION) reasons.add(folderAssociation.entity(), CandidateReason.SAME_LOCATION, nameOfFolder(folderAbove));
            }
        }

        // the files next to it
        if (snapshot != null) {
            for (ScannedItem otherFile : snapshot.itemsIn(folder)) {
                if (otherFile.isFolder() || otherFile.relativePath().equals(relativePath)) continue;
                FileEntity associatedFile = associatedFileAt(associationIndex, definedFolderIri, otherFile.relativePath());
                if (associatedFile == null || !TextNormalizer.fold(FileNames.baseNameOf(otherFile.name())).equals(foldedBaseName)) continue;
                for (Inclusion inclusion : associatedFile.inclusions) {
                    reasons.add(inclusion.instantiation(), CandidateReason.SAME_BASE_NAME, otherFile.name());
                    if (transcription == null) entityIndex.recordResourcesOfInstantiation(inclusion.instantiation()).forEach(record -> reasons.add(record.iri(), CandidateReason.SAME_BASE_NAME, otherFile.name()));
                }
            }
            for (List<ScannedItem> splitRecording : SplitRecordingDetector.splitRecordingsAmong(snapshot.itemsIn(folder))) {
                if (splitRecording.stream().noneMatch(part -> part.relativePath().equals(relativePath))) continue;
                for (ScannedItem part : splitRecording) {
                    FileEntity associatedPart = part.relativePath().equals(relativePath) ? null : associatedFileAt(associationIndex, definedFolderIri, part.relativePath());
                    if (associatedPart != null) associatedPart.inclusions.forEach(inclusion -> reasons.add(inclusion.instantiation(), CandidateReason.NEXT_PART, part.name()));
                }
            }
        }

        // a copy of a file already described; the comparison stops at the first difference
        if (item != null && item.sizeInBytes() > 0) {
            for (FileEntity file : associationIndex.files()) {
                if (file.sizeInBytes == null || file.sizeInBytes != item.sizeInBytes()) continue;
                for (LocationReference location : file.locations) {
                    String rootPath = associationIndex.definedFolderByIri().get(location.definedFolderIri()).rootPath();
                    Path pathOnDisk = rootPath == null ? null : DiskPaths.findOnDisk(rootPath, location.relativePath());
                    if (pathOnDisk != null && fileContentComparer.areIdentical(pathOnDisk, item.pathOnDisk())) {
                        file.inclusions.forEach(inclusion -> reasons.add(inclusion.instantiation(), CandidateReason.SAME_CONTENT, location.relativePath()));
                    }
                }
            }
        }

        // the Record of the recording that it transcribes
        if (transcription != null && transcription.foundRecordings() != null) {
            for (String recordingPath : transcription.foundRecordings().recordingRelativePaths()) {
                FileEntity recording = associatedFileAt(associationIndex, definedFolderIri, recordingPath);
                if (recording == null) continue;
                recording.inclusions.forEach(inclusion -> entityIndex.recordResourcesOfInstantiation(inclusion.instantiation())
                        .forEach(record -> reasons.add(record.iri(), transcription.foundRecordings().reason(), RelativePath.nameOf(recordingPath))));
            }
        }
    }

    private static FileEntity associatedFileAt(FileAssociationIndex associationIndex, String definedFolderIri, String relativePath) {
        return associationIndex.filesAt(definedFolderIri, relativePath).stream().filter(FileEntity::isIncluded).findFirst().orElse(null);
    }

    private static String nameOfFolder(String relativePath) {
        return relativePath.isEmpty() ? null : RelativePath.nameOf(relativePath);
    }

    /** What describes the folder of the item, or its other files; for a folder, what describes the files inside. */
    private static void addReasonsOfFolder(Reasons reasons, String definedFolderIri, String relativePath, boolean isFolder, FolderSnapshot snapshot, FileAssociationIndex associationIndex,
                                           DescribableEntityIndex entityIndex) {
        String folder = isFolder ? relativePath : RelativePath.parentOf(relativePath);
        if (folder == null) return;
        String detail = nameOfFolder(folder);
        if (!isFolder) {
            for (FolderAssociation folderAssociation : associationIndex.folderAssociationsAt(definedFolderIri, folder)) {
                if (folderAssociation.folderRole() != FolderRole.RECORD_RESOURCE) continue;
                reasons.add(folderAssociation.entity(), CandidateReason.SAME_FOLDER, detail);
                entityIndex.eventsAbove(folderAssociation.entity()).forEach(event -> reasons.add(event.iri(), CandidateReason.SAME_FOLDER, detail));
            }
        }
        if (snapshot == null) return;
        for (ScannedItem otherFile : isFolder ? snapshot.filesInside(folder) : snapshot.itemsIn(folder)) {
            if (otherFile.isFolder() || otherFile.relativePath().equals(relativePath)) continue;
            FileEntity associatedFile = associatedFileAt(associationIndex, definedFolderIri, otherFile.relativePath());
            if (associatedFile == null) continue;
            for (Inclusion inclusion : associatedFile.inclusions) {
                for (DescribableEntity recordResource : entityIndex.recordResourcesOfInstantiation(inclusion.instantiation())) {
                    if (!isFolder) reasons.add(recordResource.iri(), CandidateReason.SAME_FOLDER, detail);
                    entityIndex.containersOf(recordResource.iri()).forEach(container -> reasons.add(container.iri(), CandidateReason.SAME_FOLDER, detail));
                    entityIndex.eventsAbove(recordResource.iri()).forEach(event -> reasons.add(event.iri(), CandidateReason.SAME_FOLDER, detail));
                }
            }
        }
    }

    private void addReasonsOfDate(Reasons reasons, String definedFolderIri, String relativePath, ScannedItem item, DescribableEntityIndex entityIndex) {
        if (item == null) return;
        List<EstimatedDateDto> estimatedDates = folderItemService.getItemDetails(definedFolderIri, relativePath).estimatedDates();
        if (estimatedDates.isEmpty()) return;
        String estimatedDate = estimatedDates.get(0).date();
        DateInterval day = PartialDate.parse(estimatedDate).orElse(null);
        if (day == null) return;
        for (DescribableEntity event : entityIndex.entitiesOfLevel(DescriptionLevel.EVENT)) {
            // the event of a whole year says nothing about a day
            if (event.date() != null && event.date().overlaps(day) && !event.date().start().plusMonths(2).isBefore(event.date().end())) reasons.add(event.iri(), CandidateReason.CLOSE_DATE, estimatedDate);
        }
    }
}
