package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderAvailability;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderScanDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderScanState;
import fr.cnrs.lacito.fieldarchive.services.files.DefinedFolderStore.StoredDefinedFolder;
import org.eclipse.rdf4j.repository.Repository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Service;

import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.concurrent.*;

/**
 * Scans the defined folders in the background (an external or network drive can take minutes) and keeps each snapshot
 * in memory until the next scan, a change of the settings of the folder, or another project.
 */
@Service
public class FolderScanService {

    private static final Logger LOGGER = LoggerFactory.getLogger(FolderScanService.class);

    /** One scan of a defined folder. */
    private static final class FolderScan {
        final String rootPath;
        volatile FolderScanState state = FolderScanState.RUNNING;
        volatile int itemCount;
        volatile String errorMessage;
        volatile boolean isCancelled;
        Future<?> task;

        FolderScan(String rootPath) {
            this.rootPath = rootPath;
        }
    }

    private final ExecutorService scanExecutor = Executors.newFixedThreadPool(2, task -> {
        Thread thread = new Thread(task, "defined-folder-scan");
        thread.setDaemon(true);
        return thread;
    });
    private final Map<String, FolderScan> latestScanByDefinedFolderIri = new ConcurrentHashMap<>();
    private final Map<String, FolderSnapshot> snapshotByDefinedFolderIri = new ConcurrentHashMap<>();
    private volatile Repository repositoryOfScans;

    @EventListener
    public void onProjectOpened(ProjectOpenedEvent event) {
        forgetScansOfAnotherProject();
    }

    private synchronized void forgetScansOfAnotherProject() {
        if (repositoryOfScans == ProjectContext.getOpenProjectRepository()) return;
        latestScanByDefinedFolderIri.values().forEach(scan -> scan.isCancelled = true);
        latestScanByDefinedFolderIri.clear();
        snapshotByDefinedFolderIri.clear();
        repositoryOfScans = ProjectContext.getOpenProjectRepository();
    }

    /** Starts a scan, unless one is already running; the former snapshot is kept until the end of the new one. */
    public synchronized FolderScanDto startScan(StoredDefinedFolder definedFolder) {
        forgetScansOfAnotherProject();
        String definedFolderIri = definedFolder.iri().stringValue();
        FolderScan latestScan = latestScanByDefinedFolderIri.get(definedFolderIri);
        if (latestScan != null && latestScan.state == FolderScanState.RUNNING) return scanOf(definedFolderIri);

        FolderScan newScan = new FolderScan(definedFolder.rootPath());
        latestScanByDefinedFolderIri.put(definedFolderIri, newScan);
        newScan.task = scanExecutor.submit(() -> runScan(definedFolder, newScan));
        return scanOf(definedFolderIri);
    }

    private void runScan(StoredDefinedFolder definedFolder, FolderScan scan) {
        String definedFolderIri = definedFolder.iri().stringValue();
        try {
            FolderAvailabilityChecker.Availability availability = FolderAvailabilityChecker.availabilityOf(definedFolder.rootPath());
            if (availability.availability() != FolderAvailability.AVAILABLE) {
                scan.errorMessage = availability.message();
                scan.state = FolderScanState.FAILED;
                return;
            }
            FolderSnapshot snapshot = new FolderScanner(Path.of(definedFolder.rootPath()), new FolderItemFilter(definedFolder.settings()),
                    FolderScanner.MAXIMUM_ITEM_COUNT, () -> scan.isCancelled, itemCount -> scan.itemCount = itemCount).scan();
            synchronized (this) {
                if (scan.isCancelled || latestScanByDefinedFolderIri.get(definedFolderIri) != scan) return;
                snapshotByDefinedFolderIri.put(definedFolderIri, snapshot);
                scan.itemCount = snapshot.items().size();
                scan.state = FolderScanState.DONE;
            }
        } catch (CancellationException e) {
            scan.state = FolderScanState.FAILED;
            scan.errorMessage = "The scan was cancelled.";
        } catch (Exception e) {
            LOGGER.warn("The scan of a defined folder failed", e);
            scan.errorMessage = "The folder could not be read: " + FolderScanner.describe(e) + ".";
            scan.state = FolderScanState.FAILED;
        }
    }

    /** The state of the latest scan; null when the folder was never scanned. */
    public FolderScanDto scanOf(String definedFolderIri) {
        FolderScan scan = latestScanByDefinedFolderIri.get(definedFolderIri);
        if (scan == null) return null;
        FolderSnapshot snapshot = snapshotOf(definedFolderIri);
        return new FolderScanDto(definedFolderIri, scan.state, scan.itemCount, snapshot == null ? null : snapshot.scannedAt().toString(), scan.errorMessage,
                snapshot != null && snapshot.isTruncated(), snapshot == null ? List.of() : snapshot.problems());
    }

    /** The items found by the latest complete scan; null when there is none. */
    public FolderSnapshot snapshotOf(String definedFolderIri) {
        return repositoryOfScans != null && repositoryOfScans == ProjectContext.getOpenProjectRepository() ? snapshotByDefinedFolderIri.get(definedFolderIri) : null;
    }

    /** Waits for the end of the running scan (tests, and the operations that need a snapshot). */
    public FolderSnapshot scanAndWait(StoredDefinedFolder definedFolder) {
        startScan(definedFolder);
        FolderScan scan = latestScanByDefinedFolderIri.get(definedFolder.iri().stringValue());
        try {
            scan.task.get();
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        } catch (ExecutionException | CancellationException e) {
            LOGGER.warn("The scan of a defined folder failed", e);
        }
        return snapshotOf(definedFolder.iri().stringValue());
    }

    /** The path or the settings of the folder changed: its snapshot no longer holds. */
    public synchronized void forgetScan(String definedFolderIri) {
        FolderScan scan = latestScanByDefinedFolderIri.remove(definedFolderIri);
        if (scan != null) scan.isCancelled = true;
        snapshotByDefinedFolderIri.remove(definedFolderIri);
    }
}
