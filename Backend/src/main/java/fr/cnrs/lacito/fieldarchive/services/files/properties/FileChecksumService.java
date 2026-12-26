package fr.cnrs.lacito.fieldarchive.services.files.properties;

import org.eclipse.rdf4j.model.IRI;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.Future;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import java.util.function.LongConsumer;

/**
 * SHA-256 checksums, which read whole files: in the background, one file at a time (a disk is not faster with two), and
 * kept as long as the size and the modification date of the file are the same.
 */
@Service
public class FileChecksumService {

    private static final Logger LOGGER = LoggerFactory.getLogger(FileChecksumService.class);
    private static final int MAXIMUM_CACHED_CHECKSUM_COUNT = 50_000;

    public record FileToRead(IRI file, Path pathOnDisk) {}

    private record FileState(String path, long sizeInBytes, long modifiedAtMillis) {}

    private final Map<FileState, String> checksumByFileState = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FileState, String> eldestEntry) {
            return size() > MAXIMUM_CACHED_CHECKSUM_COUNT;
        }
    });

    private final ExecutorService checksumExecutor = Executors.newSingleThreadExecutor(task -> {
        Thread thread = new Thread(task, "file-checksums");
        thread.setDaemon(true);
        return thread;
    });
    private volatile Future<?> latestTask;

    /** Computes the checksums, then gives them all at once; a file that cannot be read is left out. */
    public void computeInBackground(List<FileToRead> files, Consumer<Map<IRI, String>> onComputed) {
        latestTask = checksumExecutor.submit(() -> {
            Map<IRI, String> checksumByFile = new LinkedHashMap<>();
            for (FileToRead file : files) {
                try {
                    checksumByFile.put(file.file(), checksumOf(file.pathOnDisk(), () -> false, readByteCount -> {}));
                } catch (IOException | RuntimeException e) {
                    LOGGER.warn("The checksum of a file could not be computed: {}", e.toString());
                }
            }
            try {
                onComputed.accept(checksumByFile);
            } catch (RuntimeException e) {
                LOGGER.warn("The checksums could not be written", e);
            }
        });
    }

    /** Waits for the checksums being computed (tests). */
    public void waitForChecksums() throws Exception {
        Future<?> task = latestTask;
        if (task == null) return;
        try {
            task.get(30, TimeUnit.SECONDS);
        } catch (TimeoutException e) {
            throw new IllegalStateException("The checksums are not computed after 30 seconds", e);
        }
    }

    /**
     * The SHA-256 of a file, in lower-case hexadecimal.
     *
     * @param onRead told the number of bytes read each time some are; at once the size of a file already known
     * @throws CancellationException when cancelled
     */
    public String checksumOf(Path path, BooleanSupplier isCancelled, LongConsumer onRead) throws IOException {
        FileState fileState = new FileState(path.toString(), Files.size(path), Files.getLastModifiedTime(path).toMillis());
        String knownChecksum = checksumByFileState.get(fileState);
        if (knownChecksum != null) {
            onRead.accept(fileState.sizeInBytes);
            return knownChecksum;
        }
        MessageDigest messageDigest;
        try {
            messageDigest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException("Every Java platform has SHA-256", e);
        }
        byte[] buffer = new byte[1 << 20];
        try (InputStream content = Files.newInputStream(path)) {
            for (int readByteCount = content.read(buffer); readByteCount >= 0; readByteCount = content.read(buffer)) {
                if (isCancelled.getAsBoolean()) throw new CancellationException();
                messageDigest.update(buffer, 0, readByteCount);
                onRead.accept(readByteCount);
            }
        }
        String checksum = HexFormat.of().formatHex(messageDigest.digest());
        checksumByFileState.put(fileState, checksum);
        return checksum;
    }
}
