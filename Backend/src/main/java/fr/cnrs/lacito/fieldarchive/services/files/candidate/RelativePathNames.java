package fr.cnrs.lacito.fieldarchive.services.files.candidate;

/** The last part of a text that may be a path, whatever its separators. */
final class RelativePathNames {

    private RelativePathNames() {}

    static String lastSegmentOf(String pathOrName) {
        String path = pathOrName.replace('\\', '/');
        return path.substring(path.lastIndexOf('/') + 1);
    }
}
