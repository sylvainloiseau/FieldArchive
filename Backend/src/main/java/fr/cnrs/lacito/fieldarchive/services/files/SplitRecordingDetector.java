package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;
import fr.cnrs.lacito.fieldarchive.services.files.FolderSnapshot.ScannedItem;

import java.math.BigInteger;
import java.util.*;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Recognises the files that a camera or a recorder cut from one recording (files-page.md §3.5): same folder, same
 * extension, same name but for consecutive numbers, and every file but the last close to the limit of a card (4 GB or
 * 2 GB), or, from three files on, of one same size. No Spring, no RDF.
 */
public final class SplitRecordingDetector {

    private static final Pattern LAST_NUMBER = Pattern.compile("^(.*?)(\\d+)(\\D*)$");
    private static final long GIGABYTE = 1_000_000_000L;
    /** Two short takes of the same length are not a split recording. */
    private static final long MINIMUM_COMMON_SIZE = 10_000_000L;

    private SplitRecordingDetector() {}

    private record NameWithoutNumber(String folder, String start, String end, String extension) {}

    private record NumberedFile(BigInteger number, ScannedItem file) {}

    /** The groups of two files or more, each in the order of its parts. */
    public static List<List<ScannedItem>> splitRecordingsAmong(Collection<ScannedItem> files) {
        Map<NameWithoutNumber, List<NumberedFile>> filesByName = new LinkedHashMap<>();
        for (ScannedItem file : files) {
            if (file.isFolder() || !MediaKind.ofFileName(file.name()).isRecording()) continue;
            Matcher lastNumber = LAST_NUMBER.matcher(FileNames.baseNameOf(file.name()));
            if (!lastNumber.matches()) continue;
            NameWithoutNumber nameWithoutNumber = new NameWithoutNumber(RelativePath.parentOf(file.relativePath()), lastNumber.group(1), lastNumber.group(3), FileNames.extensionOf(file.name()));
            filesByName.computeIfAbsent(nameWithoutNumber, absentName -> new ArrayList<>()).add(new NumberedFile(new BigInteger(lastNumber.group(2)), file));
        }
        List<List<ScannedItem>> splitRecordings = new ArrayList<>();
        for (List<NumberedFile> numberedFiles : filesByName.values()) {
            numberedFiles.sort(Comparator.comparing(NumberedFile::number));
            addSplitRecordings(numberedFiles, splitRecordings);
        }
        return splitRecordings;
    }

    /** A part goes on in the next number as long as it reaches the limit; the first shorter one is the last part. */
    private static void addSplitRecordings(List<NumberedFile> numberedFiles, List<List<ScannedItem>> splitRecordings) {
        int index = 0;
        while (index < numberedFiles.size()) {
            int lastIndex = index;
            while (lastIndex + 1 < numberedFiles.size() && areConsecutive(numberedFiles.get(lastIndex), numberedFiles.get(lastIndex + 1))
                    && isCloseToCardLimit(numberedFiles.get(lastIndex).file().sizeInBytes())) lastIndex++;
            if (lastIndex == index) lastIndex = lastIndexOfFilesOfOneSize(numberedFiles, index);
            if (lastIndex > index) splitRecordings.add(numberedFiles.subList(index, lastIndex + 1).stream().map(NumberedFile::file).toList());
            index = lastIndex + 1;
        }
    }

    private static int lastIndexOfFilesOfOneSize(List<NumberedFile> numberedFiles, int firstIndex) {
        long commonSize = numberedFiles.get(firstIndex).file().sizeInBytes();
        if (commonSize < MINIMUM_COMMON_SIZE) return firstIndex;
        int index = firstIndex;
        while (index + 1 < numberedFiles.size() && areConsecutive(numberedFiles.get(index), numberedFiles.get(index + 1)) && numberedFiles.get(index + 1).file().sizeInBytes() == commonSize) index++;
        if (index == firstIndex) return firstIndex; // two files of different sizes say nothing
        boolean hasShorterLastPart = index + 1 < numberedFiles.size() && areConsecutive(numberedFiles.get(index), numberedFiles.get(index + 1))
                && numberedFiles.get(index + 1).file().sizeInBytes() < commonSize;
        int lastIndex = hasShorterLastPart ? index + 1 : index;
        return lastIndex - firstIndex >= 2 ? lastIndex : firstIndex;
    }

    private static boolean areConsecutive(NumberedFile fileA, NumberedFile fileB) {
        return fileB.number().subtract(fileA.number()).equals(BigInteger.ONE);
    }

    /** 4 GB (or GiB) and 2 GB (or GiB), a little less since a part ends on a whole frame. */
    private static boolean isCloseToCardLimit(long sizeInBytes) {
        return sizeInBytes >= 3.7 * GIGABYTE && sizeInBytes <= 4.3 * GIGABYTE || sizeInBytes >= 1.85 * GIGABYTE && sizeInBytes <= 2.15 * GIGABYTE;
    }
}
