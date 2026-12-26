package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FolderAssociation;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.LocationReference;
import fr.cnrs.lacito.fieldarchive.services.files.FolderItemQuery.SortKey;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.properties.EmbeddedMetadataReader;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionFileRecognizer;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionFileRecognizer.TranscriptionCertainty;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService;
import fr.cnrs.lacito.fieldarchive.utils.NaturalOrder;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.time.LocalDate;
import java.util.*;

/** The files and folders of a defined folder as the Files page lists them: the snapshot of the disk with the associations of the data. */
@Service
public class FolderItemService {

    private static final Comparator<ScannedItem> BY_PATH = Comparator.comparing(ScannedItem::relativePath, FolderItemService::comparePaths);
    private static final int MAXIMUM_FILE_COUNT_OF_RECORD_RESOURCE = 5;

    private final DefinedFolderStore definedFolderStore;
    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;
    private final EmbeddedMetadataReader embeddedMetadataReader;
    private final TranscriptionService transcriptionService;

    public FolderItemService(DefinedFolderStore definedFolderStore, FileIndexService fileIndexService, FolderScanService folderScanService,
                             EmbeddedMetadataReader embeddedMetadataReader, TranscriptionService transcriptionService) {
        this.definedFolderStore = definedFolderStore;
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
        this.embeddedMetadataReader = embeddedMetadataReader;
        this.transcriptionService = transcriptionService;
    }

    /** Segment by segment, in natural order: a folder comes just before its content. */
    private static int comparePaths(String pathA, String pathB) {
        String[] segmentsA = pathA.split("/");
        String[] segmentsB = pathB.split("/");
        for (int index = 0; index < Math.min(segmentsA.length, segmentsB.length); index++) {
            int comparison = NaturalOrder.compare(segmentsA[index], segmentsB[index]);
            if (comparison != 0) return comparison;
        }
        return Integer.compare(segmentsA.length, segmentsB.length);
    }

    // =========================
    //  Scans
    // =========================

    public FolderScanDto startScan(String definedFolderIri) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        if (definedFolder.rootPath() == null) throw new ConflictException("This folder has no path on this computer yet: choose it in the files settings.");
        return folderScanService.startScan(definedFolder);
    }

    /** The state of the latest scan; a folder never scanned is scanned now. */
    public FolderScanDto getOrStartScan(String definedFolderIri) {
        FolderScanDto scan = folderScanService.scanOf(definedFolderIri);
        return scan == null ? startScan(definedFolderIri) : scan;
    }

    // =========================
    //  The page
    // =========================

    /** What one request reads once: the snapshot, the indexes, the presence of the files. */
    private final class PageContext {
        final String definedFolderIri;
        final FolderSnapshot snapshot;
        final FileAssociationIndex associationIndex;
        final FilePresence filePresence;
        final ItemAssociationReader itemAssociationReader;
        final TranscriptionFileRecognizer transcriptionFileRecognizer = new TranscriptionFileRecognizer(transcriptionService.currentVocabulary());
        private final Map<String, List<ItemAssociationDto>> associationsByRelativePath = new HashMap<>();

        PageContext(String definedFolderIri, FolderSnapshot snapshot, FileIndexService.FileIndexes indexes) {
            this.definedFolderIri = definedFolderIri;
            this.snapshot = snapshot;
            this.associationIndex = indexes.associations();
            this.filePresence = new FilePresence(associationIndex, folderScanService);
            this.itemAssociationReader = new ItemAssociationReader(indexes, filePresence);
        }

        AssociationState stateOf(ScannedItem item) {
            boolean isAssociated = item.isFolder() ? !associationIndex.folderAssociationsAt(definedFolderIri, item.relativePath()).isEmpty()
                    : associationIndex.isFileAssociated(definedFolderIri, item.relativePath());
            return isAssociated ? AssociationState.ASSOCIATED : AssociationState.NOT_ASSOCIATED;
        }

        List<ItemAssociationDto> associationsOf(ScannedItem item) {
            return associationsByRelativePath.computeIfAbsent(item.relativePath(), absentPath -> item.isFolder()
                    ? itemAssociationReader.associationsOfFolder(definedFolderIri, item.relativePath(), snapshot)
                    : itemAssociationReader.associationsOfFile(definedFolderIri, item.relativePath()));
        }

        FolderItemDto toDto(ScannedItem item, int matchingFileCount, int fileCountToAssociate) {
            return new FolderItemDto(definedFolderIri, item.relativePath(), item.name(), item.isFolder() ? FolderItemKind.FOLDER : FolderItemKind.FILE,
                    item.isFolder() ? null : MediaKind.ofFileName(item.name()), item.isFolder() ? null : item.sizeInBytes(), item.createdAt().toString(), item.modifiedAt().toString(),
                    stateOf(item), item.isFolder() ? null : integrityOf(item), associationsOf(item), matchingFileCount, fileCountToAssociate, !item.isFolder() && isTranscriptionByItsName(item.name()));
        }

        /** Without opening the file: a list shows hundreds of them. */
        private boolean isTranscriptionByItsName(String fileName) {
            TranscriptionCertainty certainty = transcriptionFileRecognizer.recognizeByName(fileName);
            return certainty != null && certainty != TranscriptionCertainty.POSSIBLE;
        }

        private FileIntegrity integrityOf(ScannedItem item) {
            for (FileEntity file : associationIndex.filesAt(definedFolderIri, item.relativePath())) {
                if (file.sizeInBytes != null && file.sizeInBytes != item.sizeInBytes()) return FileIntegrity.ALTERED;
            }
            return FileIntegrity.NOT_CHECKED;
        }
    }

    private PageContext pageContextOf(String definedFolderIri, FolderSnapshot snapshot) {
        return new PageContext(definedFolderIri, snapshot, fileIndexService.currentIndexes());
    }

    /** One page of items; empty while the first scan of the folder runs. */
    public FolderItemPageDto listItems(FolderItemQuery query) {
        definedFolderStore.getDefinedFolder(query.definedFolderIri());
        FolderScanDto scan = getOrStartScan(query.definedFolderIri());
        FolderSnapshot snapshot = folderScanService.snapshotOf(query.definedFolderIri());
        if (snapshot == null) return new FolderItemPageDto(List.of(), 0, new FolderItemCountsDto(0, 0, 0, 0), Map.of(), scan);

        PageContext context = pageContextOf(query.definedFolderIri(), snapshot);
        Map<String, FolderItemDto> missingItemByRelativePath = missingItemsOf(context);
        List<FolderItemDto> items;
        if (query.associationState() == AssociationState.MISSING) {
            items = missingItemsToShow(query, missingItemByRelativePath);
        } else {
            items = presentItemsToShow(query, context);
        }
        int offset = query.offset() == null ? 0 : Math.max(0, query.offset());
        int limit = query.limit() == null ? FolderItemQuery.DEFAULT_LIMIT : Math.min(Math.max(1, query.limit()), FolderItemQuery.MAXIMUM_LIMIT);
        return new FolderItemPageDto(items.stream().skip(offset).limit(limit).toList(), items.size(), countsOf(query, context, missingItemByRelativePath),
                fileCountByExtensionOf(snapshot), scan);
    }

    /** Folders are counted only when the filter is set to folders: otherwise every subfolder would look like work to do. */
    private static FolderItemCountsDto countsOf(FolderItemQuery query, PageContext context, Map<String, FolderItemDto> missingItemByRelativePath) {
        boolean areFoldersCounted = query.itemKind() == FolderItemKind.FOLDER;
        int associatedCount = 0;
        int notAssociatedCount = 0;
        for (ScannedItem item : context.snapshot.items()) {
            if (item.isFolder() != areFoldersCounted) continue;
            if (context.stateOf(item) == AssociationState.ASSOCIATED) associatedCount++;
            else notAssociatedCount++;
        }
        int missingCount = (int) missingItemByRelativePath.values().stream()
                .filter(item -> areFoldersCounted ? item.itemKind() == FolderItemKind.FOLDER && !item.associations().isEmpty() : item.itemKind() == FolderItemKind.FILE).count();
        return new FolderItemCountsDto(notAssociatedCount, associatedCount, missingCount, associatedCount + notAssociatedCount);
    }

    private static Map<String, Integer> fileCountByExtensionOf(FolderSnapshot snapshot) {
        Map<String, Integer> fileCountByExtension = new TreeMap<>();
        for (ScannedItem file : snapshot.files()) {
            String extension = FileNames.extensionOf(file.name());
            if (!extension.isEmpty()) fileCountByExtension.merge(extension, 1, Integer::sum);
        }
        return fileCountByExtension;
    }

    private static List<FolderItemDto> presentItemsToShow(FolderItemQuery query, PageContext context) {
        String nameText = query.nameText() == null || query.nameText().isBlank() ? null : query.nameText().trim();
        FilePatternMatcher namePatternMatcher = nameText != null && (nameText.contains("*") || nameText.contains("?")) ? new FilePatternMatcher(nameText) : null;
        String foldedNameText = nameText == null || namePatternMatcher != null ? null : TextNormalizer.fold(nameText);

        List<ScannedItem> matchingItems = new ArrayList<>();
        Set<String> matchingPaths = new HashSet<>();
        Map<String, Integer> matchingFileCountByFolder = new HashMap<>();
        Map<String, Integer> fileCountToAssociateByFolder = new HashMap<>();
        for (ScannedItem item : context.snapshot.items()) {
            boolean isKindKept = query.itemKind() == null || (query.itemKind() == FolderItemKind.FOLDER) == item.isFolder();
            AssociationState state = context.stateOf(item);
            boolean isMatching = isKindKept && (query.associationState() == null || query.associationState() == state) && query.matchesAttributes(item, namePatternMatcher, foldedNameText);
            // in "files and folders", a folder without association is not work to do by itself
            boolean isCounted = isMatching && (!item.isFolder() || query.itemKind() == FolderItemKind.FOLDER);
            if (isMatching) {
                matchingItems.add(item);
                matchingPaths.add(item.relativePath());
            }
            boolean isFileToAssociate = !item.isFolder() && state == AssociationState.NOT_ASSOCIATED;
            if (!isCounted && !isFileToAssociate) continue;
            for (String folder = RelativePath.parentOf(item.relativePath()); folder != null; folder = RelativePath.parentOf(folder)) {
                if (isCounted) matchingFileCountByFolder.merge(folder, 1, Integer::sum);
                if (isFileToAssociate) fileCountToAssociateByFolder.merge(folder, 1, Integer::sum);
            }
        }

        List<ScannedItem> itemsToShow;
        if (query.view() == FolderItemView.LIST) {
            itemsToShow = matchingItems;
        } else {
            String parentRelativePath = query.parentRelativePath() == null ? "" : RelativePath.normalize(query.parentRelativePath());
            // a folder is shown for its content, or for itself when it is associated or looked for by name
            itemsToShow = new ArrayList<>(context.snapshot.itemsIn(parentRelativePath).stream().filter(item -> !query.hasFilter()
                    || (item.isFolder() ? matchingFileCountByFolder.containsKey(item.relativePath())
                                          || matchingPaths.contains(item.relativePath()) && (query.itemKind() == FolderItemKind.FOLDER || nameText != null || query.associationState() == AssociationState.ASSOCIATED)
                                        : matchingPaths.contains(item.relativePath()))).toList());
        }
        itemsToShow.sort(comparatorOf(query, context));
        return itemsToShow.stream().map(item -> context.toDto(item, matchingFileCountByFolder.getOrDefault(item.relativePath(), 0),
                fileCountToAssociateByFolder.getOrDefault(item.relativePath(), 0))).toList();
    }

    private static Comparator<ScannedItem> comparatorOf(FolderItemQuery query, PageContext context) {
        SortKey sortKey = query.sortBy() == null ? SortKey.NAME : query.sortBy();
        boolean isTree = query.view() != FolderItemView.LIST;
        Comparator<ScannedItem> comparator = switch (sortKey) {
            case NAME -> isTree || query.sortBy() == null ? BY_PATH : Comparator.comparing(ScannedItem::name, NaturalOrder.COMPARATOR);
            case DESCRIBED_BY -> Comparator.comparing(item -> context.associationsOf(item).isEmpty() ? null : context.associationsOf(item).get(0).describedEntity().name(),
                    Comparator.nullsLast(NaturalOrder.COMPARATOR));
            case KIND -> Comparator.comparing(item -> item.isFolder() ? "" : MediaKind.ofFileName(item.name()).name() + " " + FileNames.extensionOf(item.name()));
            case SIZE -> Comparator.comparingLong(ScannedItem::sizeInBytes);
            case CREATED -> Comparator.comparing(ScannedItem::createdAt);
            case MODIFIED -> Comparator.comparing(ScannedItem::modifiedAt);
        };
        if (Boolean.TRUE.equals(query.isDescending())) comparator = comparator.reversed();
        comparator = comparator.thenComparing(BY_PATH);
        return isTree ? Comparator.comparing((ScannedItem item) -> !item.isFolder()).thenComparing(comparator) : comparator;
    }

    // =========================
    //  Missing files
    // =========================

    /** The associated files and folders of this defined folder that are not on the disk, and the missing folders above them. */
    private Map<String, FolderItemDto> missingItemsOf(PageContext context) {
        Map<String, FolderItemDto> missingItemByRelativePath = new TreeMap<>(FolderItemService::comparePaths);
        if (!context.filePresence.isFolderAvailable(context.definedFolderIri)) return missingItemByRelativePath;
        for (FileEntity file : context.associationIndex.files()) {
            if (!file.isIncluded()) continue;
            List<String> relativePaths = relativePathsIn(context, file.locations);
            if (relativePaths.isEmpty() || !context.filePresence.isMissing(file)) continue;
            for (String relativePath : relativePaths) {
                missingItemByRelativePath.put(relativePath, new FolderItemDto(context.definedFolderIri, relativePath, RelativePath.nameOf(relativePath), FolderItemKind.FILE,
                        MediaKind.ofFileName(relativePath), file.sizeInBytes, null, null, AssociationState.MISSING, null,
                        context.itemAssociationReader.associationsOfFile(context.definedFolderIri, relativePath), 0, 0, false));
            }
        }
        Set<String> missingFolders = new HashSet<>();
        for (FolderAssociation folderAssociation : context.associationIndex.folderAssociations()) {
            String relativePath = context.associationIndex.relativePathIn(context.definedFolderIri, folderAssociation.location());
            if (relativePath != null && !relativePath.isEmpty() && context.filePresence.isMissing(folderAssociation.location())) missingFolders.add(relativePath);
        }
        for (String relativePath : missingItemByRelativePath.keySet()) {
            for (String folder = RelativePath.parentOf(relativePath); folder != null && !folder.isEmpty() && !missingFolders.contains(folder)
                    && !context.filePresence.isOnDisk(new LocationReference(null, context.definedFolderIri, folder)); folder = RelativePath.parentOf(folder)) {
                missingFolders.add(folder);
            }
        }
        for (String folder : missingFolders) {
            int missingFileCount = (int) missingItemByRelativePath.values().stream()
                    .filter(item -> item.itemKind() == FolderItemKind.FILE && RelativePath.isInside(item.relativePath(), folder)).count();
            missingItemByRelativePath.put(folder, new FolderItemDto(context.definedFolderIri, folder, RelativePath.nameOf(folder), FolderItemKind.FOLDER, null, null, null, null,
                    AssociationState.MISSING, null, context.itemAssociationReader.associationsOfFolder(context.definedFolderIri, folder, null), missingFileCount, 0, false));
        }
        return missingItemByRelativePath;
    }

    private static List<String> relativePathsIn(PageContext context, List<LocationReference> locations) {
        return locations.stream().map(location -> context.associationIndex.relativePathIn(context.definedFolderIri, location)).filter(Objects::nonNull).distinct().toList();
    }

    /** The files of a missing folder are under one line; the list gives them all. */
    private static List<FolderItemDto> missingItemsToShow(FolderItemQuery query, Map<String, FolderItemDto> missingItemByRelativePath) {
        String foldedNameText = query.nameText() == null || query.nameText().isBlank() ? null : TextNormalizer.fold(query.nameText().trim());
        boolean isTopLevel = query.parentRelativePath() == null || query.parentRelativePath().isEmpty();
        return missingItemByRelativePath.values().stream().filter(item -> {
            if (foldedNameText != null) return item.itemKind() == FolderItemKind.FILE && TextNormalizer.fold(item.name()).contains(foldedNameText);
            if (query.itemKind() != null && query.itemKind() != item.itemKind() && query.view() == FolderItemView.LIST) return false;
            if (query.view() == FolderItemView.LIST) return item.itemKind() == FolderItemKind.FILE || !item.associations().isEmpty();
            String parent = RelativePath.parentOf(item.relativePath());
            return isTopLevel ? !missingItemByRelativePath.containsKey(parent) : query.parentRelativePath().equals(parent);
        }).toList();
    }

    // =========================
    //  One item
    // =========================

    /** One file or folder, for the item panel; a file is opened to read its date and its technical properties. */
    public FolderItemDetailsDto getItemDetails(String definedFolderIri, String relativePath) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        String normalizedPath = RelativePath.normalize(relativePath == null ? "" : relativePath);
        FolderSnapshot snapshot = folderScanService.snapshotOf(definedFolderIri);
        PageContext context = pageContextOf(definedFolderIri, snapshot);
        ScannedItem item = findItem(definedFolder, snapshot, normalizedPath);
        if (item == null) {
            FolderItemDto missingItem = missingItemsOf(context).get(normalizedPath);
            if (missingItem == null) throw new NotFoundException("\"" + normalizedPath + "\" is not in " + definedFolder.name() + ".");
            return new FolderItemDetailsDto(missingItem, null, List.of(), false, List.of());
        }
        int fileCountInside = item.isFolder() && snapshot != null ? snapshot.filesInside(normalizedPath).size() : 0;
        int fileCountToAssociate = !item.isFolder() || snapshot == null ? 0 : (int) snapshot.filesInside(normalizedPath).stream()
                .filter(file -> !context.associationIndex.isFileAssociated(definedFolderIri, file.relativePath())).count();
        FolderItemDto itemDto = context.toDto(item, fileCountInside, fileCountToAssociate);
        EmbeddedMetadataReader.EmbeddedMetadata metadata = item.isFolder() ? null : embeddedMetadataReader.read(item.pathOnDisk());
        List<EstimatedDateDto> estimatedDates = estimatedDatesOf(definedFolder, item, metadata);
        List<TechnicalPropertyDto> technicalProperties = new ArrayList<>();
        if (metadata != null) {
            if (metadata.mimeType() != null) technicalProperties.add(new TechnicalPropertyDto("Format", metadata.mimeType()));
            technicalProperties.addAll(metadata.technicalProperties());
        }
        return new FolderItemDetailsDto(itemDto, FileAssociationIndex.actualPath(definedFolder.rootPath(), RelativePath.childOf("", normalizedPath)), estimatedDates,
                FileDateEstimator.isDoubtful(estimatedDates), technicalProperties);
    }

    /** The item as last scanned, else as it is on the disk now (left out by the filters, or added since); null when it is not there. */
    public ScannedItem findItem(StoredDefinedFolder definedFolder, FolderSnapshot snapshot, String relativePath) {
        ScannedItem scannedItem = snapshot == null ? null : snapshot.itemAt(relativePath);
        if (scannedItem != null || definedFolder.rootPath() == null) return scannedItem;
        Path pathOnDisk = DiskPaths.findOnDisk(definedFolder.rootPath(), relativePath);
        if (pathOnDisk == null) return null;
        try {
            var attributes = java.nio.file.Files.readAttributes(pathOnDisk, java.nio.file.attribute.BasicFileAttributes.class);
            return new ScannedItem(relativePath, attributes.isDirectory(), attributes.isDirectory() ? 0 : attributes.size(), attributes.creationTime().toInstant(),
                    attributes.lastModifiedTime().toInstant(), pathOnDisk);
        } catch (java.io.IOException e) {
            throw new BadRequestException("\"" + relativePath + "\" cannot be read: " + FolderScanner.describe(e) + ".");
        }
    }

    static List<EstimatedDateDto> estimatedDatesOf(StoredDefinedFolder definedFolder, ScannedItem item, EmbeddedMetadataReader.EmbeddedMetadata metadata) {
        LocalDate dateInside = metadata == null ? null : metadata.date();
        List<EstimatedDateDto> estimatedDates = FileDateEstimator.estimatedDatesOf(item.relativePath(), dateInside, item.createdAt(), item.modifiedAt(), definedFolder.settings().fileNameDateFormat());
        // the own name of a folder is its folder name
        return !item.isFolder() ? estimatedDates : estimatedDates.stream()
                .map(date -> date.origin() == FileDateOrigin.FILE_NAME ? new EstimatedDateDto(date.date(), FileDateOrigin.FOLDER_NAME) : date).toList();
    }

    // =========================
    //  The files of an entity
    // =========================

    /**
     * The folders and files of an entity, for the entity editor: those of an Instantiation; the folder of a record
     * resource and the first files of its Instantiations; a File itself. Paged for an Instantiation.
     */
    public EntityFilePageDto listFilesOfEntity(String entityIri, int offset, int limit) {
        if (entityIri == null || entityIri.isBlank()) throw new BadRequestException("The IRI of the entity is missing.");
        IRI entity = SimpleValueFactory.getInstance().createIRI(entityIri);
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        FileAssociationIndex associationIndex = indexes.associations();
        FilePresence filePresence = new FilePresence(associationIndex, folderScanService);
        ItemAssociationReader itemAssociationReader = new ItemAssociationReader(indexes, filePresence);

        List<EntityFileDto> folders = new ArrayList<>();
        for (FolderAssociation folderAssociation : associationIndex.folderAssociationsOf(entity)) {
            LocationReference location = folderAssociation.location();
            String name = location.relativePath().isEmpty() ? definedFolderNameOf(associationIndex, location) : RelativePath.nameOf(location.relativePath());
            folders.add(toEntityFileDto(null, name, FolderItemKind.FOLDER, location, null, associationIndex, filePresence, null));
        }

        FileEntity fileItself = associationIndex.fileOf(entity);
        List<EntityFileDto> files = new ArrayList<>();
        int fileCount;
        if (fileItself != null) {
            DescribedEntityDto instantiation = fileItself.inclusions.isEmpty() ? null
                    : itemAssociationReader.describedEntityOf(fileItself.inclusions.get(0).instantiation(), DescriptionLevel.INSTANTIATION);
            for (LocationReference location : fileItself.locations) files.add(fileDtoOf(fileItself, location, associationIndex, filePresence, instantiation));
            fileCount = files.size();
        } else {
            DescribableEntityIndex.DescribableEntity describableEntity = indexes.describableEntities().entityOf(entity);
            boolean isRecordResource = describableEntity != null && describableEntity.level() == DescriptionLevel.RECORD_RESOURCE;
            record FileOfInstantiation(FileEntity file, IRI instantiation) {}
            List<FileOfInstantiation> filesOfEntity = isRecordResource
                    ? indexes.describableEntities().instantiationsOfRecordResource(entity).stream()
                        .flatMap(instantiation -> associationIndex.filesOfInstantiation(instantiation.iri()).stream().map(file -> new FileOfInstantiation(file, instantiation.iri()))).toList()
                    : associationIndex.filesOfInstantiation(entity).stream().map(file -> new FileOfInstantiation(file, entity)).toList();
            fileCount = filesOfEntity.size();
            filesOfEntity.stream().skip(Math.max(0, offset)).limit(isRecordResource ? MAXIMUM_FILE_COUNT_OF_RECORD_RESOURCE : Math.min(Math.max(1, limit), 500)).forEach(fileOfInstantiation -> {
                FileEntity file = fileOfInstantiation.file();
                DescribedEntityDto instantiation = isRecordResource ? itemAssociationReader.describedEntityOf(fileOfInstantiation.instantiation(), DescriptionLevel.INSTANTIATION) : null;
                // the location that is on the disk, when there are several
                LocationReference location = file.locations.stream().filter(filePresence::isOnDisk).findFirst().orElse(file.locations.isEmpty() ? null : file.locations.get(0));
                files.add(fileDtoOf(file, location, associationIndex, filePresence, instantiation));
            });
        }
        return new EntityFilePageDto(folders, files, fileCount);
    }

    private static EntityFileDto fileDtoOf(FileEntity file, LocationReference location, FileAssociationIndex associationIndex, FilePresence filePresence, DescribedEntityDto instantiation) {
        return toEntityFileDto(file.iri.stringValue(), file.displayName(), FolderItemKind.FILE, location, file.sizeInBytes, associationIndex, filePresence, instantiation);
    }

    private static EntityFileDto toEntityFileDto(String fileIri, String name, FolderItemKind itemKind, LocationReference location, Long sizeInBytes,
                                                 FileAssociationIndex associationIndex, FilePresence filePresence, DescribedEntityDto instantiation) {
        MediaKind mediaKind = itemKind == FolderItemKind.FILE ? MediaKind.ofFileName(name) : null;
        if (location == null) return new EntityFileDto(fileIri, name, itemKind, mediaKind, null, null, null, null, false, false, sizeInBytes, instantiation);
        boolean isFound = filePresence.isOnDisk(location);
        return new EntityFileDto(fileIri, name, itemKind, mediaKind, location.definedFolderIri(), definedFolderNameOf(associationIndex, location), location.relativePath(),
                isFound ? associationIndex.actualPathOf(location.definedFolderIri(), location.relativePath()) : null, filePresence.isFolderAvailable(location.definedFolderIri()), isFound,
                sizeInBytes, instantiation);
    }

    private static String definedFolderNameOf(FileAssociationIndex associationIndex, LocationReference location) {
        return associationIndex.definedFolderByIri().get(location.definedFolderIri()).name();
    }
}
