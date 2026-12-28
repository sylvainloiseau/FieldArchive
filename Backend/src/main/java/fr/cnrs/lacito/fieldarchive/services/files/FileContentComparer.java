package fr.cnrs.lacito.fieldarchive.services.files;

import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Whether two files are identical copies. The comparison stops at the first difference: two parts of a split recording,
 * which have the same size, are told apart at once. An answer is kept as long as neither file changes.
 */
@Component
public class FileContentComparer {

    private record ComparedFiles(Path pathA, long modifiedAtMillisA, Path pathB, long modifiedAtMillisB) {}

    private static final int MAXIMUM_CACHED_COMPARISON_COUNT = 1_000;

    private final Map<ComparedFiles, Boolean> areIdenticalByFiles = Collections.synchronizedMap(new LinkedHashMap<>() {
        @Override
        protected boolean removeEldestEntry(Map.Entry<ComparedFiles, Boolean> eldestEntry) {
            return size() > MAXIMUM_CACHED_COMPARISON_COUNT;
        }
    });

    /** False for empty files, which say nothing, and for a file that cannot be read. */
    public boolean areIdentical(Path pathA, Path pathB) {
        try {
            long size = Files.size(pathA);
            if (size == 0 || size != Files.size(pathB) || Files.isSameFile(pathA, pathB)) return false;
            ComparedFiles comparedFiles = new ComparedFiles(pathA, Files.getLastModifiedTime(pathA).toMillis(), pathB, Files.getLastModifiedTime(pathB).toMillis());
            Boolean knownAnswer = areIdenticalByFiles.get(comparedFiles);
            if (knownAnswer != null) return knownAnswer;
            boolean areIdentical = Files.mismatch(pathA, pathB) == -1L;
            areIdenticalByFiles.put(comparedFiles, areIdentical);
            return areIdentical;
        } catch (IOException unreadableFile) {
            return false;
        }
    }
}
