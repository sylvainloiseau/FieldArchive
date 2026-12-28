package fr.cnrs.lacito.fieldarchive.utils;

import java.util.Comparator;

/** The natural order of names: runs of digits compared as numbers, case ignored ({@code S3_2} before {@code S3_10}). */
public final class NaturalOrder {

    private NaturalOrder() {}

    public static final Comparator<String> COMPARATOR = NaturalOrder::compare;

    public static int compare(String nameA, String nameB) {
        int indexA = 0;
        int indexB = 0;
        while (indexA < nameA.length() && indexB < nameB.length()) {
            char characterOfA = nameA.charAt(indexA);
            char characterOfB = nameB.charAt(indexB);
            if (isDigit(characterOfA) && isDigit(characterOfB)) {
                int endOfNumberA = endOfNumber(nameA, indexA);
                int endOfNumberB = endOfNumber(nameB, indexB);
                String numberA = withoutLeadingZeros(nameA.substring(indexA, endOfNumberA));
                String numberB = withoutLeadingZeros(nameB.substring(indexB, endOfNumberB));
                int comparison = numberA.length() != numberB.length() ? Integer.compare(numberA.length(), numberB.length()) : numberA.compareTo(numberB);
                if (comparison != 0) return comparison;
                indexA = endOfNumberA;
                indexB = endOfNumberB;
            } else {
                int comparison = Character.compare(Character.toLowerCase(characterOfA), Character.toLowerCase(characterOfB));
                if (comparison != 0) return comparison;
                indexA++;
                indexB++;
            }
        }
        int comparison = Integer.compare(nameA.length() - indexA, nameB.length() - indexB);
        return comparison != 0 ? comparison : nameA.compareTo(nameB); // never 0 for different names
    }

    private static boolean isDigit(char character) {
        return character >= '0' && character <= '9';
    }

    private static int endOfNumber(String name, int startIndex) {
        int endIndex = startIndex;
        while (endIndex < name.length() && isDigit(name.charAt(endIndex))) endIndex++;
        return endIndex;
    }

    private static String withoutLeadingZeros(String number) {
        int startIndex = 0;
        while (startIndex < number.length() - 1 && number.charAt(startIndex) == '0') startIndex++;
        return number.substring(startIndex);
    }
}
