package fr.cnrs.lacito.fieldarchive.utils;

import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;

class NaturalOrderTest {

    @Test
    void comparesNumbersByValueAndIgnoresCase() {
        List<String> names = new ArrayList<>(List.of("S3_10.mp4", "s3_2.mp4", "S3_1.mp4", "S3.mp4", "page_010.tif", "page_9.tif"));
        names.sort(NaturalOrder.COMPARATOR);
        assertEquals(List.of("page_9.tif", "page_010.tif", "S3.mp4", "S3_1.mp4", "s3_2.mp4", "S3_10.mp4"), names);
    }

    @Test
    void neverTakesTwoDifferentNamesForEqual() {
        assertNotEquals(0, NaturalOrder.compare("a1", "a01"));
        assertNotEquals(0, NaturalOrder.compare("A", "a"));
        assertEquals(0, NaturalOrder.compare("S3.wav", "S3.wav"));
    }
}
