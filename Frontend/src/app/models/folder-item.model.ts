// The files and folders of a defined folder, as the Files page lists them (/files/scans, /files/items…).
import { MediaKind } from './defined-folder.model';
import { DataSourceKind } from './entity.model';

export type FolderScanState = 'RUNNING' | 'DONE' | 'FAILED';

export interface FolderScan {
  definedFolderIri: string;
  state: FolderScanState;
  itemCount: number;
  /** The end of the last complete scan, whose items are shown meanwhile; null when none. */
  finishedAt: string | null;
  errorMessage: string | null;
  isTruncated: boolean;
  problems: string[];
}

export type FolderItemKind = 'FILE' | 'FOLDER';
export type AssociationState = 'NOT_ASSOCIATED' | 'ASSOCIATED' | 'MISSING';
export type FolderItemView = 'TREE' | 'LIST';
/** What a folder is: a group of records (RecordSet, Record or RecordPart), or one instantiation made of all its files. */
export type FolderRole = 'RECORD_RESOURCE' | 'INSTANTIATION';
export type FileIntegrity = 'NOT_CHECKED' | 'UNCHANGED' | 'ALTERED';
/** The three levels of the description chain. */
export type DescriptionLevel = 'INSTANTIATION' | 'RECORD_RESOURCE' | 'EVENT';
export type FolderItemSortKey = 'NAME' | 'DESCRIBED_BY' | 'KIND' | 'SIZE' | 'CREATED' | 'MODIFIED';

/** An entity of the description chain. */
export interface DescribedEntity {
  /** null in a dry run, for an entity to create. */
  iri: string | null;
  name: string;
  level: DescriptionLevel;
  typeIri: string;
  date: string | null;
  dataSourceKind: DataSourceKind;
  dataSourceShortName: string | null;
}

/** One association of a file or folder with the entity that describes it, and the chain above that entity. */
export interface ItemAssociation {
  /** Folders only. */
  folderRole: FolderRole | null;
  /** Files only: the premis:File. */
  fileIri: string | null;
  describedEntity: DescribedEntity;
  recordResources: DescribedEntity[];
  events: DescribedEntity[];
  /** Files only: the rank of the file among those of its instantiation, from 1. */
  fileRank: number;
  fileCount: number;
  missingFileCount: number;
  /** A folder that is one instantiation: the files of the folder that it does not include. */
  notIncludedFileCount: number;
  dataSourceKind: DataSourceKind;
  dataSourceShortName: string | null;
}

export interface FolderItem {
  definedFolderIri: string;
  /** From the defined folder, with "/"; "" for the defined folder itself. */
  relativePath: string;
  name: string;
  itemKind: FolderItemKind;
  mediaKind: MediaKind | null;
  sizeInBytes: number | null;
  createdAt: string | null;
  modifiedAt: string | null;
  associationState: AssociationState;
  integrity: FileIntegrity | null;
  associations: ItemAssociation[];
  /** Folders only: the files inside that the current filters keep. */
  matchingFileCount: number;
  /** Folders only: the files inside that have no association. */
  fileCountToAssociate: number;
  isRecognisedTranscription: boolean;
}

/** The files (or the folders, when only folders are asked) by association state, whatever the other filters. */
export interface FolderItemCounts {
  notAssociatedCount: number;
  associatedCount: number;
  missingCount: number;
  totalCount: number;
}

export interface FolderItemPage {
  items: FolderItem[];
  totalCount: number;
  counts: FolderItemCounts;
  fileCountByExtension: Record<string, number>;
  scan: FolderScan;
}

/** Which items the page asks for; also the query parameters of GET /files/items. */
export interface FolderItemQuery {
  definedFolderIri: string;
  view?: FolderItemView;
  /** TREE only: the folder whose content is asked. */
  parentRelativePath?: string;
  associationState?: AssociationState | null;
  itemKind?: FolderItemKind | null;
  mediaKind?: MediaKind[];
  extension?: string[];
  createdFrom?: string | null;
  createdTo?: string | null;
  modifiedFrom?: string | null;
  modifiedTo?: string | null;
  /** A part of the name, or a pattern with * and ?. */
  nameText?: string;
  sortBy?: FolderItemSortKey;
  isDescending?: boolean;
  offset?: number;
  limit?: number;
}

/** Where an estimated date comes from, from the most to the least reliable. */
export type FileDateOrigin = 'FILE_NAME' | 'INSIDE_FILE' | 'FOLDER_NAME' | 'CREATED' | 'MODIFIED';

export interface EstimatedDate {
  /** YYYY-MM-DD */
  date: string;
  origin: FileDateOrigin;
}

/** One file or folder, for the item panel. */
export interface FolderItemDetails {
  item: FolderItem;
  actualPath: string | null;
  estimatedDates: EstimatedDate[];
  /** The date of the name and that of the inside differ by more than one day. */
  isDateDoubtful: boolean;
  technicalProperties: { label: string; value: string }[];
}

/** A File or a folder of an entity, for the entity editor. */
export interface EntityFile {
  fileIri: string | null;
  name: string;
  itemKind: FolderItemKind;
  mediaKind: MediaKind | null;
  definedFolderIri: string;
  definedFolderName: string;
  relativePath: string;
  /** null when the defined folder has no path on this computer. */
  actualPath: string | null;
  isFolderAvailable: boolean;
  isFound: boolean;
  sizeInBytes: number | null;
  instantiation: DescribedEntity | null;
}

export interface EntityFilePage {
  folders: EntityFile[];
  files: EntityFile[];
  fileCount: number;
}
