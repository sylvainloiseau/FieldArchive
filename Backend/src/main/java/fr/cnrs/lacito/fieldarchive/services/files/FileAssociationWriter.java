package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.LiteralDatatypes;
import fr.cnrs.lacito.fieldarchive.core.PremisTerms;
import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.files.AssociationPlan.PlannedEntity;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.*;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.properties.EmbeddedMetadataReader;
import fr.cnrs.lacito.fieldarchive.services.files.properties.FileTechnicalPropertiesWriter;
import org.eclipse.rdf4j.model.*;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.XSD;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.LocalDate;
import java.util.*;

/**
 * Writes the associations of one change inside its transaction (files-page.md §2 and §4.3): Files and storage locations,
 * reused when they exist, the entities of the chain, their links, the technical properties. It throws, and the caller
 * rolls everything back, as soon as one association is refused.
 */
final class FileAssociationWriter {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    /** A file whose checksum is computed after the change. */
    record FileToChecksum(IRI file, Path pathOnDisk) {}

    /** The services that the writer uses. */
    record Tools(RdfEntityService rdfEntityService, OntologyService ontologyService, EmbeddedMetadataReader embeddedMetadataReader, FileContentComparer fileContentComparer) {}

    private final RecordedGraphWriter writer;
    private final FileAssociationIndex associationIndex;
    private final DescribableEntityIndex describableEntityIndex;
    private final FilesSettingsDto filesSettings;
    private final Tools tools;
    private final boolean isDryRun;
    private final FileTechnicalPropertiesWriter technicalPropertiesWriter;

    private final Map<String, IRI> storageLocationWrittenByKey = new HashMap<>();
    private final Map<String, IRI> fileWrittenByKey = new HashMap<>();

    final List<AssociationOutcomeDto> outcomes = new ArrayList<>();
    final List<DescribedEntityDto> createdEntities = new ArrayList<>();
    final Set<String> warnings = new LinkedHashSet<>();
    final List<FileToChecksum> filesToChecksum = new ArrayList<>();
    int associatedFileCount;
    int movedFileCount;
    int identicalCopyCount;
    int associatedFolderCount;

    FileAssociationWriter(RecordedGraphWriter writer, FileIndexService.FileIndexes indexes, FilesSettingsDto filesSettings, Tools tools, boolean isDryRun) {
        this.writer = writer;
        this.associationIndex = indexes.associations();
        this.describableEntityIndex = indexes.describableEntities();
        this.filesSettings = filesSettings;
        this.tools = tools;
        this.isDryRun = isDryRun;
        this.technicalPropertiesWriter = new FileTechnicalPropertiesWriter(writer, tools.rdfEntityService());
    }

    // =========================
    //  One plan
    // =========================

    void write(AssociationPlan plan) {
        StoredDefinedFolder definedFolder = locatedFolderOf(plan.definedFolderIri);
        List<ScannedItem> files = plan.folderRole == null ? filesOf(definedFolder, plan.relativePaths)
                : plan.folderRole == FolderRole.INSTANTIATION ? filesInsideFolderOf(definedFolder, plan) : List.of();
        if (plan.folderRole == FolderRole.RECORD_RESOURCE) {
            folderOnDiskOf(definedFolder, plan);
            if (plan.recordResource == null) throw new BadRequestException("Choose the record set, record or record part of the folder.");
            plan.instantiation = null;
        } else if (plan.instantiation == null) {
            throw new BadRequestException("Choose or create an instantiation.");
        }

        IRI recordResource = plan.recordResource == null ? null : writeEntity(plan.recordResource, DescriptionLevel.RECORD_RESOURCE,
                plan.folderRole == FolderRole.RECORD_RESOURCE ? RicoDescriptionTerms.RECORD_SET : RicoDescriptionTerms.RECORD);
        if (plan.instantiation != null) {
            IRI instantiation = writeEntity(plan.instantiation, DescriptionLevel.INSTANTIATION, RicoDescriptionTerms.INSTANTIATION);
            if (recordResource != null && !containsEntity(describableEntityIndex.recordResourcesOfInstantiation(instantiation), recordResource)) {
                writer.add(instantiation, RicoDescriptionTerms.IS_DIGITAL_INSTANTIATION_OF, recordResource);
            }
            if (!writer.connection().hasStatement(instantiation, RDF.TYPE, PremisTerms.REPRESENTATION, false)) writer.add(instantiation, RDF.TYPE, PremisTerms.REPRESENTATION);
            for (ScannedItem file : files) associateFile(definedFolder, file, instantiation, plan.areAlreadyIncludedFilesMoved);
            writePropertiesOfInstantiation(definedFolder, instantiation, files);
        }
        if (plan.folderRole != null) associateFolder(definedFolder, plan);
        if (recordResource != null) writeLinksOfRecordResource(plan, recordResource);

        outcomes.add(new AssociationOutcomeDto(plan.definedFolderIri, plan.relativePaths, plan.folderRole, files.size(),
                toDto(plan.instantiation, DescriptionLevel.INSTANTIATION), toDto(plan.recordResource, DescriptionLevel.RECORD_RESOURCE),
                toDto(plan.containingRecordResource, DescriptionLevel.RECORD_RESOURCE), toDto(plan.event, DescriptionLevel.EVENT)));
    }

    private StoredDefinedFolder locatedFolderOf(String definedFolderIri) {
        StoredDefinedFolder definedFolder = associationIndex.definedFolderByIri().get(definedFolderIri);
        if (definedFolder == null) throw new BadRequestException("No folder with this IRI in the project: " + definedFolderIri);
        if (definedFolder.rootPath() == null) throw new ConflictException("The folder " + definedFolder.name() + " has no path on this computer.");
        return definedFolder;
    }

    // =========================
    //  The disk
    // =========================

    private static List<ScannedItem> filesOf(StoredDefinedFolder definedFolder, List<String> relativePaths) {
        if (relativePaths == null || relativePaths.isEmpty()) throw new BadRequestException("No file is given.");
        List<ScannedItem> files = new ArrayList<>();
        for (String relativePath : new LinkedHashSet<>(relativePaths.stream().map(RelativePath::normalize).toList())) {
            Path pathOnDisk = DiskPaths.findOnDisk(definedFolder.rootPath(), relativePath);
            if (pathOnDisk == null || !Files.isRegularFile(pathOnDisk)) throw new BadRequestException("The file \"" + relativePath + "\" is not in " + definedFolder.name() + ".");
            files.add(scannedItemOf(relativePath, pathOnDisk));
        }
        return files;
    }

    static ScannedItem scannedItemOf(String relativePath, Path pathOnDisk) {
        try {
            BasicFileAttributes attributes = Files.readAttributes(pathOnDisk, BasicFileAttributes.class);
            return new ScannedItem(relativePath, attributes.isDirectory(), attributes.isDirectory() ? 0 : attributes.size(), attributes.creationTime().toInstant(),
                    attributes.lastModifiedTime().toInstant(), pathOnDisk);
        } catch (IOException e) {
            throw new BadRequestException("\"" + relativePath + "\" cannot be read: " + FolderScanner.describe(e) + ".");
        }
    }

    private static Path folderOnDiskOf(StoredDefinedFolder definedFolder, AssociationPlan plan) {
        if (plan.relativePaths.size() != 1) throw new BadRequestException("One folder is associated at a time.");
        String relativePath = RelativePath.normalize(plan.relativePaths.get(0));
        Path pathOnDisk = DiskPaths.findOnDisk(definedFolder.rootPath(), relativePath);
        if (pathOnDisk == null || !Files.isDirectory(pathOnDisk)) throw new BadRequestException("The folder \"" + relativePath + "\" is not in " + definedFolder.name() + ".");
        return pathOnDisk;
    }

    /** Read again from the disk, since the last scan may be old; refused rather than incomplete. */
    private static List<ScannedItem> filesInsideFolderOf(StoredDefinedFolder definedFolder, AssociationPlan plan) {
        Path folderOnDisk = folderOnDiskOf(definedFolder, plan);
        FolderSnapshot snapshot;
        try {
            snapshot = new FolderScanner(Path.of(definedFolder.rootPath()), new FolderItemFilter(definedFolder.settings()))
                    .scanFolder(RelativePath.normalize(plan.relativePaths.get(0)), folderOnDisk);
        } catch (IOException e) {
            throw new ConflictException("The folder cannot be read: " + FolderScanner.describe(e) + ".");
        }
        if (!snapshot.problems().isEmpty()) throw new ConflictException("A part of the folder cannot be read, so its files cannot all be listed. " + snapshot.problems().get(0) + ".");
        if (snapshot.isTruncated()) throw new ConflictException("The folder has more than " + FolderScanner.MAXIMUM_ITEM_COUNT + " files: associate its subfolders.");
        Set<String> excludedPaths = new HashSet<>(plan.excludedRelativePaths);
        List<ScannedItem> files = snapshot.files().stream().filter(file -> !excludedPaths.contains(file.relativePath())).toList();
        if (files.isEmpty()) throw new BadRequestException("The folder has no file to associate.");
        return files;
    }

    // =========================
    //  Files and folders
    // =========================

    private void associateFile(StoredDefinedFolder definedFolder, ScannedItem file, IRI instantiation, boolean areAlreadyIncludedFilesMoved) {
        String definedFolderIri = definedFolder.iri().stringValue();
        String locationKey = associationIndex.locationKeyOf(definedFolderIri, file.relativePath());
        FileEntity knownFile = associationIndex.filesAt(definedFolderIri, file.relativePath()).stream().findFirst().orElse(null);
        if (knownFile != null) {
            for (Inclusion inclusion : knownFile.inclusions) {
                if (inclusion.instantiation().equals(instantiation)) return;
                if (inclusion.dataSourceKind() == DataSourceKind.EXTERNAL) {
                    warnings.add("\"" + file.relativePath() + "\" is also in an instantiation of the data source " + inclusion.dataSourceShortName() + ", which cannot be changed.");
                    continue;
                }
                if (!areAlreadyIncludedFilesMoved) {
                    throw new ConflictException("\"" + file.relativePath() + "\" is already a file of \"" + nameOf(inclusion.instantiation()) + "\".",
                            Map.of("isFileInAnotherInstantiation", true));
                }
                removeInclusion(inclusion.instantiation(), knownFile.iri);
                removeRepresentationTypeIfUnused(inclusion.instantiation());
                movedFileCount++;
            }
        }

        IRI fileIri = knownFile != null ? knownFile.iri : fileWrittenByKey.get(locationKey);
        if (fileIri == null) {
            FileEntity identicalFile = identicalFileOf(instantiation, file);
            if (identicalFile != null) { // one File with a second location
                writer.add(identicalFile.iri, PremisTerms.STORED_AT, writeStorageLocation(definedFolder, file.relativePath()));
                identicalCopyCount++;
                associatedFileCount++;
                return;
            }
            fileIri = tools.rdfEntityService().mintNewEntityIri(PremisTerms.FILE.stringValue());
            fileWrittenByKey.put(locationKey, fileIri);
            writer.add(fileIri, RDF.TYPE, PremisTerms.FILE);
            writer.add(fileIri, PremisTerms.STORED_AT, writeStorageLocation(definedFolder, file.relativePath()));
        }
        writer.add(instantiation, PremisTerms.INCLUDES, fileIri);
        associatedFileCount++;
        writeTechnicalPropertiesOfNewFile(fileIri, file, knownFile);
    }

    /** A File of the Instantiation with the same content, elsewhere on the disk. */
    private FileEntity identicalFileOf(IRI instantiation, ScannedItem file) {
        for (FileEntity fileOfInstantiation : associationIndex.filesOfInstantiation(instantiation)) {
            if (fileOfInstantiation.sizeInBytes != null && fileOfInstantiation.sizeInBytes != file.sizeInBytes()) continue;
            for (LocationReference location : fileOfInstantiation.locations) {
                String rootPath = associationIndex.definedFolderByIri().get(location.definedFolderIri()).rootPath();
                Path pathOnDisk = rootPath == null ? null : DiskPaths.findOnDisk(rootPath, location.relativePath());
                if (pathOnDisk != null && tools.fileContentComparer().areIdentical(pathOnDisk, file.pathOnDisk())) return fileOfInstantiation;
            }
        }
        return null;
    }

    private void writeTechnicalPropertiesOfNewFile(IRI fileIri, ScannedItem file, FileEntity knownFile) {
        Set<TechnicalPropertyKind> kinds = filesSettings.technicalProperties();
        if (kinds.contains(TechnicalPropertyKind.ORIGINAL_NAME)) technicalPropertiesWriter.writeOriginalNameIfAbsent(fileIri, file.name());
        if (kinds.contains(TechnicalPropertyKind.SIZE) && (knownFile == null || knownFile.sizeInBytes == null)) technicalPropertiesWriter.writeSize(fileIri, file.sizeInBytes());
        if (kinds.contains(TechnicalPropertyKind.FORMAT) && !isDryRun && !writer.connection().hasStatement(fileIri, PremisTerms.FORMAT, null, false)) {
            technicalPropertiesWriter.writeFormat(fileIri, tools.embeddedMetadataReader().read(file.pathOnDisk()).mimeType());
        }
        if (kinds.contains(TechnicalPropertyKind.CHECKSUM) && (knownFile == null || knownFile.checksum == null)) filesToChecksum.add(new FileToChecksum(fileIri, file.pathOnDisk()));
    }

    private void writePropertiesOfInstantiation(StoredDefinedFolder definedFolder, IRI instantiation, List<ScannedItem> files) {
        Set<TechnicalPropertyKind> kinds = filesSettings.technicalProperties();
        if (isDryRun || files.isEmpty()) return;
        ScannedItem firstFile = files.get(0);
        if (kinds.contains(TechnicalPropertyKind.REPRESENTATION_TYPE)) technicalPropertiesWriter.writeRepresentationTypeIfAbsent(instantiation, MediaKind.ofFileName(firstFile.name()));
        if (kinds.contains(TechnicalPropertyKind.RECORDING_DATE)) {
            FolderItemService.estimatedDatesOf(definedFolder, firstFile, tools.embeddedMetadataReader().read(firstFile.pathOnDisk())).stream()
                    .filter(date -> date.origin() == FileDateOrigin.FILE_NAME || date.origin() == FileDateOrigin.INSIDE_FILE).findFirst()
                    .ifPresent(date -> technicalPropertiesWriter.writeRecordingDateIfAbsent(instantiation, date.date()));
        }
    }

    /** The storage location of a path, reused whatever its data source; the defined folder itself for the empty path. */
    private IRI writeStorageLocation(StoredDefinedFolder definedFolder, String relativePath) {
        if (relativePath.isEmpty()) return definedFolder.iri();
        String definedFolderIri = definedFolder.iri().stringValue();
        return storageLocationWrittenByKey.computeIfAbsent(associationIndex.locationKeyOf(definedFolderIri, relativePath), absentKey -> {
            List<LocationReference> knownLocations = associationIndex.storageLocationsAt(definedFolderIri, relativePath);
            if (!knownLocations.isEmpty()) return knownLocations.get(0).storageLocation();
            IRI storageLocation = tools.rdfEntityService().mintNewEntityIri(PremisTerms.STORAGE_LOCATION.stringValue());
            writer.add(storageLocation, RDF.TYPE, PremisTerms.STORAGE_LOCATION);
            writer.add(storageLocation, PremisTerms.VALUE, VALUE_FACTORY.createLiteral(relativePath));
            writer.add(storageLocation, PremisTerms.IS_PART_OF, definedFolder.iri());
            return storageLocation;
        });
    }

    private void associateFolder(StoredDefinedFolder definedFolder, AssociationPlan plan) {
        String relativePath = RelativePath.normalize(plan.relativePaths.get(0));
        for (FolderAssociation folderAssociation : associationIndex.folderAssociationsAt(plan.definedFolderIri, relativePath)) {
            if (folderAssociation.dataSourceKind() == DataSourceKind.INTERNAL && folderAssociation.folderRole() != plan.folderRole) {
                throw new ConflictException("This folder is already " + (folderAssociation.folderRole() == FolderRole.INSTANTIATION ? "one instantiation" : "a RecordResource (Record, RecordSet or RecordPart)")
                        + ", \"" + nameOf(folderAssociation.entity()) + "\": remove this association first.");
            }
        }
        PlannedEntity entityOfFolder = plan.folderRole == FolderRole.INSTANTIATION ? plan.instantiation : plan.recordResource;
        writer.add(entityOfFolder.writtenIri, PremisTerms.RELATION, writeStorageLocation(definedFolder, relativePath));
        associatedFolderCount++;
    }

    // =========================
    //  The chain
    // =========================

    private void writeLinksOfRecordResource(AssociationPlan plan, IRI recordResource) {
        if (plan.containingRecordResource != null) {
            IRI container = writeEntity(plan.containingRecordResource, DescriptionLevel.RECORD_RESOURCE, RicoDescriptionTerms.RECORD_SET);
            if (container.equals(recordResource)) throw new BadRequestException("A record resource cannot contain itself.");
            if (!containsEntity(describableEntityIndex.containersOf(recordResource), container)) {
                boolean isConstituent = isOfType(plan.recordResource, RicoDescriptionTerms.RECORD_PART);
                writer.add(recordResource, isConstituent ? RicoDescriptionTerms.IS_CONSTITUENT_OF : RicoDescriptionTerms.IS_INCLUDED_IN, container);
            }
        }
        if (plan.event != null) {
            IRI event = writeEntity(plan.event, DescriptionLevel.EVENT, RicoDescriptionTerms.ACTIVITY);
            boolean isActivity = isOfType(plan.event, RicoDescriptionTerms.ACTIVITY);
            IRI linkProperty = plan.eventLinkPropertyIri == null || plan.eventLinkPropertyIri.isBlank()
                    ? (isActivity ? RicoDescriptionTerms.DOCUMENTS : RicoDescriptionTerms.RESULTS_FROM) : VALUE_FACTORY.createIRI(plan.eventLinkPropertyIri);
            if (!RicoDescriptionTerms.RECORD_RESOURCE_TO_EVENT.contains(linkProperty)) throw new BadRequestException("This property does not link a record to an event: " + linkProperty);
            if (linkProperty.equals(RicoDescriptionTerms.DOCUMENTS) && !isActivity) throw new BadRequestException("\"documents\" only applies to an activity.");
            boolean isAlreadyLinked = plan.eventLinkPropertyIri == null && containsEntity(describableEntityIndex.eventsOfRecordResource(recordResource), event);
            if (!isAlreadyLinked) writer.add(recordResource, linkProperty, event);
        }
        if (plan.isTranscription && !writer.connection().hasStatement(recordResource, RicoDescriptionTerms.HAS_DOCUMENTARY_FORM_TYPE, null, false)) {
            writer.add(recordResource, RicoDescriptionTerms.HAS_DOCUMENTARY_FORM_TYPE,
                    technicalPropertiesWriter.findOrCreateNamedEntity(RicoDescriptionTerms.DOCUMENTARY_FORM_TYPE, RicoDescriptionTerms.NAME, "Transcription"));
        }
        if (plan.transcribedRecordResource != null) {
            IRI transcribedRecordResource = writeEntity(plan.transcribedRecordResource, DescriptionLevel.RECORD_RESOURCE, RicoDescriptionTerms.RECORD);
            boolean isAlreadyLinked = writer.connection().hasStatement(transcribedRecordResource, RicoDescriptionTerms.HAS_GENETIC_LINK, recordResource, false); // symmetric
            if (!isAlreadyLinked && !transcribedRecordResource.equals(recordResource)) writer.add(recordResource, RicoDescriptionTerms.HAS_GENETIC_LINK, transcribedRecordResource);
        }
    }

    /** The IRI of an entity of the chain, created the first time it is met when it is new. */
    private IRI writeEntity(PlannedEntity plannedEntity, DescriptionLevel level, IRI defaultType) {
        if (plannedEntity.writtenIri != null) return plannedEntity.writtenIri;
        if (!plannedEntity.isNew()) {
            DescribableEntity describableEntity = describableEntityIndex.entityOf(plannedEntity.existingIri);
            if (describableEntity == null || describableEntity.level() != level) {
                throw new BadRequestException("The entity " + plannedEntity.existingIri + " is not " + switch (level) {
                    case INSTANTIATION -> "an instantiation";
                    case RECORD_RESOURCE -> "a record set, record or record part";
                    case EVENT -> "an event";
                } + ".");
            }
            plannedEntity.writtenIri = plannedEntity.existingIri;
            return plannedEntity.writtenIri;
        }
        NewEntityDto newEntity = plannedEntity.newEntity;
        if (newEntity.name() == null || newEntity.name().isBlank()) throw new BadRequestException("The new entity has no name.");
        IRI type = typeOf(plannedEntity, defaultType);
        IRI rootType = switch (level) {
            case INSTANTIATION -> RicoDescriptionTerms.INSTANTIATION;
            case RECORD_RESOURCE -> RicoDescriptionTerms.RECORD_RESOURCE;
            case EVENT -> RicoDescriptionTerms.EVENT;
        };
        if (!tools.ontologyService().typeIriAndSubtypeIris(rootType.stringValue()).contains(type.stringValue())) throw new BadRequestException("This type does not fit here: " + type);

        IRI entity = tools.rdfEntityService().mintNewEntityIri(type.stringValue());
        plannedEntity.writtenIri = entity;
        writer.add(entity, RDF.TYPE, type);
        writer.add(entity, RicoDescriptionTerms.NAME, VALUE_FACTORY.createLiteral(newEntity.name().trim()));
        if (level == DescriptionLevel.EVENT) {
            if (newEntity.date() != null && !newEntity.date().isBlank()) writer.add(entity, RicoDescriptionTerms.DATE, dateLiteralOf(newEntity.date().trim()));
            if (newEntity.activityTypeIri() != null && !newEntity.activityTypeIri().isBlank()) writer.add(entity, RicoDescriptionTerms.HAS_ACTIVITY_TYPE, VALUE_FACTORY.createIRI(newEntity.activityTypeIri()));
        }
        createdEntities.add(new DescribedEntityDto(isDryRun ? null : entity.stringValue(), newEntity.name().trim(), level, type.stringValue(),
                level == DescriptionLevel.EVENT ? newEntity.date() : null, DataSourceKind.INTERNAL, null));
        return entity;
    }

    private static IRI typeOf(PlannedEntity newPlannedEntity, IRI defaultType) {
        String typeIri = newPlannedEntity.newEntity.typeIri();
        return typeIri == null || typeIri.isBlank() ? defaultType : VALUE_FACTORY.createIRI(typeIri);
    }

    /** A day is an {@code xsd:date}, the form that lameta2rico writes; another precision is an EDTF date. */
    private static Literal dateLiteralOf(String date) {
        try {
            return VALUE_FACTORY.createLiteral(LocalDate.parse(date).toString(), XSD.DATE);
        } catch (java.time.format.DateTimeParseException notADay) {
            if (LiteralDatatypes.isValidEdtf(date)) return VALUE_FACTORY.createLiteral(date, VALUE_FACTORY.createIRI(LiteralDatatypes.EDTF_DATATYPE_IRI));
            throw new BadRequestException("\"" + date + "\" is not a date: write it as 2026-03-12.");
        }
    }

    private boolean isOfType(PlannedEntity plannedEntity, IRI type) {
        String typeIri = plannedEntity.isNew() ? plannedEntity.newEntity.typeIri() : describableEntityIndex.entityOf(plannedEntity.existingIri).typeIri();
        if (typeIri == null || typeIri.isBlank()) return type.equals(RicoDescriptionTerms.ACTIVITY); // the default type of an event
        return tools.ontologyService().typeIriAndSubtypeIris(type.stringValue()).contains(typeIri);
    }

    private static boolean containsEntity(List<DescribableEntity> entities, IRI iri) {
        return entities.stream().anyMatch(entity -> entity.iri().equals(iri));
    }

    private String nameOf(IRI entity) {
        DescribableEntity describableEntity = describableEntityIndex.entityOf(entity);
        return describableEntity == null ? entity.stringValue() : describableEntity.name();
    }

    private DescribedEntityDto toDto(PlannedEntity plannedEntity, DescriptionLevel level) {
        if (plannedEntity == null) return null;
        if (!plannedEntity.isNew()) return describableEntityIndex.entityOf(plannedEntity.existingIri).toDto();
        IRI defaultType = switch (level) {
            case INSTANTIATION -> RicoDescriptionTerms.INSTANTIATION;
            case RECORD_RESOURCE -> RicoDescriptionTerms.RECORD;
            case EVENT -> RicoDescriptionTerms.ACTIVITY;
        };
        return new DescribedEntityDto(isDryRun || plannedEntity.writtenIri == null ? null : plannedEntity.writtenIri.stringValue(), plannedEntity.newEntity.name(), level,
                typeOf(plannedEntity, defaultType).stringValue(), plannedEntity.newEntity.date(), DataSourceKind.INTERNAL, null);
    }

    // =========================
    //  Removing
    // =========================

    /** In both directions, in the internal graph. */
    void removeInclusion(IRI instantiation, IRI file) {
        writer.remove(instantiation, PremisTerms.INCLUDES, file);
        writer.remove(file, PremisTerms.IS_INCLUDED_IN, instantiation);
    }

    /** An Instantiation is a premis:Representation as long as it has a file or a folder. */
    void removeRepresentationTypeIfUnused(IRI instantiation) {
        var connection = writer.connection();
        boolean isUsed = connection.hasStatement(instantiation, PremisTerms.INCLUDES, null, false) || connection.hasStatement(null, PremisTerms.IS_INCLUDED_IN, instantiation, false)
                || hasFolder(instantiation);
        if (!isUsed) writer.remove(instantiation, RDF.TYPE, PremisTerms.REPRESENTATION);
    }

    /** {@code dcterms:relation} has other uses: only a link to a storage location counts. */
    private boolean hasFolder(IRI entity) {
        try (var statements = writer.connection().getStatements(entity, PremisTerms.RELATION, null, false)) {
            for (var statement : statements) {
                if (statement.getObject() instanceof IRI object && writer.connection().hasStatement(object, RDF.TYPE, PremisTerms.STORAGE_LOCATION, false)) return true;
            }
        }
        return false;
    }
}
