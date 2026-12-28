package fr.cnrs.lacito.fieldarchive.services.files.transcription;

import fr.cnrs.lacito.fieldarchive.services.files.FileNames;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Is this file a transcription? (files-page.md §3.8, question 1). The first rule that applies wins: a companion file is
 * never one; then the extension of a transcription tool; a shared extension recognised by its content; subtitles; a
 * word in the name of a document. No Spring, no RDF.
 */
public final class TranscriptionFileRecognizer {

    public enum TranscriptionCertainty {
        CERTAIN,
        /** Subtitles: they may be a translation. */
        PROBABLE,
        /** A word in the name of a document: a recording must be found too. */
        POSSIBLE
    }

    private static final Set<String> COMPANION_EXTENSIONS = Set.of("pfsx", "etf", "bak");
    /** {@code S3.eaf.001}: the backups of ELAN. */
    private static final Pattern ELAN_BACKUP = Pattern.compile("\\.eaf\\.\\d{3}$");
    /** The extensions of rule 2, which only the content decides. */
    private static final Set<String> SHARED_EXTENSIONS = Set.of("xml", "txt", "sfm", "json", "tsv");
    private static final Set<String> DOCUMENT_EXTENSIONS = Set.of("doc", "docx", "odt", "rtf", "pdf", "txt", "xls", "xlsx", "ods", "csv");
    private static final int READ_BYTE_COUNT = 64 * 1024;

    private static final Pattern PANGLOSS = Pattern.compile("<(TEXT|WORDLIST)[\\s>].*<AUDIO[\\s/>]", Pattern.DOTALL);
    private static final Pattern TEI_OF_SPEECH = Pattern.compile("<TEI[\\s>].*<(recording|recordingStmt|u|annotationBlock)[\\s/>]", Pattern.DOTALL);
    private static final Pattern TOOLBOX = Pattern.compile("\\A\\s*\\\\_sh\\b.*^\\\\(tx|ref)\\b", Pattern.DOTALL | Pattern.MULTILINE);
    private static final Pattern SPEECH_RECOGNITION_JSON = Pattern.compile("\\{[^{}]*\"(start|from|start_time)\"\\s*:[^{}]*\"(end|to|end_time)\"\\s*:[^{}]*\"(text|word)\"\\s*:", Pattern.DOTALL);
    private static final Pattern SPEECH_RECOGNITION_TSV = Pattern.compile("\\Astart\\tend\\ttext\\b");

    private final TranscriptionVocabulary vocabulary;

    public TranscriptionFileRecognizer(TranscriptionVocabulary vocabulary) {
        this.vocabulary = vocabulary;
    }

    /** Whether the answer depends on the content of the file, which must then be opened. */
    public static boolean dependsOnContent(String fileName) {
        return SHARED_EXTENSIONS.contains(FileNames.extensionOf(fileName));
    }

    /** From the name only; null: not a transcription. */
    public TranscriptionCertainty recognizeByName(String fileName) {
        String lowerCaseName = fileName.toLowerCase(Locale.ROOT);
        String extension = FileNames.extensionOf(fileName);
        if (fileName.startsWith("~$") || COMPANION_EXTENSIONS.contains(extension) || ELAN_BACKUP.matcher(lowerCaseName).find()) return null;
        if (vocabulary.transcriptionExtensions().contains(extension)) return TranscriptionCertainty.CERTAIN;
        if (vocabulary.subtitleExtensions().contains(extension)) return TranscriptionCertainty.PROBABLE;
        if (DOCUMENT_EXTENSIONS.contains(extension)) {
            for (String word : FileNames.baseNameOf(fileName).split("[^\\p{L}\\p{M}]+")) {
                if (!word.isEmpty() && vocabulary.isTranscriptionWord(word)) return TranscriptionCertainty.POSSIBLE;
            }
        }
        return null;
    }

    /** From the name, then from the content when the extension is shared; a file that cannot be read keeps the answer of its name. */
    public TranscriptionCertainty recognize(String fileName, Path pathOnDisk) {
        TranscriptionCertainty certaintyOfName = recognizeByName(fileName);
        if (certaintyOfName == TranscriptionCertainty.CERTAIN || !dependsOnContent(fileName) || fileName.startsWith("~$")) return certaintyOfName;
        try {
            return isTranscriptionContent(FileNames.extensionOf(fileName), readBeginning(pathOnDisk)) ? TranscriptionCertainty.CERTAIN : certaintyOfName;
        } catch (IOException unreadableFile) {
            return certaintyOfName;
        }
    }

    private static boolean isTranscriptionContent(String extension, String beginning) {
        return switch (extension) {
            case "xml" -> PANGLOSS.matcher(beginning).find() || TEI_OF_SPEECH.matcher(beginning).find();
            case "txt", "sfm" -> TOOLBOX.matcher(beginning).find();
            case "json" -> SPEECH_RECOGNITION_JSON.matcher(beginning).find();
            case "tsv" -> SPEECH_RECOGNITION_TSV.matcher(beginning).find();
            default -> false;
        };
    }

    private static String readBeginning(Path path) throws IOException {
        byte[] beginning;
        try (InputStream content = Files.newInputStream(path)) {
            beginning = content.readNBytes(READ_BYTE_COUNT);
        }
        return new String(beginning, charsetOf(beginning)).replaceFirst("^\\uFEFF", "");
    }

    /** UTF-16 is recognised by its byte order mark; everything searched for is in ASCII. */
    static Charset charsetOf(byte[] beginning) {
        if (beginning.length >= 2 && (beginning[0] == (byte) 0xFE && beginning[1] == (byte) 0xFF || beginning[0] == (byte) 0xFF && beginning[1] == (byte) 0xFE)) return StandardCharsets.UTF_16;
        return StandardCharsets.UTF_8;
    }
}
