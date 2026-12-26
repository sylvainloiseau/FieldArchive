package fr.cnrs.lacito.fieldarchive.services.files;

import java.util.regex.Pattern;

/**
 * One file name pattern of a defined folder, read as in {@code .gitignore} files: case ignored; {@code *} and {@code ?}
 * stop at a {@code /}, {@code **} does not; a pattern without {@code /} applies at any depth; one that ends with
 * {@code /} means a folder and its content. (Java's globs differ on the first three points.)
 */
public final class FilePatternMatcher {

    private final String pattern;
    private final boolean isFolderOnly;
    private final Pattern regularExpression;

    public FilePatternMatcher(String pattern) {
        this.pattern = pattern;
        String patternToRead = RelativePath.toNfc(pattern.trim());
        isFolderOnly = patternToRead.endsWith("/");
        if (isFolderOnly) patternToRead = patternToRead.substring(0, patternToRead.length() - 1);
        boolean isAnchored = patternToRead.indexOf('/') >= 0;
        if (patternToRead.startsWith("/")) patternToRead = patternToRead.substring(1);
        regularExpression = Pattern.compile((isAnchored ? "" : "(?:.*/)?") + toRegularExpression(patternToRead),
                Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE);
    }

    private static String toRegularExpression(String patternToRead) {
        StringBuilder expression = new StringBuilder();
        for (int index = 0; index < patternToRead.length(); index++) {
            char character = patternToRead.charAt(index);
            if (character == '*' && index + 1 < patternToRead.length() && patternToRead.charAt(index + 1) == '*') {
                index++;
                if (index + 1 < patternToRead.length() && patternToRead.charAt(index + 1) == '/') {
                    index++;
                    expression.append("(?:.*/)?"); // "**/": any number of folders, none included
                } else {
                    expression.append(".*");
                }
            } else if (character == '*') {
                expression.append("[^/]*");
            } else if (character == '?') {
                expression.append("[^/]");
            } else {
                expression.append(Pattern.quote(String.valueOf(character)));
            }
        }
        return expression.toString();
    }

    public String pattern() {
        return pattern;
    }

    public boolean matches(String relativePath, boolean isFolder) {
        if (isFolderOnly && !isFolder) return false;
        return regularExpression.matcher(relativePath).matches();
    }
}
