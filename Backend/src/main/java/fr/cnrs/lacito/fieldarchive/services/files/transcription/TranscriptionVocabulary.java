package fr.cnrs.lacito.fieldarchive.services.files.transcription;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.FilesSettingsDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileAssociationDtos.TranscriptionVocabularyDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;

import java.io.BufferedReader;
import java.io.IOException;
import java.io.InputStreamReader;
import java.io.UncheckedIOException;
import java.nio.charset.StandardCharsets;
import java.util.*;

/** The extensions and words that recognise a transcription: those the application knows, and those the user adds. */
public record TranscriptionVocabulary(Set<String> transcriptionExtensions, Set<String> subtitleExtensions, List<String> transcriptionWords) {

    private static final Set<String> KNOWN_SUBTITLE_EXTENSIONS = Set.of("srt", "vtt", "sbv", "ass", "ttml");
    private static final List<String> KNOWN_TRANSCRIPTION_WORDS = readKnownTranscriptionWords();

    public static final TranscriptionVocabulary KNOWN = new TranscriptionVocabulary(MediaKind.ANNOTATION.extensions, KNOWN_SUBTITLE_EXTENSIONS, KNOWN_TRANSCRIPTION_WORDS);

    private static List<String> readKnownTranscriptionWords() {
        try (BufferedReader reader = new BufferedReader(new InputStreamReader(
                Objects.requireNonNull(TranscriptionVocabulary.class.getResourceAsStream("/files/transcription-words.txt")), StandardCharsets.UTF_8))) {
            return reader.lines().map(String::trim).filter(line -> !line.isEmpty() && !line.startsWith("#")).toList();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }

    public static TranscriptionVocabulary of(FilesSettingsDto filesSettings) {
        Set<String> transcriptionExtensions = new TreeSet<>(KNOWN.transcriptionExtensions);
        transcriptionExtensions.addAll(filesSettings.transcriptionExtensions());
        Set<String> subtitleExtensions = new TreeSet<>(KNOWN.subtitleExtensions);
        subtitleExtensions.addAll(filesSettings.subtitleExtensions());
        List<String> transcriptionWords = new ArrayList<>(KNOWN.transcriptionWords);
        filesSettings.transcriptionWords().forEach(word -> transcriptionWords.add(TextNormalizer.fold(word)));
        return new TranscriptionVocabulary(transcriptionExtensions, subtitleExtensions, transcriptionWords);
    }

    public TranscriptionVocabularyDto toDto() {
        return new TranscriptionVocabularyDto(transcriptionExtensions.stream().sorted().toList(), subtitleExtensions.stream().sorted().toList(), transcriptionWords);
    }

    /** Whether a word means "transcription", ignoring case and accents. */
    public boolean isTranscriptionWord(String word) {
        String foldedWord = TextNormalizer.fold(word);
        return transcriptionWords.stream().anyMatch(foldedWord::startsWith);
    }
}
