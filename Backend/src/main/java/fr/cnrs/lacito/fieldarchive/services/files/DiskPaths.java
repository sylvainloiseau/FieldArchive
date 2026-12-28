package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;

import java.io.IOException;
import java.nio.file.*;
import java.text.Normalizer;

/** From the paths of the data to the disk: a relative path is always resolved inside the path of its defined folder. */
public final class DiskPaths {

    private DiskPaths() {}

    /** An absolute path typed or chosen by the user, as it is stored: normalized, with {@code /}, without final {@code /}. */
    public static String normalizeRootPath(String rootPath) {
        if (rootPath == null || rootPath.isBlank()) throw new BadRequestException("The path of the folder is missing.");
        Path path;
        try {
            path = Path.of(rootPath.trim());
        } catch (InvalidPathException e) {
            throw new BadRequestException("\"" + rootPath + "\" is not a path of this computer.");
        }
        if (!path.isAbsolute()) throw new BadRequestException("\"" + rootPath + "\" is not an absolute path.");
        return path.normalize().toString().replace('\\', '/');
    }

    /**
     * Where the item at a relative path is on the disk, or null when it is not there. The disk may hold its name in
     * another Unicode form than the data (NFC): both are tried, then each folder is listed.
     */
    public static Path findOnDisk(String rootPath, String relativePath) {
        Path root = Path.of(rootPath);
        if (relativePath.isEmpty()) return Files.exists(root) ? root : null;
        try {
            for (Normalizer.Form form : new Normalizer.Form[]{Normalizer.Form.NFC, Normalizer.Form.NFD}) {
                Path path = root.resolve(Normalizer.normalize(relativePath, form));
                if (Files.exists(path, LinkOption.NOFOLLOW_LINKS)) return isInside(path, root) ? path : null;
            }
        } catch (InvalidPathException notAPathOfThisSystem) {
            return null;
        }
        if (Normalizer.isNormalized(relativePath, Normalizer.Form.NFD)) return null; // no accent: one form only
        Path currentPath = root;
        for (String segment : relativePath.split("/")) {
            Path matchingPath = null;
            try (DirectoryStream<Path> content = Files.newDirectoryStream(currentPath)) {
                for (Path path : content) {
                    if (RelativePath.toNfc(path.getFileName().toString()).equals(segment)) matchingPath = path;
                }
            } catch (IOException | DirectoryIteratorException e) {
                return null;
            }
            if (matchingPath == null) return null;
            currentPath = matchingPath;
        }
        return isInside(currentPath, root) ? currentPath : null;
    }

    /** A symbolic link inside the folder may lead out of it. */
    private static boolean isInside(Path path, Path root) {
        try {
            return path.toRealPath().startsWith(root.toRealPath());
        } catch (IOException e) {
            return false;
        }
    }
}
