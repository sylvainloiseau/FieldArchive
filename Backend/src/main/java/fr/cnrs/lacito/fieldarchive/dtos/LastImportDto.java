package fr.cnrs.lacito.fieldarchive.dtos;

import com.fasterxml.jackson.annotation.JsonAlias;

import java.util.List;

/**
 * Summary of the last successful import of an external data source, stored as JSON in the
 * literal {@code app:lastImport}. The {@code @JsonAlias} read the names written by earlier versions.
 */
public class LastImportDto {
    @JsonAlias("importer")
    public String importerId;
    /** Version of the plugin, null for an RDF file. */
    public String importerVersion;
    @JsonAlias("statements")
    public long statementCount;
    @JsonAlias("date")
    public String importedAt;
    /** The path read, or the uploaded file's name; for a source imported from a defined folder, the name of this folder. */
    @JsonAlias("input")
    public String inputPathOrFileName;
    public List<String> warnings;
}
