package fr.cnrs.lacito.fieldarchive.services.importer;

/**
 * Something found while scanning the plugin directories.
 *
 * @param pluginLocation the jar or plugin directory concerned
 * @param isError    true for a plugin that could not be loaded; false for a note (a bundled
 *                 plugin replaced by the user's one)
 */
public record PluginProblem(String pluginLocation, String message, boolean isError) {
}
