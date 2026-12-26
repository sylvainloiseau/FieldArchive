package fr.cnrs.lacito.fieldarchive.services.files.transcription;

import fr.cnrs.lacito.fieldarchive.dtos.files.CandidateReason;
import fr.cnrs.lacito.fieldarchive.services.files.FilesSettingsStore;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.RecordingFinder.FoundRecordings;
import fr.cnrs.lacito.fieldarchive.services.files.transcription.TranscriptionFileRecognizer.TranscriptionCertainty;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The transcriptions of a scanned folder, each with the recording it transcribes. Files are opened only when their
 * name is not enough; what is read is kept as long as the file does not change.
 */
@Service
public class TranscriptionService {

    /** @param foundRecordings null when no recording is found */
    public record RecognizedTranscription(String relativePath, TranscriptionCertainty certainty, FoundRecordings foundRecordings) {
        /** Certain, with recordings found by their name: accepted with the others, without looking at each. */
        public boolean isSure() {
            return certainty == TranscriptionCertainty.CERTAIN && foundRecordings != null && foundRecordings.reason() != CandidateReason.ONLY_RECORDING_OF_FOLDER;
        }
    }

    private record FileState(String path, long sizeInBytes, long modifiedAtMillis) {}

    /** What the content of a file says. @param certainty null: not a transcription */
    private record ReadContent(TranscriptionVocabulary vocabulary, TranscriptionCertainty certainty, List<String> recordingNames) {}

    private static final int MAXIMUM_CACHED_FILE_COUNT = 20_000;

    private final FilesSettingsStore filesSettingsStore;
    private final Map<FileState, ReadContent> contentByFileState = Collections.synchronizedMap(new LinkedHashMap<>(256, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<FileState, ReadContent> eldestEntry) {
            return size() > MAXIMUM_CACHED_FILE_COUNT;
        }
    });
    private FolderSnapshot snapshotOfLatestAnswer;
    private TranscriptionVocabulary vocabularyOfLatestAnswer;
    private Map<String, RecognizedTranscription> latestAnswer = Map.of();

    public TranscriptionService(FilesSettingsStore filesSettingsStore) {
        this.filesSettingsStore = filesSettingsStore;
    }

    public TranscriptionVocabulary currentVocabulary() {
        return TranscriptionVocabulary.of(filesSettingsStore.getFilesSettings());
    }

    /** By relative path, in the order of the snapshot. */
    public synchronized Map<String, RecognizedTranscription> transcriptionsIn(FolderSnapshot snapshot) {
        TranscriptionVocabulary vocabulary = currentVocabulary();
        if (snapshot == snapshotOfLatestAnswer && vocabulary.equals(vocabularyOfLatestAnswer)) return latestAnswer;
        TranscriptionFileRecognizer recognizer = new TranscriptionFileRecognizer(vocabulary);
        List<ScannedItem> files = snapshot.files();
        RecordingFinder recordingFinder = new RecordingFinder(vocabulary, files.stream().map(ScannedItem::relativePath).toList());
        Map<String, RecognizedTranscription> transcriptions = new LinkedHashMap<>();
        for (ScannedItem file : files) {
            if (recognizer.recognizeByName(file.name()) == null && !TranscriptionFileRecognizer.dependsOnContent(file.name())) continue;
            ReadContent content = contentOf(file, recognizer, vocabulary);
            if (content.certainty() == null) continue;
            FoundRecordings foundRecordings = recordingFinder.findRecordingsOf(file.relativePath(), content.recordingNames());
            boolean isNameTooWeak = content.certainty() == TranscriptionCertainty.POSSIBLE
                    && (foundRecordings == null || foundRecordings.reason() == CandidateReason.ONLY_RECORDING_OF_FOLDER);
            if (!isNameTooWeak) transcriptions.put(file.relativePath(), new RecognizedTranscription(file.relativePath(), content.certainty(), foundRecordings));
        }
        snapshotOfLatestAnswer = snapshot;
        vocabularyOfLatestAnswer = vocabulary;
        latestAnswer = transcriptions;
        return transcriptions;
    }

    private ReadContent contentOf(ScannedItem file, TranscriptionFileRecognizer recognizer, TranscriptionVocabulary vocabulary) {
        FileState fileState = new FileState(file.pathOnDisk().toString(), file.sizeInBytes(), file.modifiedAt().toEpochMilli());
        ReadContent knownContent = contentByFileState.get(fileState);
        if (knownContent != null && knownContent.vocabulary().equals(vocabulary)) return knownContent;
        TranscriptionCertainty certainty = recognizer.recognize(file.name(), file.pathOnDisk());
        ReadContent content = new ReadContent(vocabulary, certainty, certainty == null ? List.of() : RecordingReferenceReader.recordingNamesIn(file.pathOnDisk()));
        contentByFileState.put(fileState, content);
        return content;
    }
}
