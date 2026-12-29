// The defined folders of the project and the files settings (/files/defined-folders, /files/settings).
import { DataSourceKind } from './entity.model';

/** NOT_LOCATED: a folder named in the data, without path on this computer yet. */
export type FolderAvailability = 'AVAILABLE' | 'NOT_LOCATED' | 'NOT_FOUND' | 'NOT_READABLE';

/** What a file holds, from its extension; ANNOTATION is for the files of linguistic tools. */
export type MediaKind = 'AUDIO' | 'VIDEO' | 'STILL_IMAGE' | 'DOCUMENT' | 'ANNOTATION' | 'OTHER';

/** The order of the six-digit dates of the file names. */
export type FileNameDateFormat = 'YYMMDD' | 'DDMMYY' | 'MMDDYY';

/** What the Files page shows of a defined folder; an empty list of included kinds or patterns keeps everything. */
export interface DefinedFolderSettings {
  isRecursive: boolean;
  includedMediaKinds: MediaKind[];
  includedPatterns: string[];
  excludedPatterns: string[];
  areHiddenFilesIncluded: boolean;
  /** The metadata files that lameta writes next to the files (.meta, .session…). */
  areSidecarFilesIncluded: boolean;
  /** null: such numbers are not read as dates. */
  fileNameDateFormat: FileNameDateFormat | null;
}

export interface DefinedFolder {
  iri: string;
  name: string;
  dataSourceKind: DataSourceKind;
  dataSourceShortName: string | null;
  /** The absolute path of the folder on this computer; null for a folder to locate. */
  rootPath: string | null;
  /** A path that its data source gives, to confirm. */
  suggestedRootPath: string | null;
  settings: DefinedFolderSettings;
  availability: FolderAvailability;
  availabilityMessage: string | null;
  associatedFileCount: number;
  /** null until the folder is scanned. */
  fileCountToAssociate: number | null;
  warnings: string[];
}

export interface CreateDefinedFolderRequest {
  name: string;
  rootPath: string;
  settings: DefinedFolderSettings | null;
}

export interface UpdateDefinedFolderRequest {
  name: string;
  settings: DefinedFolderSettings;
}

/** What a new path of a defined folder gives: how many of its associated files exist under it. */
export interface RootPathCheck {
  rootPath: string;
  associatedFileCount: number;
  foundFileCount: number;
  missingFileExamples: string[];
  warnings: string[];
}

/** What keeps a relative path in a defined folder once its path and settings are deleted. */
export interface DefinedFolderDeletion {
  fileCount: number;
  instantiationCount: number;
  recordSetCount: number;
  recordCount: number;
  recordPartCount: number;
  /** The data sources that can no longer be synchronised until the folder has a path again. */
  importedDataSourceNames: string[];
  isEntityDeleted: boolean;
}

export type ExclusionReason = 'HIDDEN_FILE' | 'SYSTEM_FILE' | 'SIDECAR_FILE' | 'EXCLUDED_PATTERN' | 'NOT_AN_INCLUDED_PATTERN'
  | 'NOT_AN_INCLUDED_MEDIA_KIND' | 'SUBFOLDER' | 'SYMBOLIC_LINK';

/** The items that one rule leaves out. */
export interface ExcludedItems {
  reason: ExclusionReason;
  pattern: string | null;
  fileCount: number;
  folderCount: number;
  examples: string[];
}

export interface FolderFilterPreview {
  includedFileCount: number;
  leftOutFileCount: number;
  leftOutFolderCount: number;
  includedFileExamples: string[];
  excludedItems: ExcludedItems[];
  isTruncated: boolean;
  problems: string[];
}

/** The properties that the application can write about a file by itself. */
export type TechnicalPropertyKind = 'ORIGINAL_NAME' | 'SIZE' | 'FORMAT' | 'CHECKSUM' | 'RECORDING_DATE' | 'REPRESENTATION_TYPE';

/** The names of the entities created from a file; {fileName}, {baseName} and {date} are replaced. */
export interface NameTemplates {
  instantiation: string;
  recordResource: string;
  event: string;
}

/** The settings of the Files page that hold for the whole project; the lists are added to those the application knows. */
export interface FilesSettings {
  nameTemplates: NameTemplates;
  technicalProperties: TechnicalPropertyKind[];
  transcriptionExtensions: string[];
  subtitleExtensions: string[];
  transcriptionWords: string[];
}

export interface FilesSettingsAnswer {
  settings: FilesSettings;
  defaultSettings: FilesSettings;
  knownTranscriptionVocabulary: { transcriptionExtensions: string[]; subtitleExtensions: string[]; transcriptionWords: string[] };
}
