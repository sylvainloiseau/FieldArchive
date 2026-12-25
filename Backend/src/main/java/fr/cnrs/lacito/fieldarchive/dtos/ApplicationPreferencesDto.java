package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * The application preferences: settings of the application, not of a project
 * ({@code $FIELD_ARCHIVE_DATA/settings/application-preferences.json}).
 *
 * @param maximumDropDownSize the most entities a drop-down of the entity editor lists; beyond it the term picker is
 *                            used instead
 */
public record ApplicationPreferencesDto(int maximumDropDownSize) {}
