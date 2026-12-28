package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.DefinedFolderSettingsDto;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.ExclusionReason;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;

import java.util.List;
import java.util.Set;

/** Which files and folders of a defined folder the Files page shows, and which rule leaves each other one out. */
public final class FolderItemFilter {

    /** The files that lameta writes next to the files they describe. */
    public static final Set<String> SIDECAR_EXTENSIONS = Set.of("meta", "session", "person", "sprj");
    /** Files that operating systems write by themselves: never shown. */
    private static final Set<String> SYSTEM_FILE_NAMES = Set.of("thumbs.db", "desktop.ini", "$recycle.bin", "system volume information", "icon\r");

    /** @param pattern the excluded pattern that applied; null for another reason */
    public record Exclusion(ExclusionReason reason, String pattern) {}

    private final DefinedFolderSettingsDto settings;
    private final List<FilePatternMatcher> includedPatternMatchers;
    private final List<FilePatternMatcher> excludedPatternMatchers;

    public FolderItemFilter(DefinedFolderSettingsDto settings) {
        this.settings = settings;
        this.includedPatternMatchers = settings.includedPatterns().stream().map(FilePatternMatcher::new).toList();
        this.excludedPatternMatchers = settings.excludedPatterns().stream().map(FilePatternMatcher::new).toList();
    }

    /** Why a folder is not entered; null when it is. */
    public Exclusion exclusionOfFolder(String relativePath, boolean isHidden) {
        if (!settings.isRecursive()) return new Exclusion(ExclusionReason.SUBFOLDER, null);
        return commonExclusionOf(relativePath, isHidden, true);
    }

    /** Why a file is left out; null when it is shown. */
    public Exclusion exclusionOfFile(String relativePath, boolean isHidden) {
        Exclusion commonExclusion = commonExclusionOf(relativePath, isHidden, false);
        if (commonExclusion != null) return commonExclusion;
        String fileName = RelativePath.nameOf(relativePath);
        if (!settings.areSidecarFilesIncluded() && SIDECAR_EXTENSIONS.contains(FileNames.extensionOf(fileName))) return new Exclusion(ExclusionReason.SIDECAR_FILE, null);
        if (!includedPatternMatchers.isEmpty() && includedPatternMatchers.stream().noneMatch(matcher -> matcher.matches(relativePath, false) || isInFolderMatching(relativePath, matcher))) {
            return new Exclusion(ExclusionReason.NOT_AN_INCLUDED_PATTERN, null);
        }
        if (!settings.includedMediaKinds().isEmpty() && !settings.includedMediaKinds().contains(MediaKind.ofFileName(fileName))) {
            return new Exclusion(ExclusionReason.NOT_AN_INCLUDED_MEDIA_KIND, null);
        }
        return null;
    }

    private Exclusion commonExclusionOf(String relativePath, boolean isHidden, boolean isFolder) {
        String itemName = RelativePath.nameOf(relativePath);
        if (SYSTEM_FILE_NAMES.contains(itemName.toLowerCase(java.util.Locale.ROOT))) return new Exclusion(ExclusionReason.SYSTEM_FILE, null);
        if (!settings.areHiddenFilesIncluded() && (isHidden || itemName.startsWith("."))) return new Exclusion(ExclusionReason.HIDDEN_FILE, null);
        for (FilePatternMatcher excludedPatternMatcher : excludedPatternMatchers) {
            if (excludedPatternMatcher.matches(relativePath, isFolder)) return new Exclusion(ExclusionReason.EXCLUDED_PATTERN, excludedPatternMatcher.pattern());
        }
        return null;
    }

    /** An included pattern that names a folder ({@code Sessions/}) includes every file inside it. */
    private static boolean isInFolderMatching(String relativePath, FilePatternMatcher matcher) {
        for (String folder = RelativePath.parentOf(relativePath); folder != null && !folder.isEmpty(); folder = RelativePath.parentOf(folder)) {
            if (matcher.pattern().trim().endsWith("/") && matcher.matches(folder, true)) return true;
        }
        return false;
    }
}
