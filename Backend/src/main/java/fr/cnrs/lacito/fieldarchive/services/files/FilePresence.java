package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderAvailability;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.LocationReference;
import org.eclipse.rdf4j.model.IRI;

import java.util.HashMap;
import java.util.Map;

/**
 * Whether the associated files and folders are on the disk. A file that the filters leave out is not missing, and
 * nothing is deduced from a folder that is not available. Its answers are kept: one instance serves one request, or
 * one snapshot.
 */
final class FilePresence {

    private final FileAssociationIndex associationIndex;
    private final FolderScanService folderScanService;
    private final Map<String, Boolean> isFolderAvailableByIri = new HashMap<>();
    private final Map<String, Boolean> isOnDiskByLocation = new HashMap<>();
    private final Map<IRI, Integer> missingFileCountByInstantiation = new HashMap<>();

    FilePresence(FileAssociationIndex associationIndex, FolderScanService folderScanService) {
        this.associationIndex = associationIndex;
        this.folderScanService = folderScanService;
    }

    boolean isFolderAvailable(String definedFolderIri) {
        return isFolderAvailableByIri.computeIfAbsent(definedFolderIri, absentIri -> {
            StoredDefinedFolder definedFolder = associationIndex.definedFolderByIri().get(definedFolderIri);
            return definedFolder != null && FolderAvailabilityChecker.availabilityOf(definedFolder.rootPath()).availability() == FolderAvailability.AVAILABLE;
        });
    }

    /** The defined folder is available and the item is not in it. */
    boolean isMissing(LocationReference location) {
        return isFolderAvailable(location.definedFolderIri()) && !isOnDisk(location);
    }

    boolean isOnDisk(LocationReference location) {
        return isFolderAvailable(location.definedFolderIri()) && isOnDiskByLocation.computeIfAbsent(location.definedFolderIri() + " " + location.relativePath(), absentKey -> {
            FolderSnapshot snapshot = folderScanService.snapshotOf(location.definedFolderIri());
            if (snapshot != null && snapshot.itemAt(location.relativePath()) != null) return true;
            return DiskPaths.findOnDisk(associationIndex.definedFolderByIri().get(location.definedFolderIri()).rootPath(), location.relativePath()) != null;
        });
    }

    /** A File with several locations (identical copies) is missing only when all of them are. */
    boolean isMissing(FileEntity file) {
        return !file.locations.isEmpty() && file.locations.stream().allMatch(this::isMissing);
    }

    int missingFileCountOf(IRI instantiation) {
        return missingFileCountByInstantiation.computeIfAbsent(instantiation, absentInstantiation ->
                (int) associationIndex.filesOfInstantiation(instantiation).stream().filter(this::isMissing).count());
    }
}
