package fr.cnrs.lacito.fieldarchive.services.files;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;

class FileNamesTest {

    @Test
    void theCommonBaseNameOfSeveralFiles() {
        assertEquals("S3", FileNames.commonBaseNameOf(List.of("S3_001.mp4", "S3_002.mp4")));
        assertEquals("S3", FileNames.commonBaseNameOf(List.of("S3.wav", "S3.mp4")));
        assertEquals("S3", FileNames.commonBaseNameOf(List.of("S3a.wav", "S3b.wav")));
        assertEquals("page", FileNames.commonBaseNameOf(List.of("page_009.tif", "page_010.tif")));
        assertEquals("Session", FileNames.commonBaseNameOf(List.of("Session 12.wav", "Session 13.wav")));
        assertEquals("interview", FileNames.commonBaseNameOf(List.of("interview.mp4", "image.mp4")), "a word is not cut");
        assertEquals("S3 part", FileNames.commonBaseNameOf(List.of("S3 part one.mp4", "S3 part other.mp4")));
        assertEquals("0001", FileNames.commonBaseNameOf(List.of("0001.jpg", "0002.jpg")), "nothing in common");
    }
}
