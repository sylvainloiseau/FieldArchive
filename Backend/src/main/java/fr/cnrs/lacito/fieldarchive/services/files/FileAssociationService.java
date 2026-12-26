package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectDataChangedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import fr.cnrs.lacito.fieldarchive.services.InternalDataBookkeeping;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.files.AssociationPlan.PlannedEntity;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.*;
import fr.cnrs.lacito.fieldarchive.services.files.properties.EmbeddedMetadataReader;
import fr.cnrs.lacito.fieldarchive.services.files.properties.FileChecksumService;
import fr.cnrs.lacito.fieldarchive.services.files.properties.FileTechnicalPropertiesWriter;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.*;
import java.util.function.Function;

/**
 * Every change made from the Files page: associate, remove, relink, update the technical properties, undo. Each change
 * is one transaction in the internal graph; a dry run is the same transaction rolled back. The last changes are kept in
 * memory, until another project is opened, to be undone.
 */
@Service
public class FileAssociationService {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final int MAXIMUM_CHANGE_COUNT = 20;
    private static final int MAXIMUM_EXAMPLE_COUNT = 5;

    /** What one change added and removed; the checksums computed after it are added to it. */
    private static final class AssociationChange {
        final String changeId = UUID.randomUUID().toString();
        final Set<Statement> addedStatements;
        final Set<Statement> removedStatements;
        final Set<Resource> createdSubjects;

        AssociationChange(RecordedGraphWriter writer) {
            addedStatements = new LinkedHashSet<>(writer.addedStatements());
            removedStatements = new LinkedHashSet<>(writer.removedStatements());
            createdSubjects = createdSubjectsOf(writer);
        }

        static Set<Resource> createdSubjectsOf(RecordedGraphWriter writer) {
            Set<Resource> createdSubjects = writer.changedSubjects();
            createdSubjects.removeAll(writer.changedSubjectsAlreadyInGraph());
            return createdSubjects;
        }
    }

    private final Deque<AssociationChange> latestChanges = new ArrayDeque<>();
    private Repository repositoryOfChanges;

    private final FileIndexService fileIndexService;
    private final FilesSettingsStore filesSettingsStore;
    private final DataSourceService dataSourceService;
    private final InternalDataBookkeeping internalDataBookkeeping;
    private final FileChecksumService fileChecksumService;
    private final FileAssociationWriter.Tools writerTools;
    private final ApplicationEventPublisher applicationEventPublisher;

    public FileAssociationService(FileIndexService fileIndexService, FilesSettingsStore filesSettingsStore, DataSourceService dataSourceService, RdfEntityService rdfEntityService,
                                  OntologyService ontologyService, InternalDataBookkeeping internalDataBookkeeping, EmbeddedMetadataReader embeddedMetadataReader,
                                  FileContentComparer fileContentComparer, FileChecksumService fileChecksumService, ApplicationEventPublisher applicationEventPublisher) {
        this.fileIndexService = fileIndexService;
        this.filesSettingsStore = filesSettingsStore;
        this.dataSourceService = dataSourceService;
        this.internalDataBookkeeping = internalDataBookkeeping;
        this.fileChecksumService = fileChecksumService;
        this.writerTools = new FileAssociationWriter.Tools(rdfEntityService, ontologyService, embeddedMetadataReader, fileContentComparer);
        this.applicationEventPublisher = applicationEventPublisher;
    }

    // =========================
    //  One change
    // =========================

    private record ChangeOutcome<T>(String changeId, T result) {}

    /** Runs a change in one transaction, committed unless it is a dry run; nothing is written when it throws. */
    private <T> ChangeOutcome<T> runChange(boolean isDryRun, Function<RecordedGraphWriter, T> change) {
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        AssociationChange associationChange = null;
        T result;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin(); // rolled back when the connection closes without commit
            RecordedGraphWriter writer = new RecordedGraphWriter(connection, internalGraph);
            result = change.apply(writer);
            if (isDryRun || !writer.hasChanges()) {
                connection.rollback();
            } else {
                associationChange = new AssociationChange(writer);
                internalDataBookkeeping.writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, writer.changedSubjects(), writer.changedSubjectsAlreadyInGraph());
                connection.commit();
            }
        }
        if (associationChange != null) {
            rememberChange(associationChange);
            publishDataChange();
        }
        return new ChangeOutcome<>(associationChange == null ? null : associationChange.changeId, result);
    }

    private void rememberChange(AssociationChange change) {
        Repository repository = ProjectContext.getOpenProjectRepository();
        if (repositoryOfChanges != repository) latestChanges.clear();
        repositoryOfChanges = repository;
        latestChanges.addLast(change);
        while (latestChanges.size() > MAXIMUM_CHANGE_COUNT) latestChanges.removeFirst();
    }

    private void publishDataChange() {
        fileIndexService.forgetIndexes(); // at once, whatever the order of the listeners
        applicationEventPublisher.publishEvent(new ProjectDataChangedEvent(ProjectContext.getOpenProjectName()));
    }

    // =========================
    //  Associating
    // =========================

    public FileAssociationResultDto associate(FileAssociationRequest request, boolean isDryRun) {
        return associateAll(plansOf(request), isDryRun);
    }

    /** The plan of a request, preceded by that of the recording that it transcribes. */
    static List<AssociationPlan> plansOf(FileAssociationRequest request) {
        if (request == null) throw new BadRequestException("The request is empty.");
        List<AssociationPlan> plans = new ArrayList<>();
        AssociationPlan plan = new AssociationPlan();
        plan.definedFolderIri = request.definedFolderIri();
        plan.relativePaths = request.relativePaths() == null ? List.of() : request.relativePaths().stream().map(RelativePath::normalize).toList();
        plan.folderRole = request.folderRole();
        plan.excludedRelativePaths = request.excludedRelativePaths() == null ? Set.of() : new HashSet<>(request.excludedRelativePaths().stream().map(RelativePath::normalize).toList());
        plan.instantiation = plannedEntityOf(request.instantiation());
        plan.recordResource = plannedEntityOf(request.recordResource());
        plan.containingRecordResource = isBlank(request.includedInRecordSetIri()) ? null : PlannedEntity.existing(VALUE_FACTORY.createIRI(request.includedInRecordSetIri()));
        plan.event = plannedEntityOf(request.event());
        plan.eventLinkPropertyIri = isBlank(request.eventLinkPropertyIri()) ? null : request.eventLinkPropertyIri();
        plan.areAlreadyIncludedFilesMoved = request.areAlreadyIncludedFilesMoved();
        plan.isTranscription = request.isTranscription();
        if (request.transcribedRecording() != null) {
            List<AssociationPlan> plansOfRecording = plansOf(request.transcribedRecording());
            plan.transcribedRecordResource = plansOfRecording.get(plansOfRecording.size() - 1).recordResource;
            plans.addAll(plansOfRecording);
        } else if (!isBlank(request.transcribedRecordResourceIri())) {
            plan.transcribedRecordResource = PlannedEntity.existing(VALUE_FACTORY.createIRI(request.transcribedRecordResourceIri()));
        }
        plans.add(plan);
        return plans;
    }

    private static PlannedEntity plannedEntityOf(EntityChoiceDto entityChoice) {
        if (entityChoice == null || isBlank(entityChoice.existingIri()) && entityChoice.newEntity() == null) return null;
        if (!isBlank(entityChoice.existingIri()) && entityChoice.newEntity() != null) throw new BadRequestException("Choose an existing entity or a new one, not both.");
        return entityChoice.newEntity() != null ? PlannedEntity.create(entityChoice.newEntity()) : PlannedEntity.existing(VALUE_FACTORY.createIRI(entityChoice.existingIri()));
    }

    private static boolean isBlank(String text) {
        return text == null || text.isBlank();
    }

    /** Writes several associations in one change: all of them, or none. */
    synchronized FileAssociationResultDto associateAll(List<AssociationPlan> plans, boolean isDryRun) {
        if (plans.isEmpty()) throw new BadRequestException("Nothing to associate.");
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        FilesSettingsDto filesSettings = filesSettingsStore.getFilesSettings();
        ChangeOutcome<FileAssociationWriter> outcome = runChange(isDryRun, writer -> {
            FileAssociationWriter fileAssociationWriter = new FileAssociationWriter(writer, indexes, filesSettings, writerTools, isDryRun);
            plans.forEach(fileAssociationWriter::write);
            return fileAssociationWriter;
        });
        FileAssociationWriter written = outcome.result();
        if (outcome.changeId() != null && !written.filesToChecksum.isEmpty()) {
            fileChecksumService.computeInBackground(written.filesToChecksum.stream().map(file -> new FileChecksumService.FileToRead(file.file(), file.pathOnDisk())).toList(),
                    checksumByFile -> writeChecksums(checksumByFile, outcome.changeId()));
        }
        return new FileAssociationResultDto(outcome.changeId(), written.outcomes, written.createdEntities, written.associatedFileCount, written.movedFileCount,
                written.identicalCopyCount, written.associatedFolderCount, List.copyOf(written.warnings));
    }

    /** A second transaction, which belongs to the change: Undo removes the checksums with the rest. */
    private synchronized void writeChecksums(Map<IRI, String> checksumByFile, String changeId) {
        if (!ProjectContext.isProjectOpen() || repositoryOfChanges != ProjectContext.getOpenProjectRepository()) return;
        AssociationChange change = latestChanges.stream().filter(candidateChange -> candidateChange.changeId.equals(changeId)).findFirst().orElse(null);
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin();
            RecordedGraphWriter writer = new RecordedGraphWriter(connection, internalGraph);
            FileTechnicalPropertiesWriter technicalPropertiesWriter = new FileTechnicalPropertiesWriter(writer, writerTools.rdfEntityService());
            checksumByFile.forEach((file, checksum) -> {
                // the association may have been undone or removed meanwhile
                if (connection.hasStatement(null, PremisTerms.INCLUDES, file, false)) technicalPropertiesWriter.writeChecksum(file, checksum);
            });
            if (!writer.hasChanges()) return;
            internalDataBookkeeping.writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, AssociationChange.createdSubjectsOf(writer), Set.of());
            connection.commit();
            if (change != null) {
                change.addedStatements.addAll(writer.addedStatements());
                change.createdSubjects.addAll(AssociationChange.createdSubjectsOf(writer));
            }
        }
        publishDataChange();
    }

    // =========================
    //  Removing
    // =========================

    /**
     * Removes the association of a file or folder with an entity, or with every internal one when none is given. The
     * entities stay; the File and its location are deleted when nothing else uses them.
     *
     * @param areFilesKept a folder that is one instantiation: only the link to the folder is removed
     */
    public synchronized AssociationRemovalResultDto removeAssociation(String definedFolderIri, String relativePath, String entityIri, boolean areFilesKept, boolean isDryRun) {
        String normalizedPath = RelativePath.normalize(relativePath == null ? "" : relativePath);
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        FileAssociationIndex associationIndex = indexes.associations();
        IRI entityToDissociate = isBlank(entityIri) ? null : VALUE_FACTORY.createIRI(entityIri);

        record InclusionToRemove(IRI instantiation, IRI file) {}
        List<InclusionToRemove> inclusionsToRemove = new ArrayList<>();
        List<FolderAssociation> foldersToRemove = new ArrayList<>();
        String externalShortName = null;
        for (FileEntity file : associationIndex.filesAt(definedFolderIri, normalizedPath)) {
            for (Inclusion inclusion : file.inclusions) {
                if (entityToDissociate != null && !entityToDissociate.equals(inclusion.instantiation())) continue;
                if (inclusion.dataSourceKind() == DataSourceKind.EXTERNAL) externalShortName = inclusion.dataSourceShortName();
                else inclusionsToRemove.add(new InclusionToRemove(inclusion.instantiation(), file.iri));
            }
        }
        for (FolderAssociation folderAssociation : associationIndex.folderAssociationsAt(definedFolderIri, normalizedPath)) {
            if (entityToDissociate != null && !entityToDissociate.equals(folderAssociation.entity())) continue;
            if (folderAssociation.dataSourceKind() == DataSourceKind.EXTERNAL) {
                externalShortName = folderAssociation.dataSourceShortName();
                continue;
            }
            foldersToRemove.add(folderAssociation);
            if (folderAssociation.folderRole() != FolderRole.INSTANTIATION || areFilesKept) continue;
            for (FileEntity file : associationIndex.filesOfInstantiation(folderAssociation.entity())) {
                boolean isInternalInclusion = file.inclusions.stream().anyMatch(inclusion -> inclusion.instantiation().equals(folderAssociation.entity()) && inclusion.dataSourceKind() == DataSourceKind.INTERNAL);
                boolean isInFolder = file.locations.stream().map(location -> associationIndex.relativePathIn(definedFolderIri, location))
                        .anyMatch(path -> path != null && RelativePath.isInside(path, normalizedPath));
                if (isInternalInclusion && isInFolder) inclusionsToRemove.add(new InclusionToRemove(folderAssociation.entity(), file.iri));
            }
        }
        if (inclusionsToRemove.isEmpty() && foldersToRemove.isEmpty()) {
            if (externalShortName != null) throw new ConflictException("This association comes from the data source " + externalShortName + ": it cannot be removed here.");
            throw new NotFoundException("\"" + normalizedPath + "\" has no such association.");
        }

        Set<IRI> entities = new LinkedHashSet<>();
        foldersToRemove.forEach(folder -> entities.add(folder.entity()));
        inclusionsToRemove.forEach(inclusion -> entities.add(inclusion.instantiation()));
        ChangeOutcome<FileEntityCleaner> outcome = runChange(isDryRun, writer -> {
            FileAssociationWriter fileAssociationWriter = new FileAssociationWriter(writer, indexes, FilesSettingsDto.DEFAULT, writerTools, isDryRun);
            FileEntityCleaner cleaner = new FileEntityCleaner(writer);
            for (InclusionToRemove inclusion : inclusionsToRemove) fileAssociationWriter.removeInclusion(inclusion.instantiation(), inclusion.file());
            for (FolderAssociation folder : foldersToRemove) {
                writer.remove(folder.entity(), folder.folderRole() == FolderRole.INSTANTIATION ? PremisTerms.STORED_AT : PremisTerms.RELATION, folder.location().storageLocation());
                cleaner.deleteLocationIfUnused(folder.location().storageLocation());
            }
            for (InclusionToRemove inclusion : inclusionsToRemove) cleaner.deleteFileIfUnused(inclusion.file());
            entities.forEach(fileAssociationWriter::removeRepresentationTypeIfUnused);
            return cleaner;
        });
        ItemAssociationReader itemAssociationReader = new ItemAssociationReader(indexes, null);
        return new AssociationRemovalResultDto(outcome.changeId(), entities.stream().map(entity -> itemAssociationReader.describedEntityOf(entity, DescriptionLevel.INSTANTIATION)).toList(),
                (int) inclusionsToRemove.stream().map(InclusionToRemove::file).distinct().count(), foldersToRemove.size(), outcome.result().deletedFileCount(), outcome.result().keptDescribedFileCount());
    }

    // =========================
    //  Relinking
    // =========================

    /** Changes the path of a missing file, or of a folder and of everything under it, after a check that they exist there. */
    public synchronized RelinkResultDto relink(RelinkRequest request, boolean isDryRun) {
        String formerPath = RelativePath.normalize(request.relativePath());
        String newPath = RelativePath.normalize(request.newRelativePath());
        String newDefinedFolderIri = isBlank(request.newDefinedFolderIri()) ? request.definedFolderIri() : request.newDefinedFolderIri();
        if (formerPath.isEmpty()) throw new BadRequestException("The path of the defined folder itself is changed in the files settings.");
        if (formerPath.equals(newPath) && newDefinedFolderIri.equals(request.definedFolderIri())) throw new BadRequestException("The new path is the same as the former one.");
        FileAssociationIndex associationIndex = fileIndexService.currentIndexes().associations();
        StoredDefinedFolder newDefinedFolder = associationIndex.definedFolderByIri().get(newDefinedFolderIri);
        if (newDefinedFolder == null) throw new BadRequestException("No folder with this IRI in the project: " + newDefinedFolderIri);
        if (newDefinedFolder.rootPath() == null) throw new ConflictException("The folder " + newDefinedFolder.name() + " has no path on this computer.");

        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        record NewLocation(LocationReference location, String newRelativePath) {}
        List<NewLocation> newLocations = new ArrayList<>();
        int externalLocationCount = 0;
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            for (LocationReference location : associationIndex.storageLocations()) {
                String relativePath = associationIndex.relativePathIn(request.definedFolderIri(), location);
                if (relativePath == null || !relativePath.equals(formerPath) && !RelativePath.isInside(relativePath, formerPath)) continue;
                if (connection.hasStatement(location.storageLocation(), PremisTerms.VALUE, null, false, internalGraph)) {
                    newLocations.add(new NewLocation(location, newPath + relativePath.substring(formerPath.length())));
                } else externalLocationCount++;
            }
        }
        List<String> warnings = new ArrayList<>();
        if (externalLocationCount > 0) warnings.add(externalLocationCount + (externalLocationCount == 1 ? " path comes" : " paths come") + " from an external data source and cannot be changed here.");
        if (newLocations.isEmpty()) {
            if (externalLocationCount > 0) throw new ConflictException("This path comes from an external data source: it cannot be changed here.");
            throw new NotFoundException("Nothing is associated at \"" + formerPath + "\".");
        }
        List<NewLocation> missingLocations = newLocations.stream().filter(location -> DiskPaths.findOnDisk(newDefinedFolder.rootPath(), location.newRelativePath()) == null).toList();
        int alreadyAssociatedCount = (int) newLocations.stream().filter(location -> associationIndex.isFileAssociated(newDefinedFolderIri, location.newRelativePath())).count();
        if (alreadyAssociatedCount > 0) {
            warnings.add(alreadyAssociatedCount == 1 ? "One of the new files is already associated: it will have two associations." : alreadyAssociatedCount + " of the new files are already associated: they will have two associations.");
        }
        if (!isDryRun && missingLocations.size() == newLocations.size()) throw new BadRequestException("Nothing is found at \"" + newPath + "\".");

        ChangeOutcome<Void> outcome = runChange(isDryRun, writer -> {
            for (NewLocation newLocation : newLocations) {
                IRI storageLocation = newLocation.location().storageLocation();
                writer.remove(storageLocation, PremisTerms.VALUE, null);
                writer.add(storageLocation, PremisTerms.VALUE, VALUE_FACTORY.createLiteral(newLocation.newRelativePath()));
                if (!newDefinedFolderIri.equals(newLocation.location().definedFolderIri())) {
                    writer.remove(storageLocation, PremisTerms.IS_PART_OF, null);
                    writer.add(storageLocation, PremisTerms.IS_PART_OF, newDefinedFolder.iri());
                }
            }
            return null;
        });
        return new RelinkResultDto(outcome.changeId(), newLocations.size(), newLocations.size() - missingLocations.size(),
                missingLocations.stream().limit(MAXIMUM_EXAMPLE_COUNT).map(NewLocation::newRelativePath).toList(), warnings);
    }

    // =========================
    //  Technical properties
    // =========================

    /** Writes again the size, the format and the checksum of associated files, as they are now; a checksum follows in the background. */
    public synchronized TechnicalPropertiesUpdateDto updateTechnicalProperties(TechnicalPropertiesUpdateRequest request) {
        FileAssociationIndex associationIndex = fileIndexService.currentIndexes().associations();
        StoredDefinedFolder definedFolder = associationIndex.definedFolderByIri().get(request.definedFolderIri());
        if (definedFolder == null || definedFolder.rootPath() == null) throw new BadRequestException("The folder has no path on this computer.");
        Set<TechnicalPropertyKind> kinds = filesSettingsStore.getFilesSettings().technicalProperties();
        List<FileChecksumService.FileToRead> filesToRead = new ArrayList<>();
        List<String> skippedPaths = new ArrayList<>();
        int[] updatedFileCount = {0};
        ChangeOutcome<Void> outcome = runChange(false, writer -> {
            FileTechnicalPropertiesWriter technicalPropertiesWriter = new FileTechnicalPropertiesWriter(writer, writerTools.rdfEntityService());
            for (String relativePath : request.relativePaths() == null ? List.<String>of() : request.relativePaths()) {
                String normalizedPath = RelativePath.normalize(relativePath);
                Path pathOnDisk = DiskPaths.findOnDisk(definedFolder.rootPath(), normalizedPath);
                List<FileEntity> files = associationIndex.filesAt(request.definedFolderIri(), normalizedPath);
                if (pathOnDisk == null || !Files.isRegularFile(pathOnDisk) || files.isEmpty()) {
                    skippedPaths.add(normalizedPath);
                    continue;
                }
                FolderSnapshot.ScannedItem scannedItem = FileAssociationWriter.scannedItemOf(normalizedPath, pathOnDisk);
                for (FileEntity file : files) {
                    if (kinds.contains(TechnicalPropertyKind.ORIGINAL_NAME)) technicalPropertiesWriter.writeOriginalNameIfAbsent(file.iri, scannedItem.name());
                    if (kinds.contains(TechnicalPropertyKind.SIZE) || file.sizeInBytes != null) technicalPropertiesWriter.writeSize(file.iri, scannedItem.sizeInBytes());
                    if (kinds.contains(TechnicalPropertyKind.FORMAT)) technicalPropertiesWriter.writeFormat(file.iri, writerTools.embeddedMetadataReader().read(pathOnDisk).mimeType());
                    if (kinds.contains(TechnicalPropertyKind.CHECKSUM) || file.checksum != null) filesToRead.add(new FileChecksumService.FileToRead(file.iri, pathOnDisk));
                }
                updatedFileCount[0]++;
            }
            return null;
        });
        if (!filesToRead.isEmpty()) fileChecksumService.computeInBackground(filesToRead, checksumByFile -> writeChecksums(checksumByFile, outcome.changeId()));
        return new TechnicalPropertiesUpdateDto(outcome.changeId(), updatedFileCount[0], skippedPaths);
    }

    // =========================
    //  Undo
    // =========================

    /**
     * Undoes one of the last changes. Refused (409) when an entity it created has been edited or linked since: its new
     * statements would be lost.
     */
    public synchronized void undoChange(String changeId) {
        AssociationChange change = repositoryOfChanges != ProjectContext.getOpenProjectRepository() ? null
                : latestChanges.stream().filter(candidateChange -> candidateChange.changeId.equals(changeId)).findFirst().orElse(null);
        if (change == null) throw new NotFoundException("This change can no longer be undone.");
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            connection.begin();
            for (Resource createdSubject : change.createdSubjects) {
                refuseIfEditedSince(connection, internalGraph, createdSubject, change);
            }
            RecordedGraphWriter writer = new RecordedGraphWriter(connection, internalGraph);
            for (Statement statement : change.addedStatements) writer.remove(statement.getSubject(), statement.getPredicate(), statement.getObject());
            for (Resource createdSubject : change.createdSubjects) writer.remove(createdSubject, null, null); // its dates
            for (Statement statement : change.removedStatements) writer.add((IRI) statement.getSubject(), statement.getPredicate(), statement.getObject());
            internalDataBookkeeping.writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, writer.changedSubjects(), writer.changedSubjectsAlreadyInGraph());
            connection.commit();
        }
        latestChanges.remove(change);
        publishDataChange();
    }

    private static void refuseIfEditedSince(RepositoryConnection connection, IRI internalGraph, Resource createdSubject, AssociationChange change) {
        List<Statement> statementsAboutSubject = new ArrayList<>();
        try (var statements = connection.getStatements(createdSubject, null, null, false, internalGraph)) {
            statements.forEach(statementsAboutSubject::add);
        }
        try (var statements = connection.getStatements(null, null, createdSubject, false, internalGraph)) {
            statements.forEach(statementsAboutSubject::add);
        }
        for (Statement statement : statementsAboutSubject) {
            String predicateIri = statement.getPredicate().stringValue();
            if (predicateIri.equals(InternalDataBookkeeping.DCTERMS_CREATED) || predicateIri.equals(InternalDataBookkeeping.DCTERMS_MODIFIED)) continue;
            if (!change.addedStatements.contains(RecordedGraphWriter.withoutContext(statement.getSubject(), statement.getPredicate(), statement.getObject()))) {
                throw new ConflictException("The change cannot be undone: an entity it created has been edited or linked since.");
            }
        }
    }
}
