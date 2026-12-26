package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.EntityWithoutFileDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.EntityWithoutFilePageDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FileCandidateDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DescriptionLevel;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderRole;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.candidate.DescriptionCandidateService;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.utils.NaturalOrder;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The reverse view (files-page.md §3.7): the Instantiations that include no File and are not stored in a folder, with
 * the files of the scanned folders that may be theirs. An analogue instantiation (a tape) is left out.
 */
@Service
public class EntityWithoutFileService {

    private static final int MAXIMUM_CANDIDATE_COUNT = 5;

    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;

    public EntityWithoutFileService(FileIndexService fileIndexService, FolderScanService folderScanService) {
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
    }

    /** By data source, then by name. */
    static List<DescribableEntity> instantiationsWithoutFile(FileIndexService.FileIndexes indexes) {
        return indexes.describableEntities().entitiesOfLevel(DescriptionLevel.INSTANTIATION).stream()
                .filter(instantiation -> indexes.associations().filesOfInstantiation(instantiation.iri()).isEmpty()
                        && indexes.associations().folderAssociationsOf(instantiation.iri()).stream().noneMatch(folder -> folder.folderRole() == FolderRole.INSTANTIATION)
                        && !indexes.describableEntities().isAnalogueInstantiation(instantiation.iri()))
                .sorted(Comparator.comparing((DescribableEntity instantiation) -> String.valueOf(instantiation.dataSourceShortName())).thenComparing(DescribableEntity::name, NaturalOrder.COMPARATOR))
                .toList();
    }

    public EntityWithoutFilePageDto listEntitiesWithoutFile(String dataSourceShortName, String searchText, int offset, int limit) {
        FileIndexService.FileIndexes indexes = fileIndexService.currentIndexes();
        String foldedSearchText = searchText == null ? "" : TextNormalizer.fold(searchText.trim());
        List<DescribableEntity> instantiations = instantiationsWithoutFile(indexes).stream()
                .filter(instantiation -> dataSourceShortName == null || dataSourceShortName.isBlank() || dataSourceShortName.equals(instantiation.dataSourceShortName()))
                .filter(instantiation -> foldedSearchText.isEmpty() || TextNormalizer.fold(instantiation.name()).contains(foldedSearchText)
                        || indexes.describableEntities().recordResourcesOfInstantiation(instantiation.iri()).stream().anyMatch(record -> TextNormalizer.fold(record.name()).contains(foldedSearchText)))
                .toList();
        List<DescribableEntity> pageOfInstantiations = instantiations.stream().skip(Math.max(0, offset)).limit(Math.min(Math.max(1, limit), 500)).toList();
        Map<DescribableEntity, List<FileCandidateDto>> fileCandidatesByInstantiation = fileCandidatesOf(pageOfInstantiations, indexes);
        ItemAssociationReader reader = new ItemAssociationReader(indexes, null);
        return new EntityWithoutFilePageDto(pageOfInstantiations.stream().map(instantiation -> new EntityWithoutFileDto(instantiation.toDto(),
                reader.recordResourcesOf(instantiation.iri()), reader.eventsOfInstantiation(instantiation.iri()), fileCandidatesByInstantiation.getOrDefault(instantiation, List.of()))).toList(),
                instantiations.size());
    }

    /** The files with the path, then with the name, that the Instantiation gives. */
    private Map<DescribableEntity, List<FileCandidateDto>> fileCandidatesOf(List<DescribableEntity> instantiations, FileIndexService.FileIndexes indexes) {
        Map<String, Set<DescribableEntity>> instantiationsByFileName = new HashMap<>();
        for (DescribableEntity instantiation : instantiations) {
            List<String> names = new ArrayList<>(instantiation.identifiers());
            names.add(instantiation.name());
            for (String name : names) {
                String path = name.replace('\\', '/');
                instantiationsByFileName.computeIfAbsent(TextNormalizer.fold(path.substring(path.lastIndexOf('/') + 1)), absentName -> new LinkedHashSet<>()).add(instantiation);
            }
        }
        Map<DescribableEntity, List<FileCandidateDto>> fileCandidatesByInstantiation = new HashMap<>();
        for (StoredDefinedFolder definedFolder : indexes.associations().definedFolderByIri().values()) {
            String definedFolderIri = definedFolder.iri().stringValue();
            FolderSnapshot snapshot = folderScanService.snapshotOf(definedFolderIri);
            if (snapshot == null) continue;
            for (ScannedItem file : snapshot.files()) {
                for (DescribableEntity instantiation : instantiationsByFileName.getOrDefault(TextNormalizer.fold(file.name()), Set.of())) {
                    boolean isSamePath = instantiation.identifiers().stream().anyMatch(identifier -> DescriptionCandidateService.isSamePath(identifier, file.relativePath()));
                    fileCandidatesByInstantiation.computeIfAbsent(instantiation, absentInstantiation -> new ArrayList<>()).add(new FileCandidateDto(definedFolderIri, definedFolder.name(),
                            file.relativePath(), isSamePath ? CandidateReason.SAME_PATH : CandidateReason.SAME_FILE_NAME, indexes.associations().isFileAssociated(definedFolderIri, file.relativePath())));
                }
            }
        }
        fileCandidatesByInstantiation.replaceAll((instantiation, fileCandidates) -> fileCandidates.stream()
                .sorted(Comparator.comparingInt((FileCandidateDto fileCandidate) -> -fileCandidate.reason().weight).thenComparing(FileCandidateDto::isAlreadyAssociated))
                .limit(MAXIMUM_CANDIDATE_COUNT).toList());
        return fileCandidatesByInstantiation;
    }
}
