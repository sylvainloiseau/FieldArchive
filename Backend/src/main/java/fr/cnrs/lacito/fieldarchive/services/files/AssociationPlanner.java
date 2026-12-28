package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.RicoDescriptionTerms;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.services.OntologyService;
import fr.cnrs.lacito.fieldarchive.services.files.AssociationPlan.PlannedEntity;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FolderAssociation;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.properties.EmbeddedMetadataReader;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionService.RecognizedTranscription;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDate;
import java.util.*;
import java.util.stream.Collectors;

/**
 * Fills in what the page writes by default (files-page.md §3.4, §3.5 and §3.8): which files share an Instantiation, a
 * Record and an event, which existing entities are used instead of new ones, and the names and dates of the new ones.
 * One file, a selection and the sure suggestions all go through it.
 */
@Service
public class AssociationPlanner {

    private static final Set<String> CAMERA_CARD_FOLDER_NAMES = Set.of("dcim", "avchd", "bdmv", "private", "bpav", "contents", "xdroot", "m4root", "mp_root");

    private final DefinedFolderStore definedFolderStore;
    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;
    private final FolderItemService folderItemService;
    private final FilesSettingsStore filesSettingsStore;
    private final TranscriptionService transcriptionService;
    private final EmbeddedMetadataReader embeddedMetadataReader;
    private final OntologyService ontologyService;

    public AssociationPlanner(DefinedFolderStore definedFolderStore, FileIndexService fileIndexService, FolderScanService folderScanService, FolderItemService folderItemService,
                              FilesSettingsStore filesSettingsStore, TranscriptionService transcriptionService, EmbeddedMetadataReader embeddedMetadataReader, OntologyService ontologyService) {
        this.definedFolderStore = definedFolderStore;
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
        this.folderItemService = folderItemService;
        this.filesSettingsStore = filesSettingsStore;
        this.transcriptionService = transcriptionService;
        this.embeddedMetadataReader = embeddedMetadataReader;
        this.ontologyService = ontologyService;
    }

    /** @param skippedPaths the files that have an instantiation already */
    public record PlannedAssociations(List<AssociationPlan> plans, List<String> skippedPaths) {}

    // =========================
    //  Several files
    // =========================

    /** What the planning of one request shares: the state of the folder, and the entities already planned. */
    private final class Planning {
        final StoredDefinedFolder definedFolder;
        final String definedFolderIri;
        final FolderSnapshot snapshot;
        final FileAssociationIndex associationIndex;
        final DescribableEntityIndex describableEntityIndex;
        final NameTemplatesDto nameTemplates = filesSettingsStore.getFilesSettings().nameTemplates();
        final GroupingOptionsDto options;
        final Map<String, RecognizedTranscription> transcriptions;

        final List<AssociationPlan> plans = new ArrayList<>();
        /** The record resource planned for each recording, for the transcriptions of the same change. */
        final Map<String, PlannedEntity> recordResourceByPath = new HashMap<>();
        final Map<String, PlannedEntity> recordResourceByKey = new HashMap<>();
        /** By the record resource of the recording when it is known, else by the path of the recording or of the file itself. */
        final Map<Object, PlannedEntity> transcriptionRecordByKey = new HashMap<>();
        final Map<String, Optional<PlannedEntity>> eventByKey = new HashMap<>();

        Planning(String definedFolderIri, GroupingOptionsDto options) {
            this.definedFolderIri = definedFolderIri;
            this.definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
            if (definedFolder.rootPath() == null) throw new ConflictException("The folder " + definedFolder.name() + " has no path on this computer.");
            FolderSnapshot latestSnapshot = folderScanService.snapshotOf(definedFolderIri);
            this.snapshot = latestSnapshot != null ? latestSnapshot : folderScanService.scanAndWait(definedFolder);
            if (snapshot == null) throw new ConflictException("The folder " + definedFolder.name() + " cannot be read.");
            FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
            this.associationIndex = indexes.associations();
            this.describableEntityIndex = indexes.describableEntities();
            this.options = options;
            this.transcriptions = transcriptionService.transcriptionsIn(snapshot);
        }

        ScannedItem itemAt(String relativePath) {
            ScannedItem item = folderItemService.findItem(definedFolder, snapshot, relativePath);
            if (item == null) throw new BadRequestException("\"" + relativePath + "\" is not in " + definedFolder.name() + ".");
            return item;
        }

        boolean isAssociated(String relativePath) {
            return associationIndex.isFileAssociated(definedFolderIri, relativePath);
        }

        List<DescribableEntity> recordResourcesOfFile(String relativePath) {
            return associationIndex.filesAt(definedFolderIri, relativePath).stream().flatMap(file -> file.inclusions.stream())
                    .flatMap(inclusion -> describableEntityIndex.recordResourcesOfInstantiation(inclusion.instantiation()).stream()).distinct().toList();
        }
    }

    public PlannedAssociations planTogether(DescribeTogetherRequest request) {
        GroupingOptionsDto options = request.options() == null ? GroupingOptionsDto.DEFAULT : request.options();
        Planning planning = new Planning(request.definedFolderIri(), options);
        Set<String> filePaths = new LinkedHashSet<>();
        String onlyFolderPath = null;
        List<String> relativePaths = request.relativePaths() == null ? List.of() : request.relativePaths().stream().map(RelativePath::normalize).toList();
        for (String relativePath : relativePaths) {
            if (planning.itemAt(relativePath).isFolder()) {
                planning.snapshot.filesInside(relativePath).forEach(file -> filePaths.add(file.relativePath()));
                onlyFolderPath = relativePaths.size() == 1 ? relativePath : null;
            } else filePaths.add(relativePath);
        }
        List<String> skippedPaths = options.areAlreadyIncludedFilesMoved() ? List.of() : filePaths.stream().filter(planning::isAssociated).toList();
        skippedPaths.forEach(filePaths::remove);
        if (filePaths.isEmpty()) throw new BadRequestException(skippedPaths.isEmpty() ? "There is no file to describe." : "These files are all described already.");

        if (options.instantiationGrouping() == InstantiationGrouping.ONE_FOR_ALL && options.isFolderLinked()) {
            String folderPath = onlyFolderPath != null ? onlyFolderPath : commonFolderOf(filePaths);
            addPlanOfFolderAsOneInstantiation(planning, folderPath, filePaths);
        } else {
            addPlansOfFiles(planning, filePaths, false);
        }
        return new PlannedAssociations(planning.plans, skippedPaths);
    }

    private static String commonFolderOf(Collection<String> filePaths) {
        String commonFolder = null;
        for (String filePath : filePaths) {
            String folder = RelativePath.parentOf(filePath);
            if (commonFolder == null) commonFolder = folder;
            while (!commonFolder.equals(folder) && !RelativePath.isInside(folder, commonFolder)) commonFolder = RelativePath.parentOf(commonFolder);
        }
        return commonFolder;
    }

    /** @param areUndescribedRecordingsAdded the recordings of the transcriptions are described in the same change when they are not yet */
    private void addPlansOfFiles(Planning planning, Collection<String> filePaths, boolean areUndescribedRecordingsAdded) {
        List<ScannedItem> transcriptionFiles = new ArrayList<>();
        Map<String, ScannedItem> otherFiles = new LinkedHashMap<>();
        for (String filePath : filePaths) {
            ScannedItem file = planning.itemAt(filePath);
            boolean isTranscription = planning.transcriptions.containsKey(filePath) && planning.options.instantiationGrouping() == InstantiationGrouping.ONE_PER_FILE;
            if (isTranscription) transcriptionFiles.add(file);
            else otherFiles.put(filePath, file);
        }
        if (areUndescribedRecordingsAdded) {
            for (ScannedItem transcriptionFile : transcriptionFiles) {
                RecognizedTranscription transcription = planning.transcriptions.get(transcriptionFile.relativePath());
                if (transcription.foundRecordings() == null) continue;
                List<String> recordingPaths = transcription.foundRecordings().recordingRelativePaths();
                boolean isRecordingDescribed = recordingPaths.stream().anyMatch(recordingPath -> planning.isAssociated(recordingPath) || otherFiles.containsKey(recordingPath));
                if (!isRecordingDescribed) otherFiles.put(recordingPaths.get(0), planning.itemAt(recordingPaths.get(0)));
            }
        }

        List<List<ScannedItem>> instantiationGroups = new ArrayList<>();
        if (planning.options.instantiationGrouping() == InstantiationGrouping.ONE_FOR_ALL) {
            instantiationGroups.add(List.copyOf(otherFiles.values()));
        } else {
            Map<String, List<ScannedItem>> splitRecordingByPath = new HashMap<>();
            if (planning.options.areSplitRecordingsGrouped()) {
                for (List<ScannedItem> splitRecording : SplitRecordingDetector.splitRecordingsAmong(otherFiles.values())) {
                    splitRecording.forEach(part -> splitRecordingByPath.put(part.relativePath(), splitRecording));
                }
            }
            Set<String> groupedPaths = new HashSet<>();
            for (ScannedItem file : otherFiles.values()) {
                if (groupedPaths.contains(file.relativePath())) continue;
                List<ScannedItem> group = splitRecordingByPath.getOrDefault(file.relativePath(), List.of(file));
                group.forEach(part -> groupedPaths.add(part.relativePath()));
                instantiationGroups.add(group);
            }
        }

        // the base names that share a Record or an event: an event for several is named after the folder
        Map<String, Set<String>> baseNamesByEventKey = new HashMap<>();
        for (List<ScannedItem> group : instantiationGroups) {
            baseNamesByEventKey.computeIfAbsent(eventKeyOf(planning, group), absentKey -> new HashSet<>()).add(TextNormalizer.fold(baseNameOf(group)));
        }
        for (List<ScannedItem> group : instantiationGroups) {
            if (group.isEmpty()) continue;
            AssociationPlan plan = planOf(planning, group.stream().map(ScannedItem::relativePath).toList());
            String baseName = baseNameOf(group);
            String fileName = group.size() == 1 ? group.get(0).name() : baseName;
            String date = firstEstimatedDateOf(planning, group.get(0));
            plan.instantiation = PlannedEntity.create(new NewEntityDto(null, applied(planning.nameTemplates.instantiation(), fileName, baseName, date), null, null));
            completeChain(planning, plan, group.get(0), baseName, fileName, date, baseNamesByEventKey.get(eventKeyOf(planning, group)).size() > 1);
            for (ScannedItem file : group) planning.recordResourceByPath.put(file.relativePath(), plan.recordResource);
            planning.plans.add(plan);
        }
        for (ScannedItem transcriptionFile : transcriptionFiles) addPlanOfTranscription(planning, transcriptionFile);
    }

    private static AssociationPlan planOf(Planning planning, List<String> relativePaths) {
        AssociationPlan plan = new AssociationPlan();
        plan.definedFolderIri = planning.definedFolderIri;
        plan.relativePaths = relativePaths;
        plan.areAlreadyIncludedFilesMoved = planning.options.areAlreadyIncludedFilesMoved();
        plan.eventLinkPropertyIri = planning.options.eventLinkPropertyIri();
        return plan;
    }

    private static String baseNameOf(List<ScannedItem> group) {
        return FileNames.commonBaseNameOf(group.stream().map(ScannedItem::name).toList());
    }

    private static String applied(String nameTemplate, String fileName, String baseName, String date) {
        return nameTemplate.replace("{fileName}", fileName).replace("{baseName}", baseName).replace("{date}", date == null ? "" : date).trim();
    }

    // =========================
    //  Record, record set, event
    // =========================

    /** The Record and the event of an Instantiation, existing or new. */
    private void completeChain(Planning planning, AssociationPlan plan, ScannedItem firstFile, String baseName, String fileName, String date, boolean isEventOfSeveralNames) {
        String folder = RelativePath.parentOf(firstFile.relativePath());
        String recordKey = switch (planning.options.recordGrouping()) {
            case PER_INSTANTIATION -> firstFile.relativePath();
            case PER_BASE_NAME -> folder + "/" + TextNormalizer.fold(baseName);
            case ONE_FOR_ALL -> "";
        };
        boolean isRecordKnown = planning.recordResourceByKey.containsKey(recordKey);
        plan.recordResource = planning.recordResourceByKey.computeIfAbsent(recordKey, absentKey -> {
            DescribableEntity existingRecord = planning.options.recordGrouping() == RecordGrouping.PER_BASE_NAME ? recordOfSameBaseName(planning, firstFile, baseName) : null;
            return existingRecord != null ? PlannedEntity.existing(existingRecord.iri())
                    : PlannedEntity.create(new NewEntityDto(RicoDescriptionTerms.RECORD.stringValue(), applied(planning.nameTemplates.recordResource(), fileName, baseName, date), null, null));
        });
        if (!plan.recordResource.isNew()) return; // it has its place and its event
        if (isRecordKnown) return;                // linked with the first Instantiation
        plan.containingRecordResource = recordSetOfFolder(planning, folder);

        String eventKey = eventKeyOf(planning, List.of(firstFile));
        plan.event = planning.eventByKey.computeIfAbsent(eventKey, absentKey -> Optional.ofNullable(eventOf(planning, firstFile, folder,
                isEventOfSeveralNames && !folder.isEmpty() ? RelativePath.nameOf(folder) : baseName, fileName, date))).orElse(null);
    }

    private static String eventKeyOf(Planning planning, List<ScannedItem> group) {
        ScannedItem firstFile = group.isEmpty() ? null : group.get(0);
        return switch (planning.options.eventGrouping()) {
            case PER_RECORD -> firstFile == null ? "" : planning.options.recordGrouping() == RecordGrouping.ONE_FOR_ALL ? "" : planning.options.recordGrouping() == RecordGrouping.PER_INSTANTIATION
                    ? firstFile.relativePath() : RelativePath.parentOf(firstFile.relativePath()) + "/" + TextNormalizer.fold(baseNameOf(group));
            case PER_FOLDER -> firstFile == null ? "" : RelativePath.parentOf(firstFile.relativePath());
            case ONE_FOR_ALL, EXISTING, NONE -> "";
        };
    }

    private PlannedEntity eventOf(Planning planning, ScannedItem firstFile, String folder, String baseName, String fileName, String date) {
        if (planning.options.eventGrouping() == EventGrouping.NONE) return null;
        if (planning.options.eventGrouping() == EventGrouping.EXISTING) {
            if (planning.options.existingEventIri() == null) throw new BadRequestException("Choose the event.");
            return PlannedEntity.existing(SimpleValueFactory.getInstance().createIRI(planning.options.existingEventIri()));
        }
        IRI existingEvent = existingEventOf(planning, firstFile, folder);
        if (existingEvent != null) return PlannedEntity.existing(existingEvent);
        return PlannedEntity.create(new NewEntityDto(RicoDescriptionTerms.ACTIVITY.stringValue(), applied(planning.nameTemplates.event(), fileName, baseName, date), date, null));
    }

    /** The Record of a file with the same base name in the same folder, when there is only one. */
    private DescribableEntity recordOfSameBaseName(Planning planning, ScannedItem file, String baseName) {
        String foldedBaseName = TextNormalizer.fold(baseName);
        Set<DescribableEntity> records = new LinkedHashSet<>();
        for (ScannedItem otherFile : planning.snapshot.itemsIn(RelativePath.parentOf(file.relativePath()))) {
            if (otherFile.isFolder() || otherFile.relativePath().equals(file.relativePath()) || planning.transcriptions.containsKey(otherFile.relativePath())) continue;
            if (TextNormalizer.fold(FileNames.baseNameOf(otherFile.name())).equals(foldedBaseName)) records.addAll(planning.recordResourcesOfFile(otherFile.relativePath()));
        }
        return records.size() == 1 ? records.iterator().next() : null;
    }

    /** The record set of the folder, or of the closest folder above that has one. */
    private PlannedEntity recordSetOfFolder(Planning planning, String folder) {
        Set<String> recordSetTypes = ontologyService.typeIriAndSubtypeIris(RicoDescriptionTerms.RECORD_SET.stringValue());
        for (String currentFolder = folder; currentFolder != null; currentFolder = RelativePath.parentOf(currentFolder)) {
            for (FolderAssociation folderAssociation : planning.associationIndex.folderAssociationsAt(planning.definedFolderIri, currentFolder)) {
                DescribableEntity entity = planning.describableEntityIndex.entityOf(folderAssociation.entity());
                if (entity != null && folderAssociation.folderRole() == FolderRole.RECORD_RESOURCE && recordSetTypes.contains(entity.typeIri())) return PlannedEntity.existing(entity.iri());
            }
        }
        return null;
    }

    /** The only event of the folder, unless the date of the file contradicts it; else the only event of the day of the file. */
    private IRI existingEventOf(Planning planning, ScannedItem file, String folder) {
        List<EstimatedDateDto> estimatedDates = estimatedDatesOf(planning, file);
        LocalDate reliableDate = estimatedDates.stream().filter(date -> date.origin() != FileDateOrigin.CREATED && date.origin() != FileDateOrigin.MODIFIED)
                .map(date -> LocalDate.parse(date.date())).findFirst().orElse(null);
        LocalDate anyDate = estimatedDates.isEmpty() ? null : LocalDate.parse(estimatedDates.get(0).date());

        Set<DescribableEntity> eventsOfFolder = new LinkedHashSet<>();
        for (FolderAssociation folderAssociation : planning.associationIndex.folderAssociationsAt(planning.definedFolderIri, folder)) {
            if (folderAssociation.folderRole() == FolderRole.RECORD_RESOURCE) eventsOfFolder.addAll(planning.describableEntityIndex.eventsAbove(folderAssociation.entity()));
        }
        if (eventsOfFolder.size() == 1) {
            DescribableEntity event = eventsOfFolder.iterator().next();
            if (reliableDate == null || event.date() == null || contains(event, reliableDate)) return event.iri();
        }
        Set<DescribableEntity> eventsOfOtherFiles = new LinkedHashSet<>();
        for (ScannedItem otherFile : planning.snapshot.itemsIn(folder)) {
            if (otherFile.isFolder() || otherFile.relativePath().equals(file.relativePath())) continue;
            for (DescribableEntity recordResource : planning.recordResourcesOfFile(otherFile.relativePath())) {
                eventsOfOtherFiles.addAll(planning.describableEntityIndex.eventsAbove(recordResource.iri()));
            }
        }
        if (eventsOfOtherFiles.size() == 1) {
            DescribableEntity event = eventsOfOtherFiles.iterator().next();
            LocalDate dateToCompare = reliableDate != null ? reliableDate : anyDate;
            if (event.date() == null || dateToCompare != null && contains(event, dateToCompare)) return event.iri();
        }
        if (reliableDate == null) return null;
        List<DescribableEntity> eventsOfDay = planning.describableEntityIndex.entitiesOfLevel(DescriptionLevel.EVENT).stream()
                .filter(event -> event.date() != null && event.date().isDayPrecise() && contains(event, reliableDate)).toList();
        return eventsOfDay.size() == 1 ? eventsOfDay.get(0).iri() : null;
    }

    private static boolean contains(DescribableEntity event, LocalDate day) {
        return !day.isBefore(event.date().start()) && !day.isAfter(event.date().end());
    }

    private List<EstimatedDateDto> estimatedDatesOf(Planning planning, ScannedItem item) {
        ScannedItem itemToRead = item.isFolder() ? planning.snapshot.filesInside(item.relativePath()).stream().findFirst().orElse(item) : item;
        List<EstimatedDateDto> estimatedDates = new ArrayList<>(FolderItemService.estimatedDatesOf(planning.definedFolder, itemToRead,
                itemToRead.isFolder() ? null : embeddedMetadataReader.read(itemToRead.pathOnDisk())));
        if (item.isFolder()) { // the date in its own name first
            LocalDate dateInName = FileDateEstimator.dateInName(item.name(), planning.definedFolder.settings().fileNameDateFormat());
            if (dateInName != null) {
                estimatedDates.removeIf(date -> date.origin() == FileDateOrigin.FOLDER_NAME);
                estimatedDates.add(0, new EstimatedDateDto(dateInName.toString(), FileDateOrigin.FOLDER_NAME));
            }
        }
        return estimatedDates;
    }

    private String firstEstimatedDateOf(Planning planning, ScannedItem item) {
        List<EstimatedDateDto> estimatedDates = estimatedDatesOf(planning, item);
        return estimatedDates.isEmpty() ? null : estimatedDates.get(0).date();
    }

    // =========================
    //  Transcriptions
    // =========================

    private void addPlanOfTranscription(Planning planning, ScannedItem file) {
        RecognizedTranscription transcription = planning.transcriptions.get(file.relativePath());
        List<String> recordingPaths = transcription.foundRecordings() == null ? List.of() : transcription.foundRecordings().recordingRelativePaths();
        String baseName = recordingPaths.isEmpty() ? FileNames.baseNameOf(file.name()) : FileNames.commonBaseNameOf(recordingPaths.stream().map(RelativePath::nameOf).toList());

        AssociationPlan plan = planOf(planning, List.of(file.relativePath()));
        plan.instantiation = PlannedEntity.create(new NewEntityDto(null, applied(planning.nameTemplates.instantiation(), file.name(), FileNames.baseNameOf(file.name()),
                firstEstimatedDateOf(planning, file)), null, null));
        plan.isTranscription = true;
        plan.transcribedRecordResource = recordResourceOfRecordings(planning, recordingPaths);
        Object key = !planning.options.areTranscriptionsGrouped() || recordingPaths.isEmpty() ? file.relativePath() : plan.transcribedRecordResource == null ? recordingPaths.get(0)
                : plan.transcribedRecordResource.isNew() ? plan.transcribedRecordResource : plan.transcribedRecordResource.existingIri;
        boolean isRecordKnown = planning.transcriptionRecordByKey.containsKey(key);
        plan.recordResource = planning.transcriptionRecordByKey.computeIfAbsent(key, absentKey -> {
            DescribableEntity existingRecord = planning.options.areTranscriptionsGrouped() ? recordOfOtherTranscription(planning, file, recordingPaths) : null;
            return existingRecord != null ? PlannedEntity.existing(existingRecord.iri())
                    : PlannedEntity.create(new NewEntityDto(RicoDescriptionTerms.RECORD.stringValue(), "Transcription of " + baseName, null, null));
        });
        if (plan.recordResource.isNew() && !isRecordKnown) plan.containingRecordResource = recordSetOfFolder(planning, RelativePath.parentOf(file.relativePath()));
        planning.plans.add(plan);
    }

    /** That of the recordings, planned in the same change or existing; null when they have none, or not the same. */
    private static PlannedEntity recordResourceOfRecordings(Planning planning, List<String> recordingPaths) {
        for (String recordingPath : recordingPaths) {
            PlannedEntity plannedRecordResource = planning.recordResourceByPath.get(recordingPath);
            if (plannedRecordResource != null) return plannedRecordResource;
        }
        Set<DescribableEntity> recordResources = new LinkedHashSet<>();
        for (String recordingPath : recordingPaths) recordResources.addAll(planning.recordResourcesOfFile(recordingPath));
        return recordResources.size() == 1 ? PlannedEntity.existing(recordResources.iterator().next().iri()) : null;
    }

    /** The Record of another transcription of the same recording: an export of the same work. */
    private static DescribableEntity recordOfOtherTranscription(Planning planning, ScannedItem file, List<String> recordingPaths) {
        if (recordingPaths.isEmpty()) return null;
        Set<DescribableEntity> recordsOfRecordings = new HashSet<>();
        recordingPaths.forEach(recordingPath -> recordsOfRecordings.addAll(planning.recordResourcesOfFile(recordingPath)));
        Set<DescribableEntity> records = new LinkedHashSet<>();
        for (RecognizedTranscription otherTranscription : planning.transcriptions.values()) {
            if (otherTranscription.relativePath().equals(file.relativePath()) || otherTranscription.foundRecordings() == null) continue;
            List<String> otherRecordingPaths = otherTranscription.foundRecordings().recordingRelativePaths();
            boolean isOfSameRecording = !Collections.disjoint(otherRecordingPaths, recordingPaths)
                    || otherRecordingPaths.stream().anyMatch(otherRecordingPath -> !Collections.disjoint(planning.recordResourcesOfFile(otherRecordingPath), recordsOfRecordings));
            if (!isOfSameRecording) continue;
            records.addAll(planning.recordResourcesOfFile(otherTranscription.relativePath()));
        }
        records.removeAll(recordsOfRecordings);
        return records.size() == 1 ? records.iterator().next() : null;
    }

    // =========================
    //  Folders
    // =========================

    private void addPlanOfFolderAsOneInstantiation(Planning planning, String folderPath, Collection<String> filePathsToInclude) {
        ScannedItem folder = planning.itemAt(folderPath);
        List<ScannedItem> filesInside = planning.snapshot.filesInside(folderPath);
        if (filesInside.isEmpty()) throw new BadRequestException("The folder has no file.");
        String folderName = folderPath.isEmpty() ? planning.definedFolder.name() : folder.name();
        String date = firstEstimatedDateOf(planning, folder);
        AssociationPlan plan = planOf(planning, List.of(folderPath));
        plan.folderRole = FolderRole.INSTANTIATION;
        plan.excludedRelativePaths = filesInside.stream().map(ScannedItem::relativePath).filter(filePath -> !filePathsToInclude.contains(filePath)).collect(Collectors.toCollection(LinkedHashSet::new));
        plan.instantiation = PlannedEntity.create(new NewEntityDto(null, applied(planning.nameTemplates.instantiation(), folderName, folderName, date), null, null));
        plan.recordResource = PlannedEntity.create(new NewEntityDto(RicoDescriptionTerms.RECORD.stringValue(), applied(planning.nameTemplates.recordResource(), folderName, folderName, date), null, null));
        plan.containingRecordResource = folderPath.isEmpty() ? null : recordSetOfFolder(planning, RelativePath.parentOf(folderPath));
        plan.event = eventOf(planning, filesInside.get(0), folderPath, folderName, folderName, date);
        planning.plans.add(plan);
    }

    private void addPlanOfFolderAsRecordResource(Planning planning, String folderPath) {
        ScannedItem folder = planning.itemAt(folderPath);
        String folderName = folderPath.isEmpty() ? planning.definedFolder.name() : folder.name();
        AssociationPlan plan = planOf(planning, List.of(folderPath));
        plan.folderRole = FolderRole.RECORD_RESOURCE;
        plan.recordResource = PlannedEntity.create(new NewEntityDto(RicoDescriptionTerms.RECORD_SET.stringValue(), folderName, null, null));
        plan.containingRecordResource = folderPath.isEmpty() ? null : recordSetOfFolder(planning, RelativePath.parentOf(folderPath));
        // a folder of folders is not the result of one event
        List<ScannedItem> recordings = planning.snapshot.itemsIn(folderPath).stream().filter(item -> !item.isFolder() && MediaKind.ofFileName(item.name()).isRecording()).toList();
        if (!recordings.isEmpty()) plan.event = eventOf(planning, recordings.get(0), folderPath, folderName, folderName, firstEstimatedDateOf(planning, folder));
        planning.plans.add(plan);
    }

    /** Only images with consecutive numbers, or the folders of a camera card. */
    static boolean isOneInstantiationLikely(FolderSnapshot snapshot, String folderPath) {
        List<ScannedItem> content = snapshot.itemsIn(folderPath);
        if (content.stream().anyMatch(item -> item.isFolder() && CAMERA_CARD_FOLDER_NAMES.contains(item.name().toLowerCase(Locale.ROOT)))) return true;
        if (content.size() < 2 || content.stream().anyMatch(item -> item.isFolder() || MediaKind.ofFileName(item.name()) != MediaKind.STILL_IMAGE)) return false;
        List<Long> numbers = new ArrayList<>();
        for (ScannedItem image : content) {
            String digits = FileNames.baseNameOf(image.name()).replaceFirst("^.*?(\\d{1,15})\\D*$", "$1");
            if (!digits.matches("\\d{1,15}")) return false;
            numbers.add(Long.parseLong(digits));
        }
        List<Long> distinctNumbers = numbers.stream().distinct().sorted().toList();
        return distinctNumbers.size() >= 2 && distinctNumbers.get(distinctNumbers.size() - 1) - distinctNumbers.get(0) == distinctNumbers.size() - 1;
    }

    // =========================
    //  One item
    // =========================

    /**
     * The request already filled in for a file (or for several, as one instantiation), or for a folder.
     *
     * @param folderRole folders only; null: the likely one
     */
    public AssociationProposalDto proposalFor(String definedFolderIri, List<String> relativePaths, FolderRole folderRole) {
        if (relativePaths == null || relativePaths.isEmpty()) throw new BadRequestException("No file is given.");
        List<String> normalizedPaths = relativePaths.stream().map(RelativePath::normalize).distinct().toList();
        boolean isOneInstantiation = normalizedPaths.size() > 1;
        GroupingOptionsDto options = new GroupingOptionsDto(isOneInstantiation ? InstantiationGrouping.ONE_FOR_ALL : InstantiationGrouping.ONE_PER_FILE, true, false,
                RecordGrouping.PER_BASE_NAME, true, EventGrouping.PER_FOLDER, null, null, false);
        Planning planning = new Planning(definedFolderIri, options);
        ScannedItem firstItem = planning.itemAt(normalizedPaths.get(0));
        boolean isLikely = firstItem.isFolder() && isOneInstantiationLikely(planning.snapshot, firstItem.relativePath());
        List<ProposedFolderFileDto> filesOfFolder = List.of();
        String transcribedRecordingName = null;
        if (firstItem.isFolder()) {
            FolderRole proposedRole = folderRole != null ? folderRole : isLikely ? FolderRole.INSTANTIATION : FolderRole.RECORD_RESOURCE;
            if (proposedRole == FolderRole.INSTANTIATION) {
                filesOfFolder = planning.snapshot.filesInside(firstItem.relativePath()).stream().map(file -> new ProposedFolderFileDto(file.relativePath(), file.sizeInBytes(),
                        planning.isAssociated(file.relativePath()) ? "already has an instantiation" : planning.transcriptions.containsKey(file.relativePath()) ? "is a transcription" : null)).toList();
                addPlanOfFolderAsOneInstantiation(planning, firstItem.relativePath(),
                        filesOfFolder.stream().filter(file -> file.reasonLeftOut() == null).map(ProposedFolderFileDto::relativePath).collect(Collectors.toSet()));
            } else addPlanOfFolderAsRecordResource(planning, firstItem.relativePath());
        } else {
            addPlansOfFiles(planning, normalizedPaths, true);
            RecognizedTranscription transcription = isOneInstantiation ? null : planning.transcriptions.get(firstItem.relativePath());
            if (transcription != null && transcription.foundRecordings() != null) transcribedRecordingName = RelativePath.nameOf(transcription.foundRecordings().recordingRelativePaths().get(0));
        }
        AssociationPlan plan = planning.plans.get(planning.plans.size() - 1);
        AssociationPlan planOfRecording = planning.plans.stream().filter(otherPlan -> otherPlan != plan && otherPlan.recordResource == plan.transcribedRecordResource).findFirst().orElse(null);
        FileAssociationRequest request = toRequest(plan, planOfRecording);
        List<EstimatedDateDto> estimatedDates = estimatedDatesOf(planning, firstItem);
        return new AssociationProposalDto(request, referencedEntitiesOf(planning, planning.plans), estimatedDates, FileDateEstimator.isDoubtful(estimatedDates), isLikely, filesOfFolder, transcribedRecordingName);
    }

    private static FileAssociationRequest toRequest(AssociationPlan plan, AssociationPlan planOfRecording) {
        return new FileAssociationRequest(plan.definedFolderIri, plan.relativePaths, plan.folderRole, List.copyOf(plan.excludedRelativePaths), toChoice(plan.instantiation),
                toChoice(plan.recordResource), iriOf(plan.containingRecordResource), toChoice(plan.event), plan.eventLinkPropertyIri, plan.areAlreadyIncludedFilesMoved, plan.isTranscription,
                iriOf(plan.transcribedRecordResource), planOfRecording == null ? null : toRequest(planOfRecording, null));
    }

    private static EntityChoiceDto toChoice(PlannedEntity plannedEntity) {
        return plannedEntity == null ? null : new EntityChoiceDto(iriOf(plannedEntity), plannedEntity.newEntity);
    }

    private static String iriOf(PlannedEntity plannedEntity) {
        return plannedEntity == null || plannedEntity.isNew() ? null : plannedEntity.existingIri.stringValue();
    }

    private static List<DescribedEntityDto> referencedEntitiesOf(Planning planning, List<AssociationPlan> plans) {
        Set<IRI> referencedIris = new LinkedHashSet<>();
        for (AssociationPlan plan : plans) {
            for (PlannedEntity plannedEntity : Arrays.asList(plan.instantiation, plan.recordResource, plan.containingRecordResource, plan.event, plan.transcribedRecordResource)) {
                if (plannedEntity != null && !plannedEntity.isNew()) referencedIris.add(plannedEntity.existingIri);
            }
        }
        // the event of an existing Record is shown with it
        for (IRI iri : List.copyOf(referencedIris)) {
            planning.describableEntityIndex.eventsAbove(iri).forEach(event -> referencedIris.add(event.iri()));
        }
        return referencedIris.stream().map(planning.describableEntityIndex::entityOf).filter(Objects::nonNull).map(DescribableEntity::toDto).toList();
    }

    // =========================
    //  Sure suggestions
    // =========================

    /** The plans of split recordings and of transcriptions, with those of their recordings that are not described yet. */
    List<AssociationPlan> planSureSuggestions(String definedFolderIri, Collection<String> relativePaths) {
        Planning planning = new Planning(definedFolderIri, GroupingOptionsDto.DEFAULT);
        addPlansOfFiles(planning, relativePaths, true);
        return planning.plans;
    }
}
