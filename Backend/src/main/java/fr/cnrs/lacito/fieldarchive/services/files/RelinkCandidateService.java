package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.RelinkCandidateDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.RelinkReason;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.LocationReference;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.properties.FileChecksumService;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.util.*;

/**
 * Where a missing file or folder may have gone (files-page.md §3.6): the files of the scanned folders with the same
 * content, whatever their new name, then those with the same name; for a folder, those that have its files. Only files
 * of the same size are read.
 */
@Service
public class RelinkCandidateService {

    private static final int MAXIMUM_CANDIDATE_COUNT = 10;
    /** Reading more would keep the user waiting: the name decides then. */
    private static final long MAXIMUM_READ_SIZE = 2_000_000_000L;

    private final FileIndexService fileIndexService;
    private final FolderScanService folderScanService;
    private final FileChecksumService fileChecksumService;

    public RelinkCandidateService(FileIndexService fileIndexService, FolderScanService folderScanService, FileChecksumService fileChecksumService) {
        this.fileIndexService = fileIndexService;
        this.folderScanService = folderScanService;
        this.fileChecksumService = fileChecksumService;
    }

    public List<RelinkCandidateDto> findRelinkCandidates(String definedFolderIri, String relativePath) {
        String missingPath = RelativePath.normalize(relativePath);
        FileAssociationIndex associationIndex = fileIndexService.currentIndexes().associations();
        List<FileEntity> missingFiles = associationIndex.filesAt(definedFolderIri, missingPath);
        return missingFiles.isEmpty() ? candidatesForFolder(associationIndex, definedFolderIri, missingPath) : candidatesForFile(associationIndex, missingFiles.get(0), missingPath);
    }

    private List<RelinkCandidateDto> candidatesForFile(FileAssociationIndex associationIndex, FileEntity missingFile, String missingPath) {
        String fileName = RelativePath.nameOf(missingPath);
        List<RelinkCandidateDto> candidates = new ArrayList<>();
        long readSize = 0;
        for (String folderIri : associationIndex.definedFolderByIri().keySet()) {
            FolderSnapshot snapshot = folderScanService.snapshotOf(folderIri);
            if (snapshot == null) continue;
            for (ScannedItem file : snapshot.files()) {
                boolean isSameSize = missingFile.sizeInBytes != null && missingFile.sizeInBytes == file.sizeInBytes() && file.sizeInBytes() > 0;
                boolean isSameName = file.name().equalsIgnoreCase(fileName);
                boolean isSameContent = false;
                if (isSameSize && missingFile.checksum != null && readSize < MAXIMUM_READ_SIZE) {
                    readSize += file.sizeInBytes();
                    isSameContent = hasChecksum(file, missingFile.checksum);
                    if (!isSameContent) continue; // the same size, another content
                }
                RelinkReason reason = isSameContent ? RelinkReason.SAME_CONTENT : isSameName && isSameSize ? RelinkReason.SAME_NAME_AND_SIZE : isSameName ? RelinkReason.SAME_NAME : null;
                if (reason != null) {
                    candidates.add(new RelinkCandidateDto(folderIri, file.relativePath(), file.sizeInBytes(), file.modifiedAt().toString(), reason, associationIndex.isFileAssociated(folderIri, file.relativePath())));
                }
            }
        }
        candidates.sort(Comparator.comparing(RelinkCandidateDto::isAlreadyAssociated).thenComparing(RelinkCandidateDto::reason));
        return candidates.stream().limit(MAXIMUM_CANDIDATE_COUNT).toList();
    }

    private boolean hasChecksum(ScannedItem file, String checksum) {
        try {
            return fileChecksumService.checksumOf(file.pathOnDisk(), () -> false, readByteCount -> {}).equalsIgnoreCase(checksum);
        } catch (IOException unreadableFile) {
            return false;
        }
    }

    /** The folders that contain, under the same names, the files that were in the missing one; the fullest first. */
    private List<RelinkCandidateDto> candidatesForFolder(FileAssociationIndex associationIndex, String definedFolderIri, String missingPath) {
        Set<String> pathsInside = new LinkedHashSet<>();
        for (LocationReference location : associationIndex.storageLocations()) {
            String path = associationIndex.relativePathIn(definedFolderIri, location);
            if (path != null && RelativePath.isInside(path, missingPath)) pathsInside.add(path.substring(missingPath.length() + 1));
        }
        record FolderWithFiles(RelinkCandidateDto candidate, long foundFileCount) {}
        List<FolderWithFiles> foldersWithFiles = new ArrayList<>();
        for (String folderIri : associationIndex.definedFolderByIri().keySet()) {
            FolderSnapshot snapshot = folderScanService.snapshotOf(folderIri);
            if (snapshot == null) continue;
            for (ScannedItem folder : snapshot.items()) {
                if (!folder.isFolder()) continue;
                long foundFileCount = pathsInside.stream().filter(path -> snapshot.itemAt(folder.relativePath() + "/" + path) != null).count();
                boolean isSameName = folder.name().equalsIgnoreCase(RelativePath.nameOf(missingPath));
                if (foundFileCount == 0 && !(isSameName && pathsInside.isEmpty())) continue;
                foldersWithFiles.add(new FolderWithFiles(new RelinkCandidateDto(folderIri, folder.relativePath(), null, folder.modifiedAt().toString(),
                        foundFileCount > 0 ? RelinkReason.SAME_FOLDER_CONTENT : RelinkReason.SAME_NAME, !associationIndex.folderAssociationsAt(folderIri, folder.relativePath()).isEmpty()), foundFileCount));
            }
        }
        foldersWithFiles.sort(Comparator.comparingLong(FolderWithFiles::foundFileCount).reversed());
        return foldersWithFiles.stream().map(FolderWithFiles::candidate).limit(MAXIMUM_CANDIDATE_COUNT).toList();
    }
}
