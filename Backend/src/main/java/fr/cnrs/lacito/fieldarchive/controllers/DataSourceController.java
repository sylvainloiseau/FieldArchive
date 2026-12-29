package fr.cnrs.lacito.fieldarchive.controllers;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import fr.cnrs.lacito.fieldarchive.dtos.*;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.services.DataSourceService;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.util.List;
import java.util.Map;

@RestController
@RequestMapping("/data-sources")
public class DataSourceController {

    private static final ObjectMapper JSON_MAPPER = new ObjectMapper();

    private final DataSourceService dataSourceService;

    public DataSourceController(DataSourceService dataSourceService) {
        this.dataSourceService = dataSourceService;
    }

    /** Creates an internal data source; answers it. */
    @PostMapping("/internal")
    public DataSourceDto createInternalDataSource(@RequestBody CreateInternalDataSourceRequest request) {
        dataSourceService.createInternalDataSource(request);
        return dataSourceService.getDataSource(request.getShortName());
    }

    @GetMapping
    public List<DataSourceDto> listDataSources() {
        return dataSourceService.listDataSources();
    }

    @GetMapping("/{shortName}")
    public DataSourceDto getDataSource(@PathVariable String shortName) {
        return dataSourceService.getDataSource(shortName);
    }

    /** Updates the description of a data source and, for an external one, how it is imported; answers it. */
    @PutMapping("/{shortName}")
    public DataSourceDto updateDataSource(@PathVariable String shortName,
                                          @RequestBody UpdateDataSourceRequest request) {
        dataSourceService.updateDataSource(shortName, request);
        return dataSourceService.getDataSource(shortName);
    }

    @DeleteMapping("/{shortName}")
    public ResponseEntity<Void> deleteDataSource(@PathVariable String shortName) {
        dataSourceService.deleteDataSource(shortName);
        return ResponseEntity.noContent().build();
    }

    /**
     * Creates an external source and imports it: the uploaded RDF file, else
     * {@code dataSource.definedFolderIri} or {@code dataSource.sourceLocation} (with a plugin, the
     * path it reads). Nothing is created when that first import fails. Answers the import result,
     * or 204 when there was nothing to import.
     */
    @PostMapping(value = "/external", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ResponseEntity<ImportResultDto> createExternalDataSource(
            @RequestPart("dataSource") CreateExternalDataSourceRequest request,
            @RequestPart(value = "file", required = false) MultipartFile uploadedRdfFile) {

        ImportResultDto importResult = dataSourceService.createExternalDataSource(request, uploadedRdfFile);
        return importResult == null ? ResponseEntity.noContent().build() : ResponseEntity.ok(importResult);
    }

    /**
     * Re-imports an external source, replacing its graph. Every parameter is optional and
     * defaults to what is recorded for the source; the values given are recorded once the import
     * succeeds. @RequestParam rather than @RequestPart, so that a body-less POST works as well as
     * a multipart upload (same style as ProjectController.importProjectBackupZip).
     *
     * @param definedFolderIri the defined folder to read, for the importers that ask for one
     * @param importerId      a plugin name or "rdf-file"
     * @param importerOptions the plugin options, as a JSON object
     * @param importBaseIri   the prefix of the IRIs a plugin mints
     */
    @PostMapping("/{shortName}/sync")
    public ImportResultDto synchronizeExternalDataSource(
            @PathVariable String shortName,
            @RequestParam(value = "file", required = false) MultipartFile uploadedRdfFile,
            @RequestParam(value = "sourceLocation", required = false) String sourceLocation,
            @RequestParam(value = "definedFolderIri", required = false) String definedFolderIri,
            @RequestParam(value = "importerId", required = false) String importerId,
            @RequestParam(value = "importerOptions", required = false) String importerOptions,
            @RequestParam(value = "importBaseIri", required = false) String importBaseIri) {

        return dataSourceService.synchronizeExternalDataSource(shortName, new DataSourceService.ImportParameters(
                importerId, parseImporterOptions(importerOptions), importBaseIri, sourceLocation, definedFolderIri, uploadedRdfFile));
    }

    private static Map<String, String> parseImporterOptions(String importerOptionsJson) {
        if (importerOptionsJson == null || importerOptionsJson.isBlank()) return null;
        try {
            return JSON_MAPPER.readValue(importerOptionsJson, new TypeReference<Map<String, String>>() {});
        } catch (IOException e) {
            throw new BadRequestException("importerOptions is not a JSON object of strings: " + e.getMessage());
        }
    }
}
