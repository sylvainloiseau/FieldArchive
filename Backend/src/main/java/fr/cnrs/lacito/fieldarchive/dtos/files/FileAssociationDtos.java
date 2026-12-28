package fr.cnrs.lacito.fieldarchive.dtos.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DescribedEntityDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderRole;

import java.util.List;
import java.util.Set;

/** Request and response bodies of the changes made from the Files page. */
public final class FileAssociationDtos {

    private FileAssociationDtos() {}

    // =========================
    //  Settings of the project
    // =========================

    /** The properties that the application can write about a file by itself. */
    public enum TechnicalPropertyKind {
        ORIGINAL_NAME, SIZE, FORMAT,
        /** SHA-256: reads the whole file. */
        CHECKSUM,
        /** On the Instantiation, when the date comes from the name or the inside of its first file. */
        RECORDING_DATE,
        /** On the Instantiation: sound, moving image, still image or text. */
        REPRESENTATION_TYPE
    }

    /** The names of the entities created from a file; {@code {fileName}}, {@code {baseName}} and {@code {date}} are replaced. */
    public record NameTemplatesDto(String instantiation, String recordResource, String event) {
        public static final NameTemplatesDto DEFAULT = new NameTemplatesDto("{fileName}", "Record {baseName}", "Event resulting in {baseName}");
    }

    /**
     * The settings of the Files page that hold for the whole project.
     *
     * @param transcriptionExtensions extensions of transcription tools that the user adds to those the application knows
     * @param subtitleExtensions      the same for subtitles
     * @param transcriptionWords      words of a file name that mean "transcription", added in the same way
     */
    public record FilesSettingsDto(NameTemplatesDto nameTemplates, Set<TechnicalPropertyKind> technicalProperties, List<String> transcriptionExtensions,
                                   List<String> subtitleExtensions, List<String> transcriptionWords) {
        public static final Set<TechnicalPropertyKind> DEFAULT_TECHNICAL_PROPERTIES = Set.of(TechnicalPropertyKind.ORIGINAL_NAME, TechnicalPropertyKind.SIZE, TechnicalPropertyKind.FORMAT);
        public static final FilesSettingsDto DEFAULT = new FilesSettingsDto(NameTemplatesDto.DEFAULT, DEFAULT_TECHNICAL_PROPERTIES, List.of(), List.of(), List.of());

        public FilesSettingsDto {
            nameTemplates = nameTemplates == null ? NameTemplatesDto.DEFAULT : new NameTemplatesDto(templateOr(nameTemplates.instantiation, NameTemplatesDto.DEFAULT.instantiation),
                    templateOr(nameTemplates.recordResource, NameTemplatesDto.DEFAULT.recordResource), templateOr(nameTemplates.event, NameTemplatesDto.DEFAULT.event));
            technicalProperties = technicalProperties == null ? DEFAULT_TECHNICAL_PROPERTIES : Set.copyOf(technicalProperties);
            transcriptionExtensions = extensionsOf(transcriptionExtensions);
            subtitleExtensions = extensionsOf(subtitleExtensions);
            transcriptionWords = transcriptionWords == null ? List.of() : transcriptionWords.stream().filter(word -> word != null && !word.isBlank()).map(String::trim).distinct().sorted().toList();
        }

        private static String templateOr(String nameTemplate, String defaultNameTemplate) {
            return nameTemplate == null || nameTemplate.isBlank() ? defaultNameTemplate : nameTemplate.trim();
        }

        private static List<String> extensionsOf(List<String> extensions) {
            return extensions == null ? List.of() : extensions.stream().filter(extension -> extension != null && !extension.isBlank())
                    .map(extension -> extension.trim().toLowerCase(java.util.Locale.ROOT).replaceFirst("^\\*?\\.", "")).filter(extension -> !extension.isEmpty()).distinct().sorted().toList();
        }
    }

    /** What the application already recognises as a transcription, shown beside the user's additions. */
    public record TranscriptionVocabularyDto(List<String> transcriptionExtensions, List<String> subtitleExtensions, List<String> transcriptionWords) {}

    public record FilesSettingsAnswerDto(FilesSettingsDto settings, FilesSettingsDto defaultSettings, TranscriptionVocabularyDto knownTranscriptionVocabulary) {}

    // =========================
    //  Associating
    // =========================

    /**
     * An entity to create. Its name is filled in by the page (name templates).
     *
     * @param typeIri         null: the default of its level (Instantiation, Record, Activity)
     * @param date            events only: {@code YYYY-MM-DD}, or an EDTF date
     * @param activityTypeIri activities only; null when none
     */
    public record NewEntityDto(String typeIri, String name, String date, String activityTypeIri) {}

    /** An existing entity or a new one: exactly one of the two. */
    public record EntityChoiceDto(String existingIri, NewEntityDto newEntity) {
        public static EntityChoiceDto existing(String iri) {
            return new EntityChoiceDto(iri, null);
        }

        public static EntityChoiceDto create(NewEntityDto newEntity) {
            return new EntityChoiceDto(null, newEntity);
        }
    }

    /**
     * Associates files, or a folder, with an entity of the description chain, whose levels are created if asked.
     *
     * @param relativePaths                several files are Files of the same Instantiation; a folder is a single path
     * @param folderRole                   null for files
     * @param excludedRelativePaths        a folder that is one instantiation: its files left out
     * @param instantiation                required, except for a folder described as a RecordResource (Record, RecordSet or RecordPart)
     * @param recordResource               null: none, or those that the existing Instantiation has already
     * @param includedInRecordSetIri       the record set (or the Record, for a RecordPart) that contains the record resource
     * @param eventLinkPropertyIri         null: {@code rico:documents} for an Activity, else {@code rico:resultsOrResultedFrom}
     * @param areAlreadyIncludedFilesMoved a file of another Instantiation leaves it; otherwise it is refused (409)
     * @param isTranscription              the record resource gets the documentary form type "Transcription"
     * @param transcribedRecordResourceIri the Record of the recording, linked to that of the transcription
     * @param transcribedRecording         the recording itself, when it is not described yet: associated in the same change
     */
    public record FileAssociationRequest(String definedFolderIri, List<String> relativePaths, FolderRole folderRole, List<String> excludedRelativePaths,
                                         EntityChoiceDto instantiation, EntityChoiceDto recordResource, String includedInRecordSetIri,
                                         EntityChoiceDto event, String eventLinkPropertyIri, boolean areAlreadyIncludedFilesMoved,
                                         boolean isTranscription, String transcribedRecordResourceIri, FileAssociationRequest transcribedRecording) {}

    /** What one Instantiation, or one folder, of a change becomes: its files and its chain. New entities have no IRI in a dry run. */
    public record AssociationOutcomeDto(String definedFolderIri, List<String> relativePaths, FolderRole folderRole, int fileCount, DescribedEntityDto instantiation,
                                        DescribedEntityDto recordResource, DescribedEntityDto containingRecordResource, DescribedEntityDto event) {}

    /**
     * @param changeId            to undo the change; null for a dry run, or when nothing was written
     * @param createdEntities     the entities of the description chain only: neither the Files nor their locations
     * @param associatedFileCount the files that are new in their Instantiation
     * @param identicalCopyCount  how many of them were added as a second location of a File with the same content
     */
    public record FileAssociationResultDto(String changeId, List<AssociationOutcomeDto> outcomes, List<DescribedEntityDto> createdEntities,
                                           int associatedFileCount, int movedFileCount, int identicalCopyCount, int associatedFolderCount, List<String> warnings) {}

    /**
     * What removing an association does.
     *
     * @param keptDescribedFileCount the Files kept because the user described them
     */
    public record AssociationRemovalResultDto(String changeId, List<DescribedEntityDto> entities, int removedFileCount, int removedFolderCount,
                                              int deletedFileEntityCount, int keptDescribedFileCount) {}

    // =========================
    //  Relinking
    // =========================

    /** @param newDefinedFolderIri null: the same defined folder */
    public record RelinkRequest(String definedFolderIri, String relativePath, String newDefinedFolderIri, String newRelativePath) {}

    /** @param foundFileCount how many of the paths exist at their new place, among {@code pathCount} */
    public record RelinkResultDto(String changeId, int pathCount, int foundFileCount, List<String> missingPathExamples, List<String> warnings) {}

    /** Why a file found elsewhere may be the missing one. */
    public enum RelinkReason { SAME_CONTENT, SAME_NAME_AND_SIZE, SAME_NAME, SAME_FOLDER_CONTENT }

    public record RelinkCandidateDto(String definedFolderIri, String relativePath, Long sizeInBytes, String modifiedAt, RelinkReason reason, boolean isAlreadyAssociated) {}

    // =========================
    //  Technical properties and verification
    // =========================

    public record TechnicalPropertiesUpdateRequest(String definedFolderIri, List<String> relativePaths) {}

    /** @param skippedPaths the files that are missing or not associated */
    public record TechnicalPropertiesUpdateDto(String changeId, int updatedFileCount, List<String> skippedPaths) {}

    public enum FileVerificationState { RUNNING, DONE, CANCELLED, FAILED }

    /**
     * The comparison of the files of a defined folder with their recorded size and checksum.
     *
     * @param fileCount                the files to check
     * @param withoutChecksumFileCount the files checked on their size only, no checksum being recorded
     */
    public record FileVerificationDto(String definedFolderIri, FileVerificationState state, int fileCount, int checkedFileCount, long totalSizeInBytes, long readSizeInBytes,
                                      List<String> alteredRelativePaths, List<String> missingRelativePaths, int withoutChecksumFileCount, String startedAt, String finishedAt,
                                      String errorMessage) {}

    // =========================
    //  Proposals and several files at once
    // =========================

    /** A file of a folder to describe as one instantiation. @param reasonLeftOut null when the file is proposed */
    public record ProposedFolderFileDto(String relativePath, Long sizeInBytes, String reasonLeftOut) {}

    /** @param folderRole a folder only; null: the likely one */
    public record AssociationProposalRequest(String definedFolderIri, List<String> relativePaths, FolderRole folderRole) {}

    /**
     * A request already filled in for a file or folder: what "Create all" sends, and what the dialog shows.
     *
     * @param referencedEntities         the existing entities that the request names
     * @param isOneInstantiationLikely   a folder of numbered images, or the card of a camera
     * @param filesOfFolder              a folder that is one instantiation: the files it would have
     * @param transcribedRecordingName   the recording that the file transcribes; null for another file
     */
    public record AssociationProposalDto(FileAssociationRequest request, List<DescribedEntityDto> referencedEntities, List<FileDtos.EstimatedDateDto> estimatedDates,
                                         boolean isDateDoubtful, boolean isOneInstantiationLikely, List<ProposedFolderFileDto> filesOfFolder, String transcribedRecordingName) {}

    public enum InstantiationGrouping { ONE_PER_FILE, ONE_FOR_ALL }

    public enum RecordGrouping { PER_INSTANTIATION, PER_BASE_NAME, ONE_FOR_ALL }

    public enum EventGrouping { PER_RECORD, PER_FOLDER, ONE_FOR_ALL, EXISTING, NONE }

    /**
     * How several files are described together.
     *
     * @param areSplitRecordingsGrouped   the parts of a split recording are one instantiation
     * @param isFolderLinked              one instantiation for all the files of a folder: linked to the folder too
     * @param areTranscriptionsGrouped    the transcriptions of one recording are instantiations of one Record
     * @param existingEventIri            with {@code EXISTING}
     * @param areAlreadyIncludedFilesMoved files that have an instantiation leave it; otherwise they are skipped
     */
    public record GroupingOptionsDto(InstantiationGrouping instantiationGrouping, boolean areSplitRecordingsGrouped, boolean isFolderLinked, RecordGrouping recordGrouping,
                                     boolean areTranscriptionsGrouped, EventGrouping eventGrouping, String existingEventIri, String eventLinkPropertyIri,
                                     boolean areAlreadyIncludedFilesMoved) {
        public static final GroupingOptionsDto DEFAULT = new GroupingOptionsDto(InstantiationGrouping.ONE_PER_FILE, true, false, RecordGrouping.PER_BASE_NAME, true,
                EventGrouping.PER_FOLDER, null, null, false);
    }

    /** @param relativePaths files and folders; a folder means the files inside it */
    public record DescribeTogetherRequest(String definedFolderIri, List<String> relativePaths, GroupingOptionsDto options) {}

    // =========================
    //  Candidates and sure suggestions
    // =========================

    /** @param detail completes the reason: the file or the date that explains it; null when none */
    public record CandidateReasonDto(CandidateReason reason, String detail) {}

    /**
     * An entity proposed for a file or folder, with the chain above it.
     *
     * @param fileCount the files that an Instantiation has already
     */
    public record DescriptionCandidateDto(DescribedEntityDto entity, List<DescribedEntityDto> recordResources, List<DescribedEntityDto> events,
                                          List<CandidateReasonDto> reasons, double score, int fileCount) {}

    public enum SureSuggestionKind { SAME_PATH, SAME_LOCATION, SPLIT_RECORDING, TRANSCRIPTION }

    /**
     * Files whose description is not ambiguous.
     *
     * @param suggestionId  its kind and its first path: the same as long as nothing changes
     * @param entity        the entity that gets the files; null when it is created
     * @param recordingName a transcription: its recording
     */
    public record SureSuggestionDto(String suggestionId, SureSuggestionKind kind, String definedFolderIri, List<String> relativePaths, DescribedEntityDto entity,
                                    String recordingName, String explanation) {}

    public record AcceptSureSuggestionsRequest(String definedFolderIri, List<String> suggestionIds) {}

    // =========================
    //  Entities without file
    // =========================

    public record FileCandidateDto(String definedFolderIri, String definedFolderName, String relativePath, CandidateReason reason, boolean isAlreadyAssociated) {}

    public record EntityWithoutFileDto(DescribedEntityDto entity, List<DescribedEntityDto> recordResources, List<DescribedEntityDto> events, List<FileCandidateDto> fileCandidates) {}

    public record EntityWithoutFilePageDto(List<EntityWithoutFileDto> entities, int totalCount) {}
}
