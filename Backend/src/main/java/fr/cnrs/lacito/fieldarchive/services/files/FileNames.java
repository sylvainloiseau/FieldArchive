package fr.cnrs.lacito.fieldarchive.services.files;

import java.util.List;
import java.util.Locale;

/** The parts of a file name: its base name and its extension. */
public final class FileNames {

    private FileNames() {}

    /** The extension in lower case, without its dot; "" when none (a name starting with its only dot has none). */
    public static String extensionOf(String fileName) {
        int lastDotIndex = fileName.lastIndexOf('.');
        return lastDotIndex <= 0 || lastDotIndex == fileName.length() - 1 ? "" : fileName.substring(lastDotIndex + 1).toLowerCase(Locale.ROOT);
    }

    /** The file name without its extension. */
    public static String baseNameOf(String fileName) {
        int lastDotIndex = fileName.lastIndexOf('.');
        return lastDotIndex <= 0 ? fileName : fileName.substring(0, lastDotIndex);
    }

    /**
     * What the base names of several files have in common ({@code S3_001.mp4}, {@code S3_002.mp4} → {@code S3}): their
     * common start, without the start of a number nor a final separator; the first base name when they share nothing.
     */
    public static String commonBaseNameOf(List<String> fileNames) {
        if (fileNames.isEmpty()) return "";
        List<String> baseNames = fileNames.stream().map(FileNames::baseNameOf).distinct().toList();
        String firstBaseName = baseNames.get(0);
        if (baseNames.size() == 1) return firstBaseName;
        int commonLength = firstBaseName.length();
        for (String baseName : baseNames) {
            int index = 0;
            while (index < commonLength && index < baseName.length() && baseName.charAt(index) == firstBaseName.charAt(index)) index++;
            commonLength = index;
        }
        String commonStart = firstBaseName.substring(0, commonLength);
        boolean isNumberCut = false;
        for (String baseName : baseNames) isNumberCut |= baseName.length() > commonLength && Character.isDigit(baseName.charAt(commonLength));
        if (isNumberCut) commonStart = commonStart.replaceFirst("\\d+$", "");
        // "interview" and "image" do not share "i": a word is not cut
        int cutIndex = commonStart.length();
        boolean isWordCut = cutIndex > 0 && Character.isLetter(commonStart.charAt(cutIndex - 1))
                && baseNames.stream().anyMatch(baseName -> baseName.length() > cutIndex && Character.isLetter(baseName.charAt(cutIndex)));
        if (isWordCut) commonStart = commonStart.replaceFirst("\\p{L}+$", "");
        commonStart = commonStart.replaceFirst("[\\s._\\-(\\[]+$", "");
        return commonStart.isEmpty() ? firstBaseName : commonStart;
    }
}
