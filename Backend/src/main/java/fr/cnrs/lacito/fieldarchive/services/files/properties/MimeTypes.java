package fr.cnrs.lacito.fieldarchive.services.files.properties;

import fr.cnrs.lacito.fieldarchive.services.files.FileNames;

import java.net.URLConnection;
import java.util.HashMap;
import java.util.Map;

/** The media type of a file from its extension, when its content does not give it. */
final class MimeTypes {

    private static final Map<String, String> MIME_TYPE_BY_EXTENSION = new HashMap<>();

    static {
        String[][] mimeTypes = {
                {"audio/wav", "wav", "bwf", "rf64"}, {"audio/mpeg", "mp3"}, {"audio/mp4", "m4a"}, {"audio/aac", "aac"}, {"audio/flac", "flac"}, {"audio/ogg", "ogg", "oga", "opus"},
                {"audio/aiff", "aif", "aiff", "aifc"}, {"audio/x-ms-wma", "wma"}, {"audio/amr", "amr"},
                {"video/mp4", "mp4", "m4v"}, {"video/quicktime", "mov"}, {"video/x-msvideo", "avi"}, {"video/x-matroska", "mkv"}, {"video/webm", "webm"}, {"video/mp2t", "mts", "m2ts"},
                {"video/mpeg", "mpg", "mpeg"}, {"video/x-ms-wmv", "wmv"}, {"application/mxf", "mxf"}, {"video/3gpp", "3gp"}, {"video/ogg", "ogv"},
                {"image/jpeg", "jpg", "jpeg"}, {"image/png", "png"}, {"image/tiff", "tif", "tiff"}, {"image/gif", "gif"}, {"image/bmp", "bmp"}, {"image/webp", "webp"},
                {"image/heic", "heic"}, {"image/heif", "heif"}, {"image/jp2", "jp2"}, {"image/svg+xml", "svg"},
                {"application/pdf", "pdf"}, {"application/msword", "doc"}, {"application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"},
                {"application/vnd.oasis.opendocument.text", "odt"}, {"application/rtf", "rtf"}, {"text/plain", "txt"}, {"text/markdown", "md"}, {"text/csv", "csv"},
                {"text/tab-separated-values", "tsv"}, {"application/vnd.ms-excel", "xls"}, {"application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"},
                {"application/vnd.oasis.opendocument.spreadsheet", "ods"}, {"text/html", "htm", "html"}, {"application/xml", "xml"}, {"application/json", "json"},
                // the annotation files are XML or text
                {"application/xml", "eaf", "flextext", "trs", "exb", "exs"}, {"text/plain", "textgrid", "cha"}, {"application/x-subrip", "srt"}, {"text/vtt", "vtt"},
                {"application/zip", "zip"}};
        for (String[] mimeTypeAndExtensions : mimeTypes) {
            for (int index = 1; index < mimeTypeAndExtensions.length; index++) MIME_TYPE_BY_EXTENSION.putIfAbsent(mimeTypeAndExtensions[index], mimeTypeAndExtensions[0]);
        }
    }

    private MimeTypes() {}

    /** Null when unknown. */
    static String ofFileName(String fileName) {
        String mimeType = MIME_TYPE_BY_EXTENSION.get(FileNames.extensionOf(fileName));
        return mimeType != null ? mimeType : URLConnection.guessContentTypeFromName(fileName.replace("#", ""));
    }
}
