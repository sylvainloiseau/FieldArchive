package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.ExcludedItemsDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.ExclusionReason;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.utils.NaturalOrder;

import java.io.IOException;
import java.nio.file.*;
import java.nio.file.attribute.BasicFileAttributes;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.CancellationException;
import java.util.function.BooleanSupplier;
import java.util.function.IntConsumer;

/**
 * Walks a directory into a {@link FolderSnapshot} (no Spring, no RDF). Folders left out are not entered, symbolic links
 * are not followed (they may loop), an unreadable subfolder is a problem that does not stop the scan, and the scan ends
 * at a limit of items, said in the snapshot.
 */
public final class FolderScanner {

    public static final int MAXIMUM_ITEM_COUNT = 200_000;
    private static final int MAXIMUM_EXAMPLE_COUNT = 5;

    private final Path rootPath;
    private final FolderItemFilter folderItemFilter;
    private final int maximumItemCount;
    private final BooleanSupplier isCancelled;
    private final IntConsumer itemCountListener;

    private final Map<String, ScannedItem> itemByRelativePath = new LinkedHashMap<>();
    private final Map<FolderItemFilter.Exclusion, ExcludedItems> excludedItemsByExclusion = new LinkedHashMap<>();
    private final List<String> problems = new ArrayList<>();
    private boolean isTruncated;

    private static final class ExcludedItems {
        int fileCount;
        int folderCount;
        final List<String> examples = new ArrayList<>();
    }

    public FolderScanner(Path rootPath, FolderItemFilter folderItemFilter) {
        this(rootPath, folderItemFilter, MAXIMUM_ITEM_COUNT, () -> false, itemCount -> {});
    }

    public FolderScanner(Path rootPath, FolderItemFilter folderItemFilter, int maximumItemCount, BooleanSupplier isCancelled, IntConsumer itemCountListener) {
        this.rootPath = rootPath;
        this.folderItemFilter = folderItemFilter;
        this.maximumItemCount = maximumItemCount;
        this.isCancelled = isCancelled;
        this.itemCountListener = itemCountListener;
    }

    /** @throws IOException when the directory itself cannot be read */
    public FolderSnapshot scan() throws IOException {
        return scanFolder(RelativePath.OF_DEFINED_FOLDER, rootPath);
    }

    /** Scans one folder of the defined folder, its relative paths still starting from the defined folder. */
    public FolderSnapshot scanFolder(String folderRelativePath, Path folderPathOnDisk) throws IOException {
        Instant scannedAt = Instant.now();
        scanFolderContent(folderRelativePath, listFolder(folderPathOnDisk));
        List<ExcludedItemsDto> excludedItems = excludedItemsByExclusion.entrySet().stream()
                .map(entry -> new ExcludedItemsDto(entry.getKey().reason(), entry.getKey().pattern(), entry.getValue().fileCount, entry.getValue().folderCount, List.copyOf(entry.getValue().examples)))
                .toList();
        return new FolderSnapshot(rootPath, scannedAt, itemByRelativePath, excludedItems, problems, isTruncated);
    }

    private static List<Path> listFolder(Path folder) throws IOException {
        List<Path> paths = new ArrayList<>();
        try (DirectoryStream<Path> directoryStream = Files.newDirectoryStream(folder)) {
            directoryStream.forEach(paths::add);
        } catch (DirectoryIteratorException e) {
            throw e.getCause();
        }
        paths.sort(Comparator.comparing(path -> path.getFileName().toString(), NaturalOrder.COMPARATOR));
        return paths;
    }

    private void scanFolderContent(String folderRelativePath, List<Path> content) {
        for (Path pathOnDisk : content) {
            if (isCancelled.getAsBoolean()) throw new CancellationException("The scan was cancelled.");
            if (isTruncated) return;
            String relativePath = RelativePath.childOf(folderRelativePath, RelativePath.toNfc(pathOnDisk.getFileName().toString()));
            BasicFileAttributes attributes;
            boolean isHidden;
            try {
                attributes = Files.readAttributes(pathOnDisk, BasicFileAttributes.class, LinkOption.NOFOLLOW_LINKS);
                isHidden = Files.isHidden(pathOnDisk);
            } catch (IOException | SecurityException e) {
                problems.add(relativePath + ": " + describe(e));
                continue;
            }
            if (attributes.isSymbolicLink()) {
                countExcludedItem(new FolderItemFilter.Exclusion(ExclusionReason.SYMBOLIC_LINK, null), relativePath, false);
                continue;
            }
            boolean isFolder = attributes.isDirectory();
            if (!isFolder && !attributes.isRegularFile()) continue;
            FolderItemFilter.Exclusion exclusion = isFolder ? folderItemFilter.exclusionOfFolder(relativePath, isHidden) : folderItemFilter.exclusionOfFile(relativePath, isHidden);
            if (exclusion != null) {
                countExcludedItem(exclusion, relativePath, isFolder);
                continue;
            }
            if (itemByRelativePath.size() >= maximumItemCount) {
                isTruncated = true;
                return;
            }
            itemByRelativePath.put(relativePath, new ScannedItem(relativePath, isFolder, isFolder ? 0 : attributes.size(),
                    attributes.creationTime().toInstant(), attributes.lastModifiedTime().toInstant(), pathOnDisk));
            if (itemByRelativePath.size() % 200 == 0) itemCountListener.accept(itemByRelativePath.size());
            if (isFolder) {
                try {
                    scanFolderContent(relativePath, listFolder(pathOnDisk));
                } catch (IOException | SecurityException e) {
                    problems.add(relativePath + ": " + describe(e));
                }
            }
        }
    }

    private void countExcludedItem(FolderItemFilter.Exclusion exclusion, String relativePath, boolean isFolder) {
        ExcludedItems excludedItems = excludedItemsByExclusion.computeIfAbsent(exclusion, absentExclusion -> new ExcludedItems());
        if (isFolder) excludedItems.folderCount++;
        else excludedItems.fileCount++;
        if (excludedItems.examples.size() < MAXIMUM_EXAMPLE_COUNT) excludedItems.examples.add(isFolder ? relativePath + "/" : relativePath);
    }

    static String describe(Exception e) {
        if (e instanceof AccessDeniedException) return "the application is not allowed to read it";
        if (e instanceof NoSuchFileException) return "it no longer exists";
        return e.getMessage() == null ? e.getClass().getSimpleName() : e.getMessage();
    }
}
