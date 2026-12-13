import { DataSourceKind } from './entity.model';
import { ImporterResolutionStatus, LastImport } from './importer.model';

/** A data source as GET /data-sources answers it (backend DataSourceDto). */
export interface DataSourceDto {
  shortName: string;
  displayName: string;
  description: string;
  dataSourceKind: DataSourceKind;
  isEditable: boolean;
  graphIri: string;
  /** The raw recorded importer value (app:sourceTool), shown when no plugin has it. */
  storedImporterValue: string | null;
  sourceLocation: string | null;
  createdAt: string | null;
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
  dataSourceKind: DataSourceKind;
  lastSyncedAt?: Date;
  /** The recorded path or URL that the importer reads (external sources). */
  sourceLocation?: string | null;
  /** Display label of the importer: the plugin name, "RDF file", or the stored value without plugin. */
  importerLabel?: string;
  graphIri?: string; // the data source graph (e.g. urn:datasource:shortName)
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
  importerId: string;
  importerOptions?: Record<string, string>;
  importBaseIri?: string;
}

/** Body of PUT /data-sources/{shortName}; an absent field is left unchanged. */
export interface UpdateDataSourceRequest {
  displayName?: string;
  description?: string;
  sourceLocation?: string | null;
  importerId?: string;
  importerOptions?: Record<string, string>;
  importBaseIri?: string;
}

/** What the form sends about the importer of an external source. */
export interface ImporterSettings {
  importerId: string;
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
