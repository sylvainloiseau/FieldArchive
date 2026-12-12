import { DataSourceKind } from './entity.model';
import { ImporterResolutionStatus, LastImport } from './importer.model';

/** A data source as the Datasources page shows it (mapped from the backend DataSourceDto). */
export interface DataSource {
  /** Identifies the data source in the project; its named graph is graphIri. */
  shortName: string;
  displayName: string;
  description: string;
  dataSourceKind: DataSourceKind;
  createdAt?: Date;
  lastSyncedAt?: Date;
  /** The recorded path or URL that the importer reads (external sources). */
  sourceLocation?: string;
  /** Display label of the importer: the plugin name, "RDF file", or the stored value without plugin. */
  importerLabel?: string;
  graphIri?: string; // the data source graph (e.g. urn:datasource:shortName)
  isEditable?: boolean;
  tripleCount?: number; // Number of RDF triples in the source's named graph
  // External sources: how they are imported
  importerId?: string; // a plugin name or 'rdf-file'; the stored value when no plugin has it
  importerStatus?: ImporterResolutionStatus;
  importerOptions?: Record<string, string>;
  importBaseIri?: string | null; // prefix of the IRIs minted by a plugin
  defaultImportBaseIri?: string;
  lastImport?: LastImport | null;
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
