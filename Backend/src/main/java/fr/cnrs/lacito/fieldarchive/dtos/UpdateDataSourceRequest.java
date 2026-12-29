package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.Map;

import lombok.Getter;
import lombok.Setter;

@Getter
@Setter
public class UpdateDataSourceRequest {
    private String displayName;
    private String description;

    // external sources only: path of the RDF file to re-read on sync
    private String sourceLocation;
    // external sources only: the defined folder to re-read on sync, in place of a path
    private String definedFolderIri;

    // How the source is imported: a plugin name or "rdf-file" (default: unchanged, or rdf-file on creation)
    private String importerId;
    // Plugin options (name -> value); null = unchanged
    private Map<String, String> importerOptions;
    // Prefix of the IRIs minted by a plugin; null = unchanged
    private String importBaseIri;
}
