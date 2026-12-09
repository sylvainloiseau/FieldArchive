// src/app/models/data-source.model.ts

import { ImporterStatus, LastImport } from './importer.model';

/** A data source as the Datasources page shows it (mapped from the backend DataSourceDto). */
export interface DataSource {
  shortName: string; // Used as the named graph identifier
  displayName: string;
  description: string;
  sourceType: 'INTERNAL' | 'EXTERNAL';
  createdDate?: Date;
  lastSyncDate?: Date;
  previousImportDates?: Date[]; // never sent by the backend (see the plan's oddities)
  /** The recorded path or URL that the importer reads (external sources). */
  sourceLocation?: string;
  /** Display label of the importer: the plugin name, "RDF file", or the stored value without plugin. */
  importerLabel?: string;
  graphIRI?: string; // Named graph identifier (e.g. urn:datasource:shortName)
  isEditable?: boolean;
  recordCount?: number; // never sent by the backend
  tripleCount?: number; // Number of RDF triples in the source's named graph
  // External sources: how they are imported
  importerId?: string; // a plugin name or 'rdf-file'; the stored value when no plugin has it
  importerStatus?: ImporterStatus;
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
  sourceType: 'INTERNAL' | 'EXTERNAL';
  sourceLocation?: string;
}

export interface CreateExternalDataSourceRequest {
  dataSourceFormValue: DataSourceFormValue;
  /** The RDF file to upload; without it the backend reads dataSourceFormValue.sourceLocation (a file, or a plugin's directory). */
  uploadedRdfFile?: File | null;
  importerSettings: ImporterSettings;
}
