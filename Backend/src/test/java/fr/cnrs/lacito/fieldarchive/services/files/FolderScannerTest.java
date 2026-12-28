package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.*;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import org.junit.jupiter.api.Assumptions;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.PosixFilePermissions;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

class FolderScannerTest {

    @TempDir Path directory;

    private static boolean matches(String pattern, String relativePath) {
        return new FilePatternMatcher(pattern).matches(relativePath, false);
    }

    @Test
    void patternsFollowTheRulesOfGitignore() {
        assertTrue(matches("*.wav", "A.WAV"));
        assertTrue(matches("**/*.wav", "a.wav"));
        assertTrue(matches("*.wav", "Sessions/S3/a.wav"));
        assertFalse(matches("Sessions/*.wav", "Sessions/S3/a.wav"));
        assertTrue(matches("Sessions/**/*.wav", "Sessions/S3/a.wav"));
        assertTrue(matches("S?_*.mp4", "S3_01.mp4"));
        assertFalse(matches("a.wav", "a_wav"));
        assertTrue(new FilePatternMatcher("tmp/").matches("Sessions/tmp", true));
        assertFalse(new FilePatternMatcher("tmp/").matches("tmp", false));
    }

    private void write(String... relativePaths) throws IOException {
        for (String relativePath : relativePaths) {
            Files.createDirectories(directory.resolve(relativePath).getParent());
            Files.writeString(directory.resolve(relativePath), "x");
        }
    }

    private static DefinedFolderSettingsDto settings(boolean isRecursive, Set<MediaKind> mediaKinds, List<String> includedPatterns, List<String> excludedPatterns) {
        return new DefinedFolderSettingsDto(isRecursive, mediaKinds, includedPatterns, excludedPatterns, false, false, null);
    }

    private FolderSnapshot scan(DefinedFolderSettingsDto settings) throws IOException {
        return new FolderScanner(directory, new FolderItemFilter(settings)).scan();
    }

    private static List<String> filePathsOf(FolderSnapshot snapshot) {
        return snapshot.files().stream().map(FolderSnapshot.ScannedItem::relativePath).toList();
    }

    @Test
    void listsFilesInNaturalOrderWithoutHiddenAndSidecarFiles() throws IOException {
        write("S10/a.wav", "S2/b_10.wav", "S2/b_9.wav", "S2/b_9.wav.meta", "S2/.hidden", ".git/config", "Test.sprj");
        FolderSnapshot snapshot = scan(DefinedFolderSettingsDto.DEFAULT);
        assertEquals(List.of("S2/b_9.wav", "S2/b_10.wav", "S10/a.wav"), filePathsOf(snapshot));
        assertEquals(List.of("S2", "S10"), snapshot.itemsIn("").stream().map(FolderSnapshot.ScannedItem::name).toList());
        assertEquals(2, snapshot.filesInside("S2").size());
        assertEquals(List.of(ExclusionReason.HIDDEN_FILE, ExclusionReason.SIDECAR_FILE), snapshot.excludedItems().stream().map(ExcludedItemsDto::reason).toList());
    }

    @Test
    void appliesKindsPatternsAndDepth() throws IOException {
        write("a.wav", "b.mp4", "c.eaf", "S1/d.wav", "tmp/e.wav", "S1/tmp/f.wav");
        assertEquals(List.of("a.wav", "S1/d.wav"), filePathsOf(scan(settings(true, Set.of(MediaKind.AUDIO), List.of(), List.of("tmp/")))));
        assertEquals(List.of("a.wav", "b.mp4", "c.eaf"), filePathsOf(scan(settings(false, Set.of(), List.of(), List.of()))));
        assertEquals(List.of("S1/d.wav", "S1/tmp/f.wav"), filePathsOf(scan(settings(true, Set.of(), List.of("S1/"), List.of()))));
        assertEquals(MediaKind.ANNOTATION, MediaKind.ofFileName("S3.TextGrid"));
    }

    @Test
    void stopsAtItsLimitAndSaysSo() throws IOException {
        write("a.wav", "b.wav", "c.wav");
        FolderSnapshot snapshot = new FolderScanner(directory, new FolderItemFilter(DefinedFolderSettingsDto.DEFAULT), 2, () -> false, count -> {}).scan();
        assertTrue(snapshot.isTruncated());
        assertEquals(2, snapshot.items().size());
    }

    @Test
    void doesNotFollowLinksAndGoesOnAfterAnUnreadableFolder() throws IOException {
        write("S1/a.wav", "S2/b.wav");
        Assumptions.assumeTrue(directory.getFileSystem().supportedFileAttributeViews().contains("posix"));
        Files.createSymbolicLink(directory.resolve("loop"), directory);
        Files.setPosixFilePermissions(directory.resolve("S1"), PosixFilePermissions.fromString("---------"));
        try {
            FolderSnapshot snapshot = scan(DefinedFolderSettingsDto.DEFAULT);
            assertEquals(List.of("S2/b.wav"), filePathsOf(snapshot));
            assertEquals(1, snapshot.problems().size());
            assertTrue(snapshot.problems().get(0).startsWith("S1"));
        } finally {
            Files.setPosixFilePermissions(directory.resolve("S1"), PosixFilePermissions.fromString("rwx------"));
        }
    }
}
