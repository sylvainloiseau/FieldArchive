package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.EstimatedDateDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FileDateOrigin;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FileNameDateFormat;
import org.junit.jupiter.api.Test;

import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class FileDateEstimatorTest {

    private static final Instant COPIED = Instant.parse("2024-01-15T12:00:00Z");
    private static final Instant WRITTEN = Instant.parse("2013-11-09T12:00:00Z");

    @Test
    void readsTheDatesOfNames() {
        LocalDate day = LocalDate.of(2013, 11, 9);
        for (String name : List.of("2013-11-09_S3.wav", "S3_20131109.wav", "S3 2013_11_09.wav", "2013.11.09.mp4")) assertEquals(day, FileDateEstimator.dateInName(name, null), name);
        assertNull(FileDateEstimator.dateInName("20131399.wav", null));
        assertNull(FileDateEstimator.dateInName("S3_120131109.wav", null), "part of a longer number");
        assertNull(FileDateEstimator.dateInName("131109_S3.wav", null), "six digits are ambiguous");
        assertEquals(day, FileDateEstimator.dateInName("131109_S3.wav", FileNameDateFormat.YYMMDD));
        assertEquals(day, FileDateEstimator.dateInName("091113.wav", FileNameDateFormat.DDMMYY));
        assertEquals(day, FileDateEstimator.dateInName("110913.wav", FileNameDateFormat.MMDDYY));
        assertEquals(LocalDate.of(1998, 2, 1), FileDateEstimator.dateInName("980201.wav", FileNameDateFormat.YYMMDD));
    }

    @Test
    void proposesTheMostReliableDateFirst() {
        List<EstimatedDateDto> dates = FileDateEstimator.estimatedDatesOf("2013-11-08/2013-11-09.wav", LocalDate.of(2013, 11, 10), COPIED, WRITTEN, null);
        assertEquals(List.of(FileDateOrigin.FILE_NAME, FileDateOrigin.INSIDE_FILE, FileDateOrigin.FOLDER_NAME, FileDateOrigin.MODIFIED, FileDateOrigin.CREATED),
                dates.stream().map(EstimatedDateDto::origin).toList());
        assertEquals("2013-11-09", dates.get(0).date());
        assertFalse(FileDateEstimator.isDoubtful(dates));
    }

    @Test
    void saysWhenTheNameAndTheInsideDisagree() {
        assertTrue(FileDateEstimator.isDoubtful(FileDateEstimator.estimatedDatesOf("2013-11-09.wav", LocalDate.of(2015, 1, 1), null, null, null)));
    }

    @Test
    void ignoresTheDefaultDatesOfDevices() {
        assertFalse(FileDateEstimator.isPossibleDate(LocalDate.of(1970, 1, 1)));
        assertFalse(FileDateEstimator.isPossibleDate(LocalDate.of(1904, 1, 1)));
        assertFalse(FileDateEstimator.isPossibleDate(LocalDate.now().plusYears(1)));
        List<EstimatedDateDto> dates = FileDateEstimator.estimatedDatesOf("a.wav", null, Instant.parse("1980-01-01T12:00:00Z"), WRITTEN, null);
        assertEquals(List.of(new EstimatedDateDto("2013-11-09", FileDateOrigin.MODIFIED)), dates);
    }
}
