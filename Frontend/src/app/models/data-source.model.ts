import { DataSourceKind } from './entity.model';
import { ImporterResolutionStatus, LastImport } from './importer.model';

/** A data source as GET /data-sources answers it (backend DataSourceDto). */
export interface DataSourceDto {
  shortName: string;
  displayName: string;
  description: string;
  /** null when the stored app:sourceType is unknown (a damaged descriptor). */
  dataSourceKind: DataSourceKind | null;
  isEditable: boolean;
  /** null when the descriptor has no app:graph (a damaged descriptor). */
  graphIri: string | null;
  /** The raw recorded importer value (app:sourceTool), shown when no plugin has it. */
  storedImporterValue: string | null;
  /** The path imported; for a source with a defined folder, the path of this folder (null: to locate). */
  sourceLocation: string | null;
  /** The defined folder the source is imported from; null for one imported from a path or an uploaded file. */
  definedFolderIri: string | null;
  definedFolderName: string | null;
  lastSyncedAt: string | null;
  tripleCount: number;
  importerId: string | null;
  importerStatus: ImporterResolutionStatus | null;
  importerOptions: Record<string, string> | null;
  importBaseIri: string | null;
  defaultImportBaseIri: string | null;
  lastImport: LastImport | null;
}

/** A data source as the Datasources page shows it (mapped from the backend DataSourceDto). */
export interface DataSource {
  /** Identifies the data source in the project; its named graph is graphIri. */
  shortName: string;
  displayName: string;
  description: string;
  /** As the backend sends it: null for a damaged descriptor, never taken as the internal source. */
  dataSourceKind: DataSourceKind | null;
  lastSyncedAt?: Date;
  /** The recorded path or URL that the importer reads (external sources). */
  sourceLocation?: string | null;
  /** The defined folder it is imported from, for the importers that read one; sourceLocation is then its path. */
  definedFolderIri?: string | null;
  definedFolderName?: string | null;
  /** Display label of the importer: the plugin name, "RDF file", or the stored value without plugin. */
  importerLabel?: string;
  graphIri?: string | null; // the data source graph (e.g. urn:datasource:shortName); null for a damaged descriptor
  isEditable?: boolean;
  tripleCount?: number; // Number of RDF triples in the source's named graph
  // External sources: how they are imported
  importerId?: string | null; // a plugin name or 'rdf-file'; the stored value when no plugin has it
  importerStatus?: ImporterResolutionStatus | null;
  importerOptions?: Record<string, string>;
  importBaseIri?: string | null; // prefix of the IRIs minted by a plugin
  defaultImportBaseIri?: string | null;
  lastImport?: LastImport | null;
}

/** Body of POST /data-sources/internal. */
export interface CreateInternalDataSourceRequest {
  shortName: string;
  displayName: string;
  description: string;
}

/** Body of POST /data-sources/external (its JSON part `dataSource`); the importer fields: see ImporterSettings. */
export interface CreateExternalDataSourceRequest {
  shortName: string;
  displayName: string;
  description: string;
  sourceLocation: string;
  definedFolderIri?: string;
  importerId: string;
  importerOptions?: Record<string, string>;
  importBaseIri?: string;
}

/** Body of PUT /data-sources/{shortName}; an absent field is left unchanged. */
export interface UpdateDataSourceRequest {
  displayName?: string;
  description?: string;
  sourceLocation?: string | null;
  definedFolderIri?: string;
  importerId?: string;
  importerOptions?: Record<string, string>;
  importBaseIri?: string;
}

/** What the form sends about the importer of an external source. */
export interface ImporterSettings {
  importerId: string;
  /** Only for an importer that reads a defined folder. */
  definedFolderIri?: string;
  /** Plugins only; omitted for an RDF file (the stored options are then kept). */
  importerOptions?: Record<string, string>;
  /** Plugins only; '' = the default base IRI. Omitted for an RDF file (the stored one is kept). */
  importBaseIri?: string;
}

/** The value of the data source form, for an internal or an external source. */
export interface DataSourceFormValue {
  shortName: string;
  displayName: string;
  description: string;
  dataSourceKind: DataSourceKind;
  sourceLocation?: string;
}

/**
 * What the Datasources form gives to create an external source (the argument of
 * DataSourceHttpService.createExternalDataSourceAndImport, not the request body).
 */
export interface ExternalDataSourceToCreate {
  dataSourceFormValue: DataSourceFormValue;
  /** The RDF file to upload; without it the backend reads dataSourceFormValue.sourceLocation (a file, or a plugin's directory). */
  uploadedRdfFile?: File | null;
  importerSettings: ImporterSettings;
}
