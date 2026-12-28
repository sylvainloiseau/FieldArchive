package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FileVerificationDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FileVerificationState;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.FileEntity;
import fr.cnrs.lacito.fieldarchive.services.files.FileAssociationIndex.LocationReference;
import fr.cnrs.lacito.fieldarchive.services.files.properties.FileChecksumService;
import org.eclipse.rdf4j.repository.Repository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Compares the associated files of a defined folder with their recorded size and checksum, in the background (§3.6). */
@Service
public class FileVerificationService {

    private static final Logger LOGGER = LoggerFactory.getLogger(FileVerificationService.class);

    private record FileToVerify(String relativePath, FileEntity file, Path pathOnDisk) {}

    private static final class FileVerification {
        final Repository repository = ProjectContext.getOpenProjectRepository();
        final String startedAt = Instant.now().toString();
        volatile FileVerificationState state = FileVerificationState.RUNNING;
        volatile int fileCount;
        volatile int checkedFileCount;
        volatile long totalSizeInBytes;
        volatile long readSizeInBytes;
        final List<String> alteredRelativePaths = Collections.synchronizedList(new ArrayList<>());
        final List<String> missingRelativePaths = Collections.synchronizedList(new ArrayList<>());
        final Set<String> unchangedRelativePaths = ConcurrentHashMap.newKeySet();
        volatile int withoutChecksumFileCount;
        volatile String finishedAt;
        volatile String errorMessage;
        volatile boolean isCancelled;
    }

    private final FileIndexService fileIndexService;
    private final DefinedFolderStore definedFolderStore;
    private final FileChecksumService fileChecksumService;
    private final Map<String, FileVerification> latestVerificationByDefinedFolderIri = new ConcurrentHashMap<>();
    private final ExecutorService verificationExecutor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "file-verification");
        thread.setDaemon(true);
        return thread;
    });

    public FileVerificationService(FileIndexService fileIndexService, DefinedFolderStore definedFolderStore, FileChecksumService fileChecksumService) {
        this.fileIndexService = fileIndexService;
        this.definedFolderStore = definedFolderStore;
        this.fileChecksumService = fileChecksumService;
    }

    public synchronized FileVerificationDto startVerification(String definedFolderIri) {
        StoredDefinedFolder definedFolder = definedFolderStore.getDefinedFolder(definedFolderIri);
        FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(definedFolder.rootPath());
        if (availability.message() != null) throw new ConflictException(availability.message());
        FileVerification latestVerification = verificationOf(definedFolderIri);
        if (latestVerification != null && latestVerification.state == FileVerificationState.RUNNING) return getVerification(definedFolderIri);

        FileVerification verification = new FileVerification();
        latestVerificationByDefinedFolderIri.put(definedFolderIri, verification);
        FileAssociationIndex associationIndex = fileIndexService.currentIndexes().associations();
        verificationExecutor.submit(() -> verify(definedFolder, associationIndex, verification));
        return getVerification(definedFolderIri);
    }

    private void verify(StoredDefinedFolder definedFolder, FileAssociationIndex associationIndex, FileVerification verification) {
        try {
            List<FileToVerify> filesToVerify = new ArrayList<>();
            for (FileEntity file : associationIndex.files()) {
                if (!file.isIncluded()) continue;
                for (LocationReference location : file.locations) {
                    String relativePath = associationIndex.relativePathIn(definedFolder.iri().stringValue(), location);
                    if (relativePath == null) continue;
                    Path pathOnDisk = DiskPaths.findOnDisk(definedFolder.rootPath(), relativePath);
                    if (pathOnDisk == null) verification.missingRelativePaths.add(relativePath);
                    else filesToVerify.add(new FileToVerify(relativePath, file, pathOnDisk));
                }
            }
            verification.fileCount = filesToVerify.size();
            long totalSizeInBytes = 0;
            for (FileToVerify file : filesToVerify) if (file.file().checksum != null) totalSizeInBytes += Files.size(file.pathOnDisk());
            verification.totalSizeInBytes = totalSizeInBytes;

            for (FileToVerify file : filesToVerify) {
                if (verification.isCancelled) throw new CancellationException();
                boolean isAltered = file.file().sizeInBytes != null && file.file().sizeInBytes != Files.size(file.pathOnDisk());
                if (file.file().checksum == null) {
                    verification.withoutChecksumFileCount++;
                } else if (!isAltered) {
                    String checksum = fileChecksumService.checksumOf(file.pathOnDisk(), () -> verification.isCancelled, readByteCount -> verification.readSizeInBytes += readByteCount);
                    isAltered = !checksum.equalsIgnoreCase(file.file().checksum);
                    if (!isAltered) verification.unchangedRelativePaths.add(file.relativePath());
                }
                if (isAltered) verification.alteredRelativePaths.add(file.relativePath());
                verification.checkedFileCount++;
            }
            verification.state = FileVerificationState.DONE;
        } catch (CancellationException e) {
            verification.state = FileVerificationState.CANCELLED;
        } catch (IOException | RuntimeException e) {
            LOGGER.warn("The verification of the files failed", e);
            verification.errorMessage = "The files could not all be read: " + FolderScanner.describe(e) + ".";
            verification.state = FileVerificationState.FAILED;
        }
        verification.finishedAt = Instant.now().toString();
    }

    private FileVerification verificationOf(String definedFolderIri) {
        FileVerification verification = latestVerificationByDefinedFolderIri.get(definedFolderIri);
        return verification == null || verification.repository != ProjectContext.getOpenProjectRepository() ? null : verification;
    }

    /** @throws NotFoundException when the files of this folder were not verified yet */
    public FileVerificationDto getVerification(String definedFolderIri) {
        FileVerification verification = verificationOf(definedFolderIri);
        if (verification == null) throw new NotFoundException("The files of this folder were not verified yet.");
        return new FileVerificationDto(definedFolderIri, verification.state, verification.fileCount, verification.checkedFileCount, verification.totalSizeInBytes, verification.readSizeInBytes,
                List.copyOf(verification.alteredRelativePaths), List.copyOf(verification.missingRelativePaths), verification.withoutChecksumFileCount, verification.startedAt, verification.finishedAt,
                verification.errorMessage);
    }

    public FileVerificationDto cancelVerification(String definedFolderIri) {
        FileVerification verification = verificationOf(definedFolderIri);
        if (verification != null) verification.isCancelled = true;
        return getVerification(definedFolderIri);
    }
}
