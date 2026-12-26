package fr.cnrs.lacito.fieldarchive.dtos.files;

import fr.cnrs.lacito.fieldarchive.services.files.FileNames;

import java.util.HashMap;
import java.util.Map;
import java.util.Set;

/**
 * What a file holds, from its extension. The annotation files of linguistic tools (ELAN, Praat, FLEx…) are a kind of
 * their own: they would be lost among the documents.
 */
public enum MediaKind {
    AUDIO(Set.of("wav", "bwf", "rf64", "mp3", "m4a", "aac", "flac", "ogg", "oga", "opus", "wma", "aif", "aiff", "aifc", "amr", "ac3")),
    VIDEO(Set.of("mp4", "m4v", "mov", "avi", "mkv", "webm", "mts", "m2ts", "mpg", "mpeg", "wmv", "mxf", "dv", "3gp", "ogv", "vob", "flv", "braw", "r3d")),
    STILL_IMAGE(Set.of("jpg", "jpeg", "png", "tif", "tiff", "gif", "bmp", "webp", "heic", "heif", "jp2", "svg", "dng", "cr2", "cr3", "nef", "arw", "orf",
            "rw2", "raf", "pef", "srw", "raw", "psd")),
    DOCUMENT(Set.of("pdf", "doc", "docx", "odt", "rtf", "txt", "md", "tex", "xls", "xlsx", "ods", "csv", "tsv", "ppt", "pptx", "odp", "html", "htm", "epub")),
    ANNOTATION(Set.of("eaf", "textgrid", "flextext", "trs", "cha", "exb", "exs")),
    OTHER(Set.of());

    /** The extensions of the kind; those of {@link #ANNOTATION} are also the first rule of the recognition of transcriptions. */
    public final Set<String> extensions;

    MediaKind(Set<String> extensions) {
        this.extensions = extensions;
    }

    private static final Map<String, MediaKind> MEDIA_KIND_BY_EXTENSION = new HashMap<>();

    static {
        for (MediaKind mediaKind : values()) for (String extension : mediaKind.extensions) MEDIA_KIND_BY_EXTENSION.put(extension, mediaKind);
    }

    /** The kind of a file, from the extension of its name (case ignored). */
    public static MediaKind ofFileName(String fileName) {
        return MEDIA_KIND_BY_EXTENSION.getOrDefault(FileNames.extensionOf(fileName), OTHER);
    }

    public boolean isRecording() {
        return this == AUDIO || this == VIDEO;
    }
}
