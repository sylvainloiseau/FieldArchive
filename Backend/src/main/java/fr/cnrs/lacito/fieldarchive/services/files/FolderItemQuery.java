package fr.cnrs.lacito.fieldarchive.services.files;

import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.AssociationState;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderItemKind;
import fr.cnrs.lacito.fieldarchive.dtos.files.FileDtos.FolderItemView;
import fr.cnrs.lacito.fieldarchive.dtos.files.MediaKind;

import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;

/**
 * Which items of a defined folder the page asks for; also the query parameters of {@code GET /files/items}. A null or
 * empty filter keeps everything.
 *
 * @param parentRelativePath TREE only: the folder whose content is asked; empty for the defined folder
 * @param nameText           a part of the name, or a pattern with {@code *} and {@code ?}; case ignored
 */
public record FolderItemQuery(String definedFolderIri, FolderItemView view, String parentRelativePath, AssociationState associationState, FolderItemKind itemKind,
                              List<MediaKind> mediaKind, List<String> extension, LocalDate createdFrom, LocalDate createdTo, LocalDate modifiedFrom, LocalDate modifiedTo,
                              String nameText, SortKey sortBy, Boolean isDescending, Integer offset, Integer limit) {

    public enum SortKey { NAME, DESCRIBED_BY, KIND, SIZE, CREATED, MODIFIED }

    public static final int DEFAULT_LIMIT = 500;
    public static final int MAXIMUM_LIMIT = 5_000;

    /** Everything, as a list: what the operations on a whole folder use. */
    public static FolderItemQuery everyFileOf(String definedFolderIri) {
        return new FolderItemQuery(definedFolderIri, FolderItemView.LIST, "", null, FolderItemKind.FILE, null, null, null, null, null, null, null, null, null, 0, MAXIMUM_LIMIT);
    }

    /** Whether an item is kept only by some property of files. */
    boolean hasFileOnlyFilter() {
        return !isEmpty(mediaKind) || !isEmpty(extension);
    }

    boolean hasFilter() {
        return hasFileOnlyFilter() || associationState != null || itemKind != null || createdFrom != null || createdTo != null || modifiedFrom != null || modifiedTo != null
                || (nameText != null && !nameText.isBlank());
    }

    boolean matchesAttributes(FolderSnapshot.ScannedItem item, FilePatternMatcher namePatternMatcher, String foldedNameText) {
        if (item.isFolder() && hasFileOnlyFilter()) return false;
        if (!isEmpty(mediaKind) && !mediaKind.contains(MediaKind.ofFileName(item.name()))) return false;
        if (!isEmpty(extension) && !extension.contains(FileNames.extensionOf(item.name()))) return false;
        if (!isBetween(item.createdAt(), createdFrom, createdTo) || !isBetween(item.modifiedAt(), modifiedFrom, modifiedTo)) return false;
        if (namePatternMatcher != null) return namePatternMatcher.matches(item.name(), item.isFolder());
        return foldedNameText == null || fr.cnrs.lacito.fieldarchive.utils.TextNormalizer.fold(item.name()).contains(foldedNameText);
    }

    private static boolean isBetween(Instant instant, LocalDate from, LocalDate to) {
        if (from == null && to == null) return true;
        LocalDate day = instant.atZone(ZoneId.systemDefault()).toLocalDate();
        return (from == null || !day.isBefore(from)) && (to == null || !day.isAfter(to));
    }

    private static boolean isEmpty(List<?> values) {
        return values == null || values.isEmpty();
    }
}
