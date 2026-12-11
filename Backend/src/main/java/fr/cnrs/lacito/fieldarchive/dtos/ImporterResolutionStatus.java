package fr.cnrs.lacito.fieldarchive.dtos;

/** What a stored importer value resolves to: an RDF file, a loaded plugin, or a plugin that is missing. */
public enum ImporterResolutionStatus {
    RDF_FILE, PLUGIN, MISSING
}
