package fr.cnrs.lacito.fieldarchive.utils;

import java.text.Normalizer;
import java.util.*;

/**
 * Text normalization shared by the natural-language features (history search, entity
 * search, RiC-O digest search, built-in agent): lowercase, accents removed, split on
 * anything that is not a letter or a digit.
 */
public final class TextNormalizer {

    private TextNormalizer() {}

    private static final Set<String> STOP_WORDS = Set.copyOf(Arrays.asList(
            // English
            "a", "an", "the", "of", "to", "in", "on", "for", "and", "or", "with", "by", "from", "is",
            "are", "was", "were", "be", "all", "every", "any", "that", "this", "these", "those", "which",
            "who", "whom", "what", "me", "my", "it", "its", "as", "at", "into", "their", "there", "please",
            // French
            "le", "la", "les", "l", "un", "une", "des", "de", "du", "d", "et", "ou", "a", "au", "aux",
            "en", "dans", "sur", "pour", "par", "avec", "est", "sont", "qui", "que", "quel", "quelle",
            "quels", "quelles", "ce", "cet", "cette", "ces", "tous", "toutes", "tout", "son", "sa", "ses",
            "leur", "leurs", "moi", "mon", "ma", "mes", "s", "il", "elle", "y"
    ));

    /** Lowercase and remove diacritics, keeping every other character. */
    public static String fold(String text) {
        if (text == null) return "";
        String decomposed = Normalizer.normalize(text, Normalizer.Form.NFD);
        return decomposed.replaceAll("\\p{M}+", "").toLowerCase(Locale.ROOT);
    }

    /** Folded foldedTokens, stop words included. */
    public static List<String> foldedTokens(String text) {
        List<String> tokens = new ArrayList<>();
        for (String token : fold(text).split("[^\\p{L}\\p{N}]+")) {
            if (!token.isEmpty()) tokens.add(token);
        }
        return tokens;
    }

    /** Folded foldedTokens without stop words. */
    public static Set<String> foldedContentWords(String text) {
        Set<String> contentWords = new LinkedHashSet<>();
        for (String token : foldedTokens(text)) {
            if (!STOP_WORDS.contains(token)) contentWords.add(token);
        }
        return contentWords;
    }

    public static double jaccardSimilarity(Set<String> a, Set<String> b) {
        if (a.isEmpty() || b.isEmpty()) return 0;
        Set<String> intersection = new HashSet<>(a);
        intersection.retainAll(b);
        Set<String> union = new HashSet<>(a);
        union.addAll(b);
        return (double) intersection.size() / union.size();
    }

    /** Splits camelCase / snake_case local names into words: "hasOrHadDemographicGroup" → "has or had demographic group". */
    public static String splitLocalName(String localName) {
        if (localName == null) return "";
        return localName.replaceAll("([a-z0-9])([A-Z])", "$1 $2").replace('_', ' ').replace('-', ' ');
    }

    public static int levenshteinDistance(String a, String b) {
        int[] previousRow = new int[b.length() + 1];
        int[] currentRow = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) previousRow[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            currentRow[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                int cost = a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1;
                currentRow[j] = Math.min(Math.min(currentRow[j - 1] + 1, previousRow[j] + 1), previousRow[j - 1] + cost);
            }
            int[] swappedRow = previousRow; previousRow = currentRow; currentRow = swappedRow;
        }
        return previousRow[b.length()];
    }

    /** 1.0 for identical words, decreasing with the edit distance relative to the longer word. */
    public static double levenshteinSimilarity(String a, String b) {
        if (a.equals(b)) return 1.0;
        int longerLength = Math.max(a.length(), b.length());
        if (longerLength == 0) return 1.0;
        return 1.0 - (double) levenshteinDistance(a, b) / longerLength;
    }

    /**
     * A folded copy of a text that remembers, for each folded character, the index of the
     * original character it comes from — so that a regex matched on the folded text can
     * extract the original, case- and accent-preserving substring.
     */
    public static final class FoldedText {
        public final String originalText;
        public final String foldedText;
        private final int[] originalIndexOfFoldedCharacter;

        private FoldedText(String originalText, String foldedText, int[] originalIndexOfFoldedCharacter) {
            this.originalText = originalText;
            this.foldedText = foldedText;
            this.originalIndexOfFoldedCharacter = originalIndexOfFoldedCharacter;
        }

        public static FoldedText of(String originalText) {
            StringBuilder foldedText = new StringBuilder();
            List<Integer> originalIndexes = new ArrayList<>();
            for (int i = 0; i < originalText.length(); i++) {
                String foldedCharacters = fold(String.valueOf(originalText.charAt(i)));
                for (int k = 0; k < foldedCharacters.length(); k++) {
                    foldedText.append(foldedCharacters.charAt(k));
                    originalIndexes.add(i);
                }
            }
            int[] originalIndexOfFoldedCharacter = new int[originalIndexes.size() + 1];
            for (int i = 0; i < originalIndexes.size(); i++) originalIndexOfFoldedCharacter[i] = originalIndexes.get(i);
            originalIndexOfFoldedCharacter[originalIndexes.size()] = originalText.length();
            return new FoldedText(originalText, foldedText.toString(), originalIndexOfFoldedCharacter);
        }

        /** Original substring corresponding to foldedText[foldedStart, foldedEnd). */
        public String originalSubstring(int foldedStart, int foldedEnd) {
            if (foldedStart >= foldedEnd) return "";
            int originalStart = originalIndexOfFoldedCharacter[foldedStart];
            int originalEnd = foldedEnd >= originalIndexOfFoldedCharacter.length - 1 ? originalText.length() : originalIndexOfFoldedCharacter[foldedEnd - 1] + 1;
            return originalText.substring(originalStart, originalEnd);
        }
    }
}
