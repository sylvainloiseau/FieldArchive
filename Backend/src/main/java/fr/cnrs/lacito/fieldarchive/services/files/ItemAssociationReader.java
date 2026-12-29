package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.services.files.DescribableEntityIndex.DescribableEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FolderAssociation;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.Inclusion;
import org.eclipse.rdf4j.model.IRI;

import java.util.*;

/** Turns the associations of a path into what the Files page shows: the entity, the chain above it, the rank of the file. */
final class ItemAssociationReader {

    private final FileAssociationIndex associationIndex;
    private final DescribableEntityIndex describableEntityIndex;
    private final FilePresence filePresence;
    private final Map<IRI, Map<IRI, Integer>> fileRankByInstantiation = new HashMap<>();

    ItemAssociationReader(FileIndexService.FileIndexes indexes, FilePresence filePresence) {
        this.associationIndex = indexes.associations();
        this.describableEntityIndex = indexes.describableEntities();
        this.filePresence = filePresence;
    }

    List<ItemAssociationDto> associationsOfFile(String definedFolderIri, String relativePath) {
        List<ItemAssociationDto> associations = new ArrayList<>();
        Set<IRI> knownInstantiations = new HashSet<>();
        for (FileEntity file : associationIndex.filesAt(definedFolderIri, relativePath)) {
            for (Inclusion inclusion : file.inclusions) {
                IRI instantiation = inclusion.instantiation();
                if (!knownInstantiations.add(instantiation)) continue; // another File for the same path, in another data source
                associations.add(new ItemAssociationDto(null, file.iri.stringValue(), describedEntityOf(instantiation, DescriptionLevel.INSTANTIATION),
                        recordResourcesOf(instantiation), eventsOfInstantiation(instantiation), rankOf(file, instantiation),
                        associationIndex.filesOfInstantiation(instantiation).size(), filePresence.missingFileCountOf(instantiation), 0,
                        inclusion.dataSourceKind(), inclusion.dataSourceShortName()));
            }
        }
        return associations;
    }

    /** @param snapshot to count the files of the folder that its instantiation does not include; null when there is none */
    List<ItemAssociationDto> associationsOfFolder(String definedFolderIri, String relativePath, FolderSnapshot snapshot) {
        List<ItemAssociationDto> associations = new ArrayList<>();
        for (FolderAssociation folderAssociation : associationIndex.folderAssociationsAt(definedFolderIri, relativePath)) {
            IRI entity = folderAssociation.entity();
            boolean isInstantiation = folderAssociation.folderRole() == FolderRole.INSTANTIATION;
            int notIncludedFileCount = 0;
            if (isInstantiation && snapshot != null) {
                notIncludedFileCount = (int) snapshot.filesInside(relativePath).stream().filter(file -> !isIncludedIn(definedFolderIri, file.relativePath(), entity)).count();
            }
            associations.add(new ItemAssociationDto(folderAssociation.folderRole(), null,
                    describedEntityOf(entity, isInstantiation ? DescriptionLevel.INSTANTIATION : DescriptionLevel.RECORD_RESOURCE),
                    isInstantiation ? recordResourcesOf(entity) : toDtos(describableEntityIndex.containersOf(entity)),
                    isInstantiation ? eventsOfInstantiation(entity) : toDtos(describableEntityIndex.eventsAbove(entity)), 0,
                    isInstantiation ? associationIndex.filesOfInstantiation(entity).size() : 0, isInstantiation ? filePresence.missingFileCountOf(entity) : 0,
                    notIncludedFileCount, folderAssociation.dataSourceKind(), folderAssociation.dataSourceShortName()));
        }
        return associations;
    }

    boolean isIncludedIn(String definedFolderIri, String relativePath, IRI instantiation) {
        return associationIndex.filesAt(definedFolderIri, relativePath).stream()
                .anyMatch(file -> file.inclusions.stream().anyMatch(inclusion -> inclusion.instantiation().equals(instantiation)));
    }

    private int rankOf(FileEntity file, IRI instantiation) {
        return fileRankByInstantiation.computeIfAbsent(instantiation, absentInstantiation -> {
            Map<IRI, Integer> rankByFile = new HashMap<>();
            for (FileEntity fileOfInstantiation : associationIndex.filesOfInstantiation(instantiation)) rankByFile.put(fileOfInstantiation.iri, rankByFile.size() + 1);
            return rankByFile;
        }).getOrDefault(file.iri, 1);
    }

    /** An entity of an unexpected type (or of none) is still named, by its IRI. */
    DescribedEntityDto describedEntityOf(IRI entity, DescriptionLevel expectedLevel) {
        DescribableEntity describableEntity = describableEntityIndex.entityOf(entity);
        return describableEntity != null ? describableEntity.toDto()
                : new DescribedEntityDto(entity.stringValue(), entity.stringValue(), expectedLevel, null, null, null, null);
    }

    List<DescribedEntityDto> recordResourcesOf(IRI instantiation) {
        return toDtos(describableEntityIndex.recordResourcesOfInstantiation(instantiation));
    }

    List<DescribedEntityDto> eventsOfInstantiation(IRI instantiation) {
        return toDtos(describableEntityIndex.recordResourcesOfInstantiation(instantiation).stream()
                .flatMap(recordResource -> describableEntityIndex.eventsAbove(recordResource.iri()).stream()).distinct().toList());
    }

    static List<DescribedEntityDto> toDtos(List<DescribableEntity> entities) {
        return entities.stream().map(DescribableEntity::toDto).toList();
    }
}
