package fr.cnrs.lacito.fieldarchive.dtos;



import java.util.Map;

public class DataSourceDto {
    public String shortName;
    public String displayName;
    public String description;

    public DataSourceKind dataSourceKind;
    public boolean isEditable;

    public String graphIri;      // urn:datasource:xxx
    /** The importer value stored for the source (app:sourceTool), which importerId resolves. */
    public String storedImporterValue;
    /** The file or directory imported; for a source imported from a defined folder, the path of this folder (null: to locate). */
    public String sourceLocation;

    public String lastSyncedAt;
    /** Number of triples in the source's named graph. */
    public long tripleCount;

    // External sources: how they are imported (services/importer/)
    /** Importer id (a plugin name or "rdf-file"), or the stored value when no plugin has it. */
    public String importerId;
    /** RDF_FILE, PLUGIN or MISSING (no plugin for the stored value). */
    public ImporterResolutionStatus importerStatus;
    public Map<String, String> importerOptions;
    /** The defined folder the source is imported from; null for a source imported from a path or an uploaded file. */
    public String definedFolderIri;
    public String definedFolderName;
    /** Prefix of the IRIs minted by a plugin; null until set or first imported. */
    public String importBaseIri;
    /** The base IRI proposed when none is set: {@code <project prefix>/source/<shortName>}. */
    public String defaultImportBaseIri;
    public LastImportDto lastImport;
}