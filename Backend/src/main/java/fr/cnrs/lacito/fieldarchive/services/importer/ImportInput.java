package fr.cnrs.lacito.fieldarchive.services.importer;

import java.io.InputStream;
import java.nio.file.Path;

/**
 * What an importer reads: a file or directory on this machine, or (RDF files only) the bytes of
 * an uploaded file. Exactly one of {@code path} and {@code uploadedStream} is set.
 *
 * @param uploadedFileName the uploaded file's name (used to choose the RDF format), or null
 */
public record ImportInput(Path path, InputStream uploadedStream, String uploadedFileName) {

    public static ImportInput ofPath(Path path) {
        return new ImportInput(path, null, null);
    }

    public static ImportInput ofUpload(InputStream uploadedStream, String uploadedFileName) {
        return new ImportInput(null, uploadedStream, uploadedFileName);
    }

    /** For messages: the path, or the uploaded file's name. */
    public String pathOrFileName() {
        if (path != null) return path.toString();
        return uploadedFileName != null ? uploadedFileName : "uploaded file";
    }
}
