package fr.cnrs.lacito.fieldarchive.dtos.files;

import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;

import java.util.List;
import java.util.Map;
import java.util.Set;

/** Request and response bodies of the {@code /files} endpoints, and their lists of values. */
public final class FileDtos {

    private FileDtos() {}

    // =========================
    //  Defined folders
    // =========================

    public enum FolderAvailability {
        AVAILABLE,
        /** No path on this computer: a folder to locate. */
        NOT_LOCATED,
        /** The path does not exist, is not a directory, or did not answer in time (an unplugged disk). */
        NOT_FOUND,
        NOT_READABLE
    }

    /** How the six-digit dates of the file names are read. */
    public enum FileNameDateFormat { YYMMDD, DDMMYY, MMDDYY }

    /**
     * What the Files page shows of a defined folder.
     *
     * @param includedMediaKinds      empty: every kind
     * @param includedPatterns        empty: every file
     * @param areSidecarFilesIncluded the metadata files that lameta writes next to the files ({@code .meta}, {@code .session}…)
     * @param fileNameDateFormat      the order of the six-digit dates of the file names; null: such numbers are not read as dates
     */
    public record DefinedFolderSettingsDto(
            boolean isRecursive,
            Set<MediaKind> includedMediaKinds,
            List<String> includedPatterns,
            List<String> excludedPatterns,
            boolean areHiddenFilesIncluded,
            boolean areSidecarFilesIncluded,
            FileNameDateFormat fileNameDateFormat
    ) {
        public static final DefinedFolderSettingsDto DEFAULT = new DefinedFolderSettingsDto(true, Set.of(), List.of(), List.of(), false, false, null);

        public DefinedFolderSettingsDto {
            includedMediaKinds = includedMediaKinds == null ? Set.of() : Set.copyOf(includedMediaKinds);
            includedPatterns = nonBlankPatternsOf(includedPatterns);
            excludedPatterns = nonBlankPatternsOf(excludedPatterns);
        }

        private static List<String> nonBlankPatternsOf(List<String> patterns) {
            return patterns == null ? List.of() : patterns.stream().filter(pattern -> pattern != null && !pattern.isBlank()).map(String::trim).distinct().sorted().toList();
        }
    }

    /**
     * @param rootPath           the absolute path of the folder on this computer; null for a folder to locate
     * @param suggestedRootPath  a path that its data source gives, to confirm; null when none
     * @param associatedFileCount the Files of the data that are in this folder
     * @param fileCountToAssociate null until the folder is scanned
     * @param warnings           what does not prevent using the folder (it is inside another one…)
     */
    public record DefinedFolderDto(
            String iri, String name, DataSourceKind dataSourceKind, String dataSourceShortName,
            String rootPath, String suggestedRootPath, DefinedFolderSettingsDto settings,
            FolderAvailability availability, String availabilityMessage,
            int associatedFileCount, Integer fileCountToAssociate, List<String> warnings) {}

    public record CreateDefinedFolderRequest(String name, String rootPath, DefinedFolderSettingsDto settings) {}

    public record UpdateDefinedFolderRequest(String name, DefinedFolderSettingsDto settings) {}

    public record LocateDefinedFolderRequest(String rootPath) {}

    /** What a new path of a defined folder gives: how many of its associated files exist under it. */
    public record RootPathCheckDto(String rootPath, int associatedFileCount, int foundFileCount, List<String> missingFileExamples, List<String> warnings) {}

    /**
     * What keeps a relative path in a defined folder once its path and settings are deleted.
     *
     * @param importedDataSourceNames the data sources that can no longer be synchronised until the folder has a path again
     */
    public record DefinedFolderDeletionDto(int fileCount, int instantiationCount, int recordSetCount, int recordCount, int recordPartCount,
                                           List<String> importedDataSourceNames, boolean isEntityDeleted) {}

    public enum ExclusionReason {
        HIDDEN_FILE, SYSTEM_FILE, SIDECAR_FILE, EXCLUDED_PATTERN, NOT_AN_INCLUDED_PATTERN, NOT_AN_INCLUDED_MEDIA_KIND, SUBFOLDER, SYMBOLIC_LINK
    }

    public record FolderFilterPreviewRequest(String rootPath, DefinedFolderSettingsDto settings) {}

    /** The items that one rule leaves out; a folder left out is not entered, so its files are not counted. */
    public record ExcludedItemsDto(ExclusionReason reason, String pattern, int fileCount, int folderCount, List<String> examples) {}

    public record FolderFilterPreviewDto(int includedFileCount, int leftOutFileCount, int leftOutFolderCount, List<String> includedFileExamples,
                                         List<ExcludedItemsDto> excludedItems, boolean isTruncated, List<String> problems) {}

    // =========================
    //  Scans
    // =========================

    public enum FolderScanState { RUNNING, DONE, FAILED }

    /** @param finishedAt the end of the last complete scan, whose items are shown meanwhile; null when none */
    public record FolderScanDto(String definedFolderIri, FolderScanState state, int itemCount, String finishedAt, String errorMessage,
                                boolean isTruncated, List<String> problems) {}

    // =========================
    //  Items
    // =========================

    public enum FolderItemKind { FILE, FOLDER }

    public enum AssociationState { NOT_ASSOCIATED, ASSOCIATED, MISSING }

    public enum FolderItemView { TREE, LIST }

    /** What a folder is: a RecordResource (Record, RecordSet or RecordPart), or one instantiation made of all its files. */
    public enum FolderRole { RECORD_RESOURCE, INSTANTIATION }

    public enum FileIntegrity { NOT_CHECKED, UNCHANGED, ALTERED }

    /** The three levels of the description chain. */
    public enum DescriptionLevel { INSTANTIATION, RECORD_RESOURCE, EVENT }

    /** An entity of the description chain, as the Files page names it. */
    public record DescribedEntityDto(String iri, String name, DescriptionLevel level, String typeIri, String date, DataSourceKind dataSourceKind, String dataSourceShortName) {}

    /**
     * One association of a file or folder with the entity that describes it, and the chain above that entity.
     *
     * @param folderRole            folders only
     * @param fileIri               files only: the premis:File
     * @param fileRank              files only: the rank of the file among those of its instantiation, from 1
     * @param fileCount             the files of the instantiation (0 for a folder described as a RecordResource)
     * @param missingFileCount      how many of them are not on the disk (counted among the folders available)
     * @param notIncludedFileCount  a folder that is one instantiation: the files of the folder that it does not include
     */
    public record ItemAssociationDto(FolderRole folderRole, String fileIri, DescribedEntityDto describedEntity,
                                     List<DescribedEntityDto> recordResources, List<DescribedEntityDto> events,
                                     int fileRank, int fileCount, int missingFileCount, int notIncludedFileCount,
                                     DataSourceKind dataSourceKind, String dataSourceShortName) {}

    /**
     * A file or folder of a defined folder.
     *
     * @param matchingFileCount    folders only: the files inside that the current filters keep
     * @param fileCountToAssociate folders only: the files inside that have no association
     */
    public record FolderItemDto(String definedFolderIri, String relativePath, String name, FolderItemKind itemKind, MediaKind mediaKind,
                                Long sizeInBytes, String createdAt, String modifiedAt, AssociationState associationState, FileIntegrity integrity,
                                List<ItemAssociationDto> associations, int matchingFileCount, int fileCountToAssociate, boolean isRecognisedTranscription) {}

    /** The files of the defined folder by association state, whatever the other filters. */
    public record FolderItemCountsDto(int notAssociatedCount, int associatedCount, int missingCount, int totalCount) {}

    public record FolderItemPageDto(List<FolderItemDto> items, int totalCount, FolderItemCountsDto counts, Map<String, Integer> fileCountByExtension, FolderScanDto scan) {}

    // =========================
    //  Dates and details
    // =========================

    /** Where an estimated date comes from, from the most to the least reliable. */
    public enum FileDateOrigin { FILE_NAME, INSIDE_FILE, FOLDER_NAME, CREATED, MODIFIED }

    /** @param date {@code YYYY-MM-DD} */
    public record EstimatedDateDto(String date, FileDateOrigin origin) {}

    public record TechnicalPropertyDto(String label, String value) {}

    /**
     * One file or folder, for the item panel.
     *
     * @param actualPath     its path on this computer
     * @param estimatedDates best first; one per origin
     * @param isDateDoubtful the date of the name and that of the inside differ by more than one day
     */
    public record FolderItemDetailsDto(FolderItemDto item, String actualPath, List<EstimatedDateDto> estimatedDates, boolean isDateDoubtful,
                                       List<TechnicalPropertyDto> technicalProperties) {}

    /** A File or a folder of an entity, for the entity editor. */
    public record EntityFileDto(String fileIri, String name, FolderItemKind itemKind, MediaKind mediaKind, String definedFolderIri, String definedFolderName,
                                String relativePath, String actualPath, boolean isFolderAvailable, boolean isFound, Long sizeInBytes,
                                DescribedEntityDto instantiation) {}

    public record EntityFilePageDto(List<EntityFileDto> folders, List<EntityFileDto> files, int fileCount) {}
}
