package fr.cnrs.lacito.fieldarchive.dtos;

import fr.cnrs.lacito.fieldarchive.services.importer.ImporterOrigin;
import fr.cnrs.lacito.ricimporterplugin.InputKind;
import java.util.List;

/** Payloads of {@code /importers}. */
public final class ImporterDtos {

    private ImporterDtos() {
    }

    /** One plugin option, as described by the plugin. */
    public record ImporterOptionDto(String name, String description, String defaultValue) {
    }

    /**
     * @param optionDefinitions the options to show; the defined folder is not one of them
     * @param inputKind      {@code FILE}, {@code DIRECTORY} or {@code FILE_OR_DIRECTORY}
     * @param isDefinedFolderRequired whether a defined folder is chosen instead of a path
     * @param origin         {@code BUILT_IN}, {@code BUNDLED} or {@code USER}
     * @param pluginLocation the plugin's jar or directory; null for the built-in importer
     */
    public record ImporterDto(String id, String label, String description, List<ImporterOptionDto> optionDefinitions,
                              InputKind inputKind, boolean isDefinedFolderRequired, ImporterOrigin origin, String version, String pluginLocation) {
    }

    /** @param isError false for a note (a bundled plugin replaced by the user's one) */
    public record PluginProblemDto(String pluginLocation, String message, boolean isError) {
    }

    /**
     * @param bundledPluginDirectory null when no bundled directory was found
     * @param userPluginDirectory    $FIELD_ARCHIVE_DATA/ricImporterPlugins (null only for a registry built without one, in tests)
     */
    public record PluginDirectoriesDto(String bundledPluginDirectory, String userPluginDirectory) {
    }

    /** The plugins by label, then "Sync with an RDF file" last. */
    public record ImporterCatalogDto(List<ImporterDto> importers, List<PluginProblemDto> pluginProblems,
                                     PluginDirectoriesDto pluginDirectories) {
    }
}
