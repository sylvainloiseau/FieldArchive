package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.InternalDataBookkeeping;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FolderAssociation;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.LocationReference;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.DCTERMS;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Path;
import java.util.*;

/** The defined folders of the project, as the Files page and its settings page list and change them. */
@Service
public class DefinedFolderService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final int MAXIMUM_EXAMPLE_COUNT = 5;
    /** The preview of unsaved settings stops earlier than a scan: it answers while the user types. */
    private static final int MAXIMUM_PREVIEW_ITEM_COUNT = 50_000;

    private final DefinedFolderStore definedFolderStore;
    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;
    private final DataSourceService dataSourceService;
    private final RdfEntityService rdfEntityService;
    private final OntologyService ontologyService;
    private final InternalDataBookkeeping internalDataBookkeeping;
    private final ApplicationEventPublisher applicationEventPublisher;

    public DefinedFolderService(DefinedFolderStore definedFolderStore, FileIndexService fileIndexService, FolderScanService folderScanService,
                                DataSourceService dataSourceService, RdfEntityService rdfEntityService, OntologyService ontologyService,
                                InternalDataBookkeeping internalDataBookkeeping, ApplicationEventPublisher applicationEventPublisher) {
        this.definedFolderStore = definedFolderStore;
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
        this.dataSourceService = dataSourceService;
        this.rdfEntityService = rdfEntityService;
        this.ontologyService = ontologyService;
        this.internalDataBookkeeping = internalDataBookkeeping;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    // =========================
    //  Reading
    // =========================

    /** The folders to locate first, then by name. */
    public List<DefinedFolderDto> listDefinedFolders() {
        List<StoredDefinedFolder> definedFolders = definedFolderStore.listDefinedFolders();
        FileAssociationIndex associationIndex = fileIndexService.currentIndexes().associations();
        // each check can wait for a disconnected drive: all at once
        return definedFolders.parallelStream().map(definedFolder -> toDto(definedFolder, definedFolders, associationIndex))
                .sorted(Comparator.comparing(definedFolder -> definedFolder.availability() != FolderAvailability.NOT_LOCATED)).toList();
    }

    public DefinedFolderDto getDefinedFolder(String definedFolderIri) {
        return toDto(definedFolderStore.getDefinedFolder(definedFolderIri), definedFolderStore.listDefinedFolders(), fileIndexService.currentIndexes().associations());
    }

    private DefinedFolderDto toDto(StoredDefinedFolder definedFolder, List<StoredDefinedFolder> allDefinedFolders, FileAssociationIndex associationIndex) {
        String definedFolderIri = definedFolder.iri().stringValue();
        FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(definedFolder.rootPath());
        FolderSnapshot snapshot = folderScanService.snapshotOf(definedFolderIri);
        Integer fileCountToAssociate = snapshot == null ? null
                : (int) snapshot.files().stream().filter(file -> !associationIndex.isFileAssociated(definedFolderIri, file.relativePath())).count();
        return new DefinedFolderDto(definedFolderIri, definedFolder.name(), definedFolder.dataSourceKind(), definedFolder.dataSourceShortName(),
                definedFolder.rootPath(), definedFolder.rootPath() == null ? definedFolder.suggestedRootPath() : null, definedFolder.settings(),
                availability.availability(), availability.message(), associatedFilesIn(definedFolderIri, associationIndex).size(), fileCountToAssociate,
                definedFolder.rootPath() == null ? List.of() : overlapWarningsOf(definedFolderIri, definedFolder.rootPath(), allDefinedFolders));
    }

    /** The Files that have a location in this defined folder and that an Instantiation includes. */
    private static List<FileEntity> associatedFilesIn(String definedFolderIri, FileAssociationIndex associationIndex) {
        return associationIndex.files().stream().filter(file -> file.isIncluded()
                && file.locations.stream().anyMatch(location -> location.definedFolderIri().equals(definedFolderIri))).toList();
    }

    private static List<String> overlapWarningsOf(String definedFolderIri, String rootPath, List<StoredDefinedFolder> allDefinedFolders) {
        List<String> warnings = new ArrayList<>();
        Path path = Path.of(rootPath);
        for (StoredDefinedFolder otherFolder : allDefinedFolders) {
            if (otherFolder.iri().stringValue().equals(definedFolderIri) || otherFolder.rootPath() == null) continue;
            Path otherPath = Path.of(otherFolder.rootPath());
            if (path.equals(otherPath)) warnings.add("Same path as " + otherFolder.name() + ".");
            else if (path.startsWith(otherPath)) warnings.add("Inside " + otherFolder.name() + ": its files are in both.");
            else if (otherPath.startsWith(path)) warnings.add("Contains " + otherFolder.name() + ": its files are in both.");
        }
        return warnings;
    }

    // =========================
    //  Changes
    // =========================

    public DefinedFolderDto createDefinedFolder(CreateDefinedFolderRequest request) {
        String name = validNameOf(request.name());
        String rootPath = DiskPaths.normalizeRootPath(request.rootPath());
        refuseNameAlreadyTaken(name, null);
        IRI definedFolder = rdfEntityService.mintNewEntityIri(PremisTerms.STORAGE_LOCATION.stringValue());
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        writeInTransaction(connection -> {
            connection.add(definedFolder, RDF.TYPE, PremisTerms.STORAGE_LOCATION, internalGraph);
            connection.add(definedFolder, RDFS.LABEL, VALUE_FACTORY.createLiteral(name), internalGraph);
            connection.add(definedFolder, DCTERMS.CREATED, InternalDataBookkeeping.nowLiteral(), internalGraph);
            DefinedFolderStore.writePathAndSettings(connection, definedFolder, rootPath, validSettingsOf(request.settings()));
            internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);
        });
        return getDefinedFolder(definedFolder.stringValue());
    }

    /** Changes the name (internal folders only) and the settings; refused while the folder is unavailable. */
    public DefinedFolderDto updateDefinedFolder(String definedFolderIri, UpdateDefinedFolderRequest request) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(definedFolder.rootPath());
        if (availability.availability() != FolderAvailability.AVAILABLE) {
            throw new ConflictException("The folder is not available: only its path can be changed. " + availability.message());
        }
        String newName = request.name() == null ? definedFolder.name() : validNameOf(request.name());
        boolean isRenamed = !newName.equals(definedFolder.name());
        if (isRenamed && !definedFolder.isInternal()) {
            throw new BadRequestException("The name of this folder comes from the data source " + definedFolder.dataSourceShortName() + ": it cannot be changed here.");
        }
        if (isRenamed) refuseNameAlreadyTaken(newName, definedFolderIri);
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        writeInTransaction(connection -> {
            if (isRenamed) {
                connection.remove(definedFolder.iri(), RDFS.LABEL, null, internalGraph);
                connection.add(definedFolder.iri(), RDFS.LABEL, VALUE_FACTORY.createLiteral(newName), internalGraph);
                connection.remove(definedFolder.iri(), DCTERMS.MODIFIED, null, internalGraph);
                connection.add(definedFolder.iri(), DCTERMS.MODIFIED, InternalDataBookkeeping.nowLiteral(), internalGraph);
                internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);
            }
            DefinedFolderStore.writePathAndSettings(connection, definedFolder.iri(), definedFolder.rootPath(), validSettingsOf(request.settings()));
        });
        folderScanService.forgetScan(definedFolderIri);
        return getDefinedFolder(definedFolderIri);
    }

    /** What a path gives for a defined folder: how many of its associated files are found under it. */
    public RootPathCheckDto checkRootPath(String definedFolderIri, String newRootPath) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        String rootPath = DiskPaths.normalizeRootPath(newRootPath);
        FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(rootPath);
        List<String> warnings = new ArrayList<>();
        if (availability.availability() != FolderAvailability.AVAILABLE) warnings.add(availability.message());
        warnings.addAll(overlapWarningsOf(definedFolderIri, rootPath, definedFolderStore.listDefinedFolders()));

        FileAssociationIndex associationIndex = fileIndexService.currentIndexes().associations();
        List<String> relativePaths = associatedFilesIn(definedFolder.iri().stringValue(), associationIndex).stream().flatMap(file -> file.locations.stream())
                .filter(location -> location.definedFolderIri().equals(definedFolderIri)).map(LocationReference::relativePath).distinct().toList();
        List<String> missingRelativePaths = availability.availability() != FolderAvailability.AVAILABLE ? relativePaths
                : relativePaths.stream().filter(relativePath -> DiskPaths.findOnDisk(rootPath, relativePath) == null).toList();
        return new RootPathCheckDto(rootPath, relativePaths.size(), relativePaths.size() - missingRelativePaths.size(),
                missingRelativePaths.stream().limit(MAXIMUM_EXAMPLE_COUNT).toList(), warnings);
    }

    /** Gives a folder its path on this computer, or changes it; its settings are kept. */
    public DefinedFolderDto locateDefinedFolder(String definedFolderIri, String newRootPath) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        String rootPath = DiskPaths.normalizeRootPath(newRootPath);
        writeInTransaction(connection -> DefinedFolderStore.writePathAndSettings(connection, definedFolder.iri(), rootPath, definedFolder.settings()));
        folderScanService.forgetScan(definedFolderIri);
        return getDefinedFolder(definedFolderIri);
    }

    /**
     * Deletes the path and the settings of a folder. What is associated keeps its relative path, and the folder becomes
     * a folder to locate; its entity is deleted only when nothing refers to it. No file is touched.
     */
    public DefinedFolderDeletionDto deleteDefinedFolder(String definedFolderIri, boolean isDryRun) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        List<FileEntity> associatedFiles = associatedFilesIn(definedFolderIri, indexes.associations());
        Set<IRI> instantiations = new HashSet<>();
        for (FileEntity file : associatedFiles) file.inclusions.forEach(inclusion -> instantiations.add(inclusion.instantiation()));
        Set<IRI> recordSets = new HashSet<>();
        Set<IRI> records = new HashSet<>();
        Set<IRI> recordParts = new HashSet<>();
        Set<String> recordSetTypes = ontologyService.typeIriAndSubtypeIris(RicoDescriptionTerms.RECORD_SET.stringValue());
        Set<String> recordPartTypes = ontologyService.typeIriAndSubtypeIris(RicoDescriptionTerms.RECORD_PART.stringValue());
        for (FolderAssociation folderAssociation : indexes.associations().folderAssociations()) {
            if (!folderAssociation.location().definedFolderIri().equals(definedFolderIri)) continue;
            if (folderAssociation.folderRole() == FolderRole.INSTANTIATION) {
                instantiations.add(folderAssociation.entity());
                continue;
            }
            DescribableEntityIndex.DescribableEntity entity = indexes.describableEntities().entityOf(folderAssociation.entity());
            String typeIri = entity == null ? "" : entity.typeIri();
            (recordSetTypes.contains(typeIri) ? recordSets : recordPartTypes.contains(typeIri) ? recordParts : records).add(folderAssociation.entity());
        }

        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        boolean isEntityDeleted;
        List<String> importedDataSourceNames;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            importedDataSourceNames = DataSourceService.namesOfDataSourcesImportedFrom(connection, definedFolder.iri());
            isEntityDeleted = definedFolder.isInternal() && !connection.hasStatement(null, null, definedFolder.iri(), false);
        }
        DefinedFolderDeletionDto deletion = new DefinedFolderDeletionDto(associatedFiles.size(), instantiations.size(), recordSets.size(), records.size(), recordParts.size(),
                importedDataSourceNames, isEntityDeleted);
        if (isDryRun) return deletion;
        writeInTransaction(connection -> {
            DefinedFolderStore.deletePathAndSettings(connection, definedFolder.iri());
            if (isEntityDeleted) {
                connection.remove(definedFolder.iri(), null, null, internalGraph);
                internalDataBookkeeping.refreshInternalDataSourceModifiedDate(connection);
            }
        });
        folderScanService.forgetScan(definedFolderIri);
        return deletion;
    }

    private interface GraphChange {
        void applyTo(RepositoryConnection connection);
    }

    private void writeInTransaction(GraphChange graphChange) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin(); // rolled back when the connection closes without commit
            graphChange.applyTo(connection);
            connection.commit();
        }
        fileIndexService.forgetIndexes();
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    private static String validNameOf(String name) {
        if (name == null || name.isBlank()) throw new BadRequestException("The name of the folder is missing.");
        return name.trim();
    }

    private static DefinedFolderSettingsDto validSettingsOf(DefinedFolderSettingsDto settings) {
        return settings == null ? DefinedFolderSettingsDto.DEFAULT : settings;
    }

    /** Names are unique among the internal folders, ignoring case, for the user's sake: the key of a folder is its IRI. */
    private void refuseNameAlreadyTaken(String name, String definedFolderIriToIgnore) {
        boolean isNameTaken = definedFolderStore.listDefinedFolders().stream().anyMatch(definedFolder -> definedFolder.dataSourceKind() == DataSourceKind.INTERNAL
                && !definedFolder.iri().stringValue().equals(definedFolderIriToIgnore) && definedFolder.name().equalsIgnoreCase(name));
        if (isNameTaken) throw new ConflictException("Another folder is already named \"" + name + "\".");
    }

    // =========================
    //  Preview of the filters
    // =========================

    /** What unsaved settings include and leave out, with the rule for each. */
    public FolderFilterPreviewDto previewFilter(FolderFilterPreviewRequest request) {
        String rootPath = DiskPaths.normalizeRootPath(request.rootPath());
        FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(rootPath);
        if (availability.availability() != FolderAvailability.AVAILABLE) throw new BadRequestException(availability.message());
        try {
            FolderSnapshot snapshot = new FolderScanner(Path.of(rootPath), new FolderItemFilter(validSettingsOf(request.settings())), MAXIMUM_PREVIEW_ITEM_COUNT,
                    () -> false, itemCount -> {}).scan();
            List<FolderSnapshot.ScannedItem> includedFiles = snapshot.files();
            return new FolderFilterPreviewDto(includedFiles.size(),
                    snapshot.excludedItems().stream().mapToInt(ExcludedItemsDto::fileCount).sum(),
                    snapshot.excludedItems().stream().mapToInt(ExcludedItemsDto::folderCount).sum(),
                    includedFiles.stream().limit(MAXIMUM_EXAMPLE_COUNT).map(FolderSnapshot.ScannedItem::relativePath).toList(),
                    snapshot.excludedItems(), snapshot.isTruncated(), snapshot.problems());
        } catch (IOException e) {
            throw new BadRequestException("The folder could not be read: " + FolderScanner.describe(e) + ".");
        }
    }
}
