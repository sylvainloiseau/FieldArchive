package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import org.junit.jupiter.api.Test;

import java.text.Normalizer;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class RelativePathTest {

    @Test
    void hasOneNormalForm() {
        String composed = "Sessions/Été.wav";
        assertEquals(composed, RelativePath.normalize(Normalizer.normalize(composed, Normalizer.Form.NFD)));
        assertEquals("Sessions/S3/S3.wav", RelativePath.normalize("Sessions\\S3\\S3.wav"));
        assertEquals("Sessions/S3", RelativePath.normalize("./Sessions//S3/"));
        assertEquals("", RelativePath.normalize(""));
        assertEquals("a#b?.wav", RelativePath.normalize("a#b?.wav"));
    }

    @Test
    void refusesAbsolutePathsAndPathsThatLeaveTheFolder() {
        for (String path : List.of("/etc/passwd", "C:\\corpus\\a.wav", "D:/a.wav", "../a.wav", "Sessions/../../a.wav", "file:///a.wav", "https://ex.org/a.wav", "a\0b")) {
            assertThrows(BadRequestException.class, () -> RelativePath.normalize(path), path);
        }
    }

    @Test
    void knowsParentsAndDescendants() {
        assertEquals("Sessions", RelativePath.parentOf("Sessions/S3"));
        assertEquals("", RelativePath.parentOf("Sessions"));
        assertNull(RelativePath.parentOf(""));
        assertTrue(RelativePath.isInside("Sessions/S3/a.wav", "Sessions"));
        assertTrue(RelativePath.isInside("Sessions", ""));
        assertFalse(RelativePath.isInside("Sessions2/a.wav", "Sessions"));
        assertFalse(RelativePath.isInside("Sessions", "Sessions"));
    }

    @Test
    void namesTheCommonStartOfSeveralFiles() {
        assertEquals("S3", FileNames.commonBaseNameOf(List.of("S3_001.mp4", "S3_002.mp4")));
        assertEquals("S3", FileNames.commonBaseNameOf(List.of("S3.wav", "S3.mp4")));
        assertEquals("page", FileNames.commonBaseNameOf(List.of("page_009.tif", "page_010.tif")));
        assertEquals("alpha", FileNames.commonBaseNameOf(List.of("alpha.wav", "beta.wav")));
        assertEquals("S3", FileNames.commonBaseNameOf(List.of("S3.wav")));
    }
}
