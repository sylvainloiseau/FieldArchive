package fr.cnrs.lacito.fieldarchive.services.files.transcription;

import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.services.files.FileNames;
import fr.cnrs.lacito.fieldarchive.services.files.RelativePath;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;

import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Which recording does a transcription transcribe? (files-page.md §3.8, question 2): the one it names, else the one with
 * the same base name, else the only recording of its folder. It works on the relative paths of one defined folder.
 */
public final class RecordingFinder {

    /** @param recordingRelativePaths several when files share a base name ({@code S3.wav}, {@code S3.mp4}) or the file names several */
    public record FoundRecordings(List<String> recordingRelativePaths, CandidateReason reason) {}

    /** The last part of a name: a version, a date, or a language code. */
    private static final Pattern LAST_PART = Pattern.compile("^(.+?)[\\s._\\-(\\[]+([\\p{L}\\p{M}\\p{N}]+)[)\\]]?$");
    private static final Pattern ISO_DATE_AT_END = Pattern.compile("^(.+?)[\\s._\\-(\\[]+\\d{4}[-_.]\\d{2}[-_.]\\d{2}[)\\]]?$");
    private static final Pattern VERSION_OR_DATE = Pattern.compile("v?\\d{1,2}|v\\d+|\\d{6}|\\d{8}|final|draft");
    private static final Set<String> LANGUAGE_CODES = languageCodes();

    private static Set<String> languageCodes() {
        Set<String> languageCodes = new HashSet<>();
        for (String languageCode : Locale.getISOLanguages()) {
            languageCodes.add(languageCode);
            try {
                languageCodes.add(new Locale(languageCode).getISO3Language());
            } catch (MissingResourceException noThreeLetterCode) {
                // the two-letter code is enough
            }
        }
        return languageCodes;
    }

    private final TranscriptionVocabulary vocabulary;
    private final Map<String, List<String>> recordingsByFolder = new HashMap<>();
    private final Map<String, List<String>> recordingsByFoldedBaseName = new HashMap<>();

    /** @param filePaths the relative paths of every file of the defined folder */
    public RecordingFinder(TranscriptionVocabulary vocabulary, Collection<String> filePaths) {
        this.vocabulary = vocabulary;
        for (String filePath : filePaths) {
            if (!MediaKind.ofFileName(filePath).isRecording()) continue;
            recordingsByFolder.computeIfAbsent(RelativePath.parentOf(filePath), absentFolder -> new ArrayList<>()).add(filePath);
            recordingsByFoldedBaseName.computeIfAbsent(foldedBaseNameOf(RelativePath.nameOf(filePath)), absentName -> new ArrayList<>()).add(filePath);
        }
    }

    private static String foldedBaseNameOf(String fileName) {
        return TextNormalizer.fold(FileNames.baseNameOf(fileName));
    }

    /** @param recordingNames the names that the file gives itself; @return null when no recording is found */
    public FoundRecordings findRecordingsOf(String transcriptionRelativePath, List<String> recordingNames) {
        String folder = RelativePath.parentOf(transcriptionRelativePath);

        Set<String> namedRecordings = new LinkedHashSet<>();
        for (String recordingName : recordingNames) namedRecordings.addAll(recordingsNamed(recordingName, folder));
        if (!namedRecordings.isEmpty()) return new FoundRecordings(List.copyOf(namedRecordings), CandidateReason.NAMED_IN_FILE);

        for (String baseName : possibleBaseNamesOf(RelativePath.nameOf(transcriptionRelativePath))) {
            List<String> recordings = recordingsByFoldedBaseName.getOrDefault(TextNormalizer.fold(baseName), List.of());
            List<String> recordingsOfSameFolder = recordings.stream().filter(recording -> Objects.equals(RelativePath.parentOf(recording), folder)).toList();
            if (!recordingsOfSameFolder.isEmpty()) return new FoundRecordings(recordingsOfSameFolder, CandidateReason.TRANSCRIPTION_OF_SAME_BASE_NAME);
            List<String> recordingsOfParallelFolder = recordings.stream().filter(recording -> areParallelFolders(RelativePath.parentOf(recording), folder)).toList();
            if (!recordingsOfParallelFolder.isEmpty()) return new FoundRecordings(recordingsOfParallelFolder, CandidateReason.TRANSCRIPTION_OF_SAME_BASE_NAME);
        }

        List<String> recordingsOfFolder = recordingsByFolder.getOrDefault(folder, List.of());
        return recordingsOfFolder.size() == 1 ? new FoundRecordings(recordingsOfFolder, CandidateReason.ONLY_RECORDING_OF_FOLDER) : null;
    }

    /** Ignoring case, extension and Unicode form; those of the same folder, else those of the whole defined folder. */
    private List<String> recordingsNamed(String recordingName, String folder) {
        // a name given without extension may contain a dot: "S3.1"
        List<String> recordings = MediaKind.ofFileName(recordingName).isRecording()
                ? recordingsByFoldedBaseName.getOrDefault(foldedBaseNameOf(recordingName), List.of())
                : recordingsByFoldedBaseName.getOrDefault(TextNormalizer.fold(recordingName), List.of());
        List<String> recordingsOfSameFolder = recordings.stream().filter(recording -> Objects.equals(RelativePath.parentOf(recording), folder)).toList();
        List<String> closestRecordings = recordingsOfSameFolder.isEmpty() ? recordings : recordingsOfSameFolder;
        String foldedName = TextNormalizer.fold(recordingName);
        List<String> recordingsWithSameExtension = closestRecordings.stream().filter(recording -> TextNormalizer.fold(RelativePath.nameOf(recording)).equals(foldedName)).toList();
        return recordingsWithSameExtension.isEmpty() ? closestRecordings : recordingsWithSameExtension;
    }

    /** {@code audio} and {@code transcriptions} side by side, or a folder and one of its subfolders. */
    private static boolean areParallelFolders(String folderA, String folderB) {
        String parentA = RelativePath.parentOf(folderA);
        String parentB = RelativePath.parentOf(folderB);
        return parentA != null && parentA.equals(parentB) || folderA.equals(parentB) || folderB.equals(parentA);
    }

    /** The base name, then without each known ending: {@code S3_transcr_v2} → {@code S3_transcr}, {@code S3}. */
    List<String> possibleBaseNamesOf(String fileName) {
        List<String> possibleBaseNames = new ArrayList<>();
        String baseName = FileNames.baseNameOf(fileName);
        possibleBaseNames.add(baseName);
        while (true) {
            String shorterName = withoutLastKnownEnding(baseName);
            if (shorterName == null) return possibleBaseNames;
            baseName = shorterName;
            possibleBaseNames.add(baseName);
        }
    }

    private String withoutLastKnownEnding(String baseName) {
        String lowerCaseName = baseName.toLowerCase(Locale.ROOT);
        if (lowerCaseName.endsWith(".annotations")) return baseName.substring(0, baseName.length() - ".annotations".length()); // SayMore
        if (MediaKind.ofFileName(baseName).isRecording()) return FileNames.baseNameOf(baseName);
        Matcher isoDateAtEnd = ISO_DATE_AT_END.matcher(baseName);
        if (isoDateAtEnd.matches()) return isoDateAtEnd.group(1);
        Matcher lastPart = LAST_PART.matcher(baseName);
        if (!lastPart.matches()) return null;
        String ending = lastPart.group(2).toLowerCase(Locale.ROOT);
        boolean isKnownEnding = VERSION_OR_DATE.matcher(ending).matches() || LANGUAGE_CODES.contains(ending) || vocabulary.isTranscriptionWord(ending);
        return isKnownEnding ? lastPart.group(1) : null;
    }
}
