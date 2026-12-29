// Importers of external data sources (GET /importers)

/** Id of the built-in importer "Sync with an RDF file". */
export const RDF_FILE_IMPORTER_ID = 'rdf-file';

export type InputKind = 'FILE' | 'DIRECTORY' | 'FILE_OR_DIRECTORY';

/** Where an importer comes from: built in, the bundled plugin directory, or the user's one. */
export type ImporterOrigin = 'BUILT_IN' | 'BUNDLED' | 'USER';

export interface ImporterOption {
  name: string;
  description: string;
  defaultValue: string | null;
}

/** "Sync with an RDF file" (origin BUILT_IN) or a plugin of a ricImporterPlugins directory. */
export interface Importer {
  id: string;
  label: string;
  description: string;
  optionDefinitions: ImporterOption[];
  inputKind: InputKind;
  /** The source is imported from a defined folder of the project, chosen instead of a path. */
  isDefinedFolderRequired: boolean;
  origin: ImporterOrigin;
  version: string | null;
  pluginLocation: string | null;
}

export interface PluginProblem {
  pluginLocation: string;
  message: string;
  /** false for a note (a bundled plugin replaced by the user's one) */
  isError: boolean;
}

/** The two plugin directories (null when absent). */
export interface PluginDirectories {
  bundledPluginDirectory: string | null;
  userPluginDirectory: string | null;
}

/** The answer of GET /importers: the importers, the plugin problems and the plugin directories. */
export interface ImporterCatalog {
  /** The plugins by label, then "Sync with an RDF file" last. */
  importers: Importer[];
  pluginProblems: PluginProblem[];
  pluginDirectories: PluginDirectories;
}

/** How the stored importer of an external source resolves. */
export type ImporterResolutionStatus = 'RDF_FILE' | 'PLUGIN' | 'MISSING';

/** The last successful import of an external source. */
export interface LastImport {
  importerId: string;
  importerVersion: string | null;
  statementCount: number;
  importedAt: string;
  /** For a source imported from a defined folder, the name of this folder. */
  inputPathOrFileName: string;
  warnings: string[];
}

/** Answer of an import (sync, or creation of an external source). */
export interface ImportResult {
  dataSourceShortName: string | null;
  importedTripleCount: number;
  importerId: string;
  warnings: string[];
}
