package fr.cnrs.lacito.fieldarchive.services.importer;

import java.util.Map;

/**
 * @param baseIri for a plugin, the prefix under which it mints the IRIs of the imported
 *                entities; for an RDF file, the base against which relative IRIs are resolved
 * @param importerOptions plugin options (name → value); empty for RDF files
 * @param definedFolderIri the defined folder that is read, for a plugin that asks for it; else null
 */
public record ImportSettings(String baseIri, Map<String, String> importerOptions, String definedFolderIri) {

    public ImportSettings {
        importerOptions = importerOptions == null ? Map.of() : Map.copyOf(importerOptions);
    }
}
