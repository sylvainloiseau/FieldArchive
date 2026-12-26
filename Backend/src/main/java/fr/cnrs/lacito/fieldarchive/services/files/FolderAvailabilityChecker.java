package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderAvailability;

import java.io.IOException;
import java.nio.file.*;
import java.util.concurrent.*;

/** Whether a defined folder can be read now, in a limited time: a disconnected network drive can block for minutes. */
public final class FolderAvailabilityChecker {

    private static final long TIME_LIMIT_IN_SECONDS = 3;

    private static final ExecutorService CHECK_EXECUTOR = Executors.newCachedThreadPool(task -> {
        Thread thread = new Thread(task, "defined-folder-availability");
        thread.setDaemon(true);
        return thread;
    });

    /** @param message why the folder cannot be read, for the user; null when it can */
    public record Availability(FolderAvailability availability, String message) {}

    private FolderAvailabilityChecker() {}

    public static Availability availabilityOf(String rootPath) {
        if (rootPath == null || rootPath.isBlank()) {
            return new Availability(FolderAvailability.NOT_LOCATED, "This folder has no path on this computer yet.");
        }
        Future<Availability> check = CHECK_EXECUTOR.submit(() -> check(rootPath));
        try {
            return check.get(TIME_LIMIT_IN_SECONDS, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            check.cancel(true);
            return new Availability(FolderAvailability.NOT_FOUND, rootPath + " did not answer: is the disk or the network drive connected?");
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            return new Availability(FolderAvailability.NOT_FOUND, "The check was interrupted.");
        } catch (ExecutionException e) {
            return new Availability(FolderAvailability.NOT_FOUND, rootPath + " cannot be read: " + e.getCause().getMessage());
        }
    }

    private static Availability check(String rootPath) {
        Path path;
        try {
            path = Path.of(rootPath);
        } catch (InvalidPathException e) {
            return new Availability(FolderAvailability.NOT_FOUND, "\"" + rootPath + "\" is not a path of this computer.");
        }
        if (Files.notExists(path)) return new Availability(FolderAvailability.NOT_FOUND, rootPath + " does not exist: is the disk connected, or was the folder moved?");
        if (!Files.isDirectory(path)) {
            return Files.exists(path) ? new Availability(FolderAvailability.NOT_FOUND, rootPath + " is not a folder.") : notReadable(rootPath);
        }
        try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(path)) {
            directoryStream.iterator().hasNext();
            return new Availability(FolderAvailability.AVAILABLE, null);
        } catch (IOException | DirectoryIteratorException | SecurityException e) {
            return notReadable(rootPath);
        }
    }

    private static Availability notReadable(String rootPath) {
        boolean isMac = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT).contains("mac");
        return new Availability(FolderAvailability.NOT_READABLE, "The application is not allowed to read " + rootPath + "."
                + (isMac ? " On macOS, allow it in System Settings, Privacy & Security, Files and Folders." : ""));
    }
}
