package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;
import org.junit.jupiter.api.Test;

import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class SplitRecordingDetectorTest {

    private static final long CARD_LIMIT = 4_294_000_000L;

    private final List<ScannedItem> files = new ArrayList<>();

    private void add(String relativePath, long sizeInBytes) {
        files.add(new ScannedItem(relativePath, false, sizeInBytes, Instant.EPOCH, Instant.EPOCH, Path.of("/corpus", relativePath)));
    }

    private List<List<String>> splitRecordings() {
        return SplitRecordingDetector.splitRecordingsAmong(files).stream().map(parts -> parts.stream().map(ScannedItem::relativePath).toList()).toList();
    }

    @Test
    void threePartsWhoseLastIsShorter() {
        add("S3/S3_003.mp4", 900_000_000L);
        add("S3/S3_001.mp4", CARD_LIMIT);
        add("S3/S3_002.mp4", CARD_LIMIT - 5_000_000);
        add("S3/S3_004.mp4", 700_000_000L); // the next recording of the camera
        assertEquals(List.of(List.of("S3/S3_001.mp4", "S3/S3_002.mp4", "S3/S3_003.mp4")), splitRecordings());
    }

    @Test
    void aMissingPartCutsTheRecording() {
        add("S3/C0001.MP4", CARD_LIMIT);
        add("S3/C0002.MP4", CARD_LIMIT);
        add("S3/C0004.MP4", CARD_LIMIT);
        assertEquals(List.of(List.of("S3/C0001.MP4", "S3/C0002.MP4")), splitRecordings());
    }

    @Test
    void shortFilesWithConsecutiveNumbersAreSeveralRecordings() {
        add("S3/ZOOM0001.wav", 48_000_000L);
        add("S3/ZOOM0002.wav", 31_000_000L);
        add("S3/ZOOM0003.wav", 12L);
        add("S3/ZOOM0004.wav", 12L);
        add("S3/ZOOM0005.wav", 12L);
        assertEquals(List.of(), splitRecordings());
    }

    @Test
    void filesOfOneSizeAreOneRecordingFromThreeOn() {
        add("a/R1.wav", 500_000_000L);
        add("a/R2.wav", 500_000_000L);
        add("b/R1.wav", 500_000_000L);
        add("b/R2.wav", 500_000_000L);
        add("b/R3.wav", 120_000_000L);
        assertEquals(List.of(List.of("b/R1.wav", "b/R2.wav", "b/R3.wav")), splitRecordings());
    }

    @Test
    void otherFoldersExtensionsNamesAndKindsAreLeftApart() {
        add("a/S1_001.mp4", CARD_LIMIT);
        add("b/S1_002.mp4", CARD_LIMIT);
        add("a/S1_002.mov", CARD_LIMIT);
        add("a/S2_002.mp4", CARD_LIMIT);
        add("a/S1_002.zip", CARD_LIMIT);
        assertEquals(List.of(), splitRecordings());
    }
}
