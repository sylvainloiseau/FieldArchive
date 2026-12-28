// The associations of files and folders with the entities that describe them (/files/associations, /files/candidates…).
import { DescribedEntity, EstimatedDate, FolderRole } from './folder-item.model';

export interface NewEntity {
  /** null: Record for a record resource, Activity for an event. */
  typeIri: string | null;
  name: string;
  date: string | null;
  activityTypeIri: string | null;
}

/** An existing entity, or a new one. */
export interface EntityChoice {
  existingIri: string | null;
  newEntity: NewEntity | null;
}

/** Body of POST /files/associations: files (or a folder) and the entities that describe them. */
export interface FileAssociationRequest {
  definedFolderIri: string;
  /** Several files are Files of the same Instantiation; a folder is a single path. */
  relativePaths: string[];
  folderRole: FolderRole | null;
  /** A folder that is one instantiation: its files left out. */
  excludedRelativePaths: string[];
  instantiation: EntityChoice | null;
  recordResource: EntityChoice | null;
  includedInRecordSetIri: string | null;
  event: EntityChoice | null;
  eventLinkPropertyIri: string | null;
  /** A file of another Instantiation leaves it; otherwise it is refused. */
  areAlreadyIncludedFilesMoved: boolean;
  isTranscription: boolean;
  transcribedRecordResourceIri: string | null;
  /** The recording, when it is not described yet: associated in the same change. */
  transcribedRecording: FileAssociationRequest | null;
}

/** What one Instantiation, or one folder, of a change becomes. */
export interface AssociationOutcome {
  definedFolderIri: string;
  relativePaths: string[];
  folderRole: FolderRole | null;
  fileCount: number;
  instantiation: DescribedEntity | null;
  recordResource: DescribedEntity | null;
  containingRecordResource: DescribedEntity | null;
  event: DescribedEntity | null;
}

export interface FileAssociationResult {
  /** To undo the change; null for a dry run, or when nothing was written. */
  changeId: string | null;
  outcomes: AssociationOutcome[];
  createdEntities: DescribedEntity[];
  associatedFileCount: number;
  movedFileCount: number;
  identicalCopyCount: number;
  associatedFolderCount: number;
  warnings: string[];
}

export interface AssociationRemovalResult {
  changeId: string | null;
  entities: DescribedEntity[];
  removedFileCount: number;
  removedFolderCount: number;
  deletedFileEntityCount: number;
  keptDescribedFileCount: number;
}

/** A file of a folder to describe as one instantiation; `reasonLeftOut` is null when the file is proposed. */
export interface ProposedFolderFile {
  relativePath: string;
  sizeInBytes: number | null;
  reasonLeftOut: string | null;
}

/** A request already filled in: what "Create all" sends, and what the dialog shows. */
export interface AssociationProposal {
  request: FileAssociationRequest;
  /** The existing entities that the request names. */
  referencedEntities: DescribedEntity[];
  estimatedDates: EstimatedDate[];
  isDateDoubtful: boolean;
  /** A folder of numbered images, or the card of a camera. */
  isOneInstantiationLikely: boolean;
  filesOfFolder: ProposedFolderFile[];
  transcribedRecordingName: string | null;
}

export type InstantiationGrouping = 'ONE_PER_FILE' | 'ONE_FOR_ALL';
export type RecordGrouping = 'PER_INSTANTIATION' | 'PER_BASE_NAME' | 'ONE_FOR_ALL';
export type EventGrouping = 'PER_RECORD' | 'PER_FOLDER' | 'ONE_FOR_ALL' | 'EXISTING' | 'NONE';

/** How several files are described together. */
export interface GroupingOptions {
  instantiationGrouping: InstantiationGrouping;
  areSplitRecordingsGrouped: boolean;
  isFolderLinked: boolean;
  recordGrouping: RecordGrouping;
  areTranscriptionsGrouped: boolean;
  eventGrouping: EventGrouping;
  existingEventIri: string | null;
  eventLinkPropertyIri: string | null;
  areAlreadyIncludedFilesMoved: boolean;
}

export interface DescribeTogetherRequest {
  definedFolderIri: string;
  relativePaths: string[];
  options: GroupingOptions;
}

/** Why an entity is proposed for a file or folder. */
export type CandidateReasonKind = 'SAME_PATH' | 'SAME_CONTENT' | 'SAME_LOCATION' | 'NAMED_IN_FILE' | 'TRANSCRIPTION_OF_SAME_BASE_NAME' | 'NEXT_PART'
  | 'SAME_FILE_NAME' | 'SAME_BASE_NAME' | 'SAME_FOLDER' | 'ONLY_RECORDING_OF_FOLDER' | 'CLOSE_DATE' | 'SIMILAR_NAME';

export interface CandidateReason {
  reason: CandidateReasonKind;
  /** The file, the folder or the date that explains the reason. */
  detail: string | null;
}

/** An entity proposed for a file or folder, with the chain above it. */
export interface DescriptionCandidate {
  entity: DescribedEntity;
  recordResources: DescribedEntity[];
  events: DescribedEntity[];
  reasons: CandidateReason[];
  score: number;
  /** The files that an Instantiation has already. */
  fileCount: number;
}

export type SureSuggestionKind = 'SAME_PATH' | 'SAME_LOCATION' | 'SPLIT_RECORDING' | 'TRANSCRIPTION';

/** Files whose description is not ambiguous. */
export interface SureSuggestion {
  suggestionId: string;
  kind: SureSuggestionKind;
  definedFolderIri: string;
  relativePaths: string[];
  /** The entity that gets the files; null when it is created. */
  entity: DescribedEntity | null;
  recordingName: string | null;
  explanation: string;
}

export interface RelinkRequest {
  definedFolderIri: string;
  relativePath: string;
  /** null: the same defined folder. */
  newDefinedFolderIri: string | null;
  newRelativePath: string;
}

export interface RelinkResult {
  changeId: string | null;
  pathCount: number;
  foundFileCount: number;
  missingPathExamples: string[];
  warnings: string[];
}

export type RelinkReason = 'SAME_CONTENT' | 'SAME_NAME_AND_SIZE' | 'SAME_NAME' | 'SAME_FOLDER_CONTENT';

export interface RelinkCandidate {
  definedFolderIri: string;
  relativePath: string;
  sizeInBytes: number | null;
  modifiedAt: string | null;
  reason: RelinkReason;
  isAlreadyAssociated: boolean;
}

export interface TechnicalPropertiesUpdate {
  changeId: string | null;
  updatedFileCount: number;
  /** The files that are missing or not associated. */
  skippedPaths: string[];
}

export type FileVerificationState = 'RUNNING' | 'DONE' | 'CANCELLED' | 'FAILED';

/** The comparison of the files of a defined folder with their recorded size and checksum. */
export interface FileVerification {
  definedFolderIri: string;
  state: FileVerificationState;
  fileCount: number;
  checkedFileCount: number;
  totalSizeInBytes: number;
  readSizeInBytes: number;
  alteredRelativePaths: string[];
  missingRelativePaths: string[];
  /** The files checked on their size only, no checksum being recorded. */
  withoutChecksumFileCount: number;
  startedAt: string;
  finishedAt: string | null;
  errorMessage: string | null;
}

/** A file that may be that of an entity without file. */
export interface FileCandidate {
  definedFolderIri: string;
  definedFolderName: string;
  relativePath: string;
  reason: CandidateReasonKind;
  isAlreadyAssociated: boolean;
}

export interface EntityWithoutFile {
  entity: DescribedEntity;
  recordResources: DescribedEntity[];
  events: DescribedEntity[];
  fileCandidates: FileCandidate[];
}

export interface EntityWithoutFilePage {
  entities: EntityWithoutFile[];
  totalCount: number;
}
