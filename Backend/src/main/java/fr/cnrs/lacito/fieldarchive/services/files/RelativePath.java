package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.List;

/**
 * The path of a file or folder from its defined folder, in its normal form: {@code /} as separator on every system, no
 * leading nor trailing {@code /}, no {@code ..}, in Unicode NFC (macOS may list {@code É} as two characters). The
 * defined folder itself is the empty path.
 */
public final class RelativePath {

    /** The relative path of the defined folder itself. */
    public static final String OF_DEFINED_FOLDER = "";

    private RelativePath() {}

    /** The normal form of a path; an absolute path or one that leaves the defined folder is refused (400). */
    public static String normalize(String path) {
        String normalizedPath = normalizeOrNull(path);
        if (normalizedPath == null) throw new BadRequestException("\"" + path + "\" is not a path inside the folder.");
        return normalizedPath;
    }

    /** The normal form of a path read in the data; null for an absolute path or one that leaves the defined folder. */
    public static String normalizeOrNull(String path) {
        if (path == null || path.indexOf('\0') >= 0) return null;
        String pathWithSlashes = path.replace('\\', '/');
        if (pathWithSlashes.startsWith("/") || pathWithSlashes.matches("^[A-Za-z]:.*") || pathWithSlashes.matches("^[A-Za-z][A-Za-z0-9+.-]+://.*")) return null;
        List<String> segments = new ArrayList<>();
        for (String segment : pathWithSlashes.split("/")) {
            if (segment.isEmpty() || segment.equals(".")) continue;
            if (segment.equals("..")) return null;
            segments.add(segment);
        }
        return toNfc(String.join("/", segments));
    }

    public static String toNfc(String text) {
        return Normalizer.isNormalized(text, Normalizer.Form.NFC) ? text : Normalizer.normalize(text, Normalizer.Form.NFC);
    }

    /** The relative path of an item of a folder. */
    public static String childOf(String parentRelativePath, String itemName) {
        return parentRelativePath.isEmpty() ? itemName : parentRelativePath + "/" + itemName;
    }

    /** The relative path of the parent folder; null for the defined folder itself. */
    public static String parentOf(String relativePath) {
        if (relativePath.isEmpty()) return null;
        int lastSlashIndex = relativePath.lastIndexOf('/');
        return lastSlashIndex < 0 ? OF_DEFINED_FOLDER : relativePath.substring(0, lastSlashIndex);
    }

    /** The last segment of a path: the file or folder name. */
    public static String nameOf(String path) {
        return path.substring(path.lastIndexOf('/') + 1);
    }

    /** Whether a path is inside a folder, at any depth (a folder is not inside itself). */
    public static boolean isInside(String relativePath, String folderRelativePath) {
        return folderRelativePath.isEmpty() ? !relativePath.isEmpty() : relativePath.startsWith(folderRelativePath + "/");
    }
}
