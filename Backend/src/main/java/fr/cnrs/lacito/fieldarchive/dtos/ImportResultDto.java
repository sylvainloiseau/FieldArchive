package fr.cnrs.lacito.fieldarchive.dtos;

import java.time.OffsetDateTime;
import java.util.List;

/** What one import answers (a failed import is an error answer): the number of statements imported and the importer's warnings. */
public class ImportResultDto {
    /** The data source imported into, for the import of an external data source; else null. */
    public String dataSourceShortName;
    /** The named graph imported into, for an RDF file imported into the internal data source; else null. */
    public String targetGraphIri;
    public long importedTripleCount;
    public OffsetDateTime importedAt;
    /** A remark on the import as a whole (the files a backup restore could not restore), else null. */
    public String message;
    /** The importer used (a plugin name or "rdf-file"). */
    public String importerId;
    /** Warnings logged by the importer during the import. */
    public List<String> warnings = List.of();

    public static ImportResultDto successful(long importedTripleCount) {
        ImportResultDto importResult = new ImportResultDto();
        importResult.importedTripleCount = importedTripleCount;
        importResult.importedAt = OffsetDateTime.now();
        return importResult;
    }
}
