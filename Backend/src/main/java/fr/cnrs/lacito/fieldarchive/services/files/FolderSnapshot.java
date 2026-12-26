package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.ExcludedItemsDto;

import java.nio.file.Path;
import java.time.Instant;
import java.util.*;

/**
 * The files and folders found in a defined folder by one scan, as they were at that moment. A folder without any file
 * shown is kept: it can be associated too.
 */
public final class FolderSnapshot {

    /** @param pathOnDisk where the item is: its name there may have another Unicode form than its relative path */
    public record ScannedItem(String relativePath, boolean isFolder, long sizeInBytes, Instant createdAt, Instant modifiedAt, Path pathOnDisk) {
        public String name() {
            return RelativePath.nameOf(relativePath);
        }
    }

    private final Path rootPath;
    private final Instant scannedAt;
    private final Map<String, ScannedItem> itemByRelativePath;
    private final Map<String, List<ScannedItem>> itemsByParentRelativePath = new HashMap<>();
    private final List<ExcludedItemsDto> excludedItems;
    private final List<String> problems;
    private final boolean isTruncated;

    FolderSnapshot(Path rootPath, Instant scannedAt, Map<String, ScannedItem> itemByRelativePath, List<ExcludedItemsDto> excludedItems,
                   List<String> problems, boolean isTruncated) {
        this.rootPath = rootPath;
        this.scannedAt = scannedAt;
        this.itemByRelativePath = Collections.unmodifiableMap(itemByRelativePath);
        this.excludedItems = List.copyOf(excludedItems);
        this.problems = List.copyOf(problems);
        this.isTruncated = isTruncated;
        for (ScannedItem item : itemByRelativePath.values()) {
            itemsByParentRelativePath.computeIfAbsent(RelativePath.parentOf(item.relativePath()), absentParent -> new ArrayList<>()).add(item);
        }
    }

    public Path rootPath() {
        return rootPath;
    }

    public Instant scannedAt() {
        return scannedAt;
    }

    /** Every item, a folder before its content. */
    public Collection<ScannedItem> items() {
        return itemByRelativePath.values();
    }

    public List<ScannedItem> files() {
        return itemByRelativePath.values().stream().filter(item -> !item.isFolder()).toList();
    }

    /** Null when the item is not in the snapshot. */
    public ScannedItem itemAt(String relativePath) {
        return itemByRelativePath.get(relativePath);
    }

    /** The items directly in a folder. */
    public List<ScannedItem> itemsIn(String folderRelativePath) {
        return itemsByParentRelativePath.getOrDefault(folderRelativePath, List.of());
    }

    /** The files in a folder, subfolders included. */
    public List<ScannedItem> filesInside(String folderRelativePath) {
        List<ScannedItem> filesInside = new ArrayList<>();
        Deque<String> foldersToVisit = new ArrayDeque<>(List.of(folderRelativePath));
        while (!foldersToVisit.isEmpty()) {
            for (ScannedItem item : itemsIn(foldersToVisit.pop())) {
                if (item.isFolder()) foldersToVisit.push(item.relativePath());
                else filesInside.add(item);
            }
        }
        return filesInside;
    }

    /** What the settings of the folder left out, by rule. */
    public List<ExcludedItemsDto> excludedItems() {
        return excludedItems;
    }

    /** The subfolders that could not be read. */
    public List<String> problems() {
        return problems;
    }

    /** The scan stopped at its limit: the snapshot is not complete. */
    public boolean isTruncated() {
        return isTruncated;
    }
}
