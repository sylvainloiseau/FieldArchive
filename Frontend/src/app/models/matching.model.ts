import { DataSourceKind } from './entity.model';
/**
 * Data matching: links between IRIs of different data sources that denote the same entity.
 * Mirrors the backend DTOs of /matching (dtos/matching/*).
 */

export type MatchStatus = 'PROPOSED' | 'ACCEPTED' | 'REJECTED' | 'MANUAL' | 'INFERRED';
export type LinkOrigin = 'ALGORITHM' | 'USER' | 'INFERENCE';
export type LinkAction = 'ACCEPT' | 'REJECT' | 'UNDO';
export type InferenceStepKind = 'LINK' | 'IDENTICAL';
export type ConflictKind = 'SAME_SOURCE_IN_CLUSTER' | 'REJECTED_INSIDE_CLUSTER';
export type PairComparisonOutcome = 'PROPOSABLE' | 'INSUFFICIENT_EVIDENCE' | 'BELOW_THRESHOLD' | 'NO_SHARED_GROUP';

export interface EntityNode {
  dataSourceShortName: string;
  iri: string;
  /** The display name recorded in the link. */
  displayName?: string | null;
  typeIris?: string[];
}

/** An entity node without its recorded name and types: what identifies it. */
export type EntityNodeReference = Pick<EntityNode, 'dataSourceShortName' | 'iri'>;

export interface ConceptEvidence {
  conceptName: string;
  comparator: string;
  weight: number;
  score: number;
  valueA: string;
  valueB: string;
}

export interface InferenceStep {
  kind: InferenceStepKind;
  linkId?: string | null;
  status?: MatchStatus | null;
  from: EntityNode;
  to: EntityNode;
}

export interface MatchLink {
  id: string;
  entityA: EntityNode;
  entityB: EntityNode;
  status: MatchStatus;
  origin: LinkOrigin;
  typeGroupId: string | null;
  typeGroupLabel: string | null;
  score: number | null;
  comparedWeight: number | null;
  evidence: ConceptEvidence[];
  inferredFrom: string[];
  proposedAt: string | null;
  decidedAt: string | null;
  note: string | null;
  // computed when read
  isSuperseded: boolean;
  isOrphanA: boolean;
  isOrphanB: boolean;
  hasTypeMismatch: boolean;
  isInConflict: boolean;
  inferenceSteps: InferenceStep[];
}

/** The link filter of the review panel, and the page: the parameters of GET /matching/links. */
export interface MatchLinkQuery {
  dataSourceShortNameA: string;
  dataSourceShortNameB: string;
  status?: MatchStatus[];
  typeGroupId?: string | null;
  minimumScore?: number | null;
  searchText?: string | null;
  includeSuperseded?: boolean;
  includeOrphaned?: boolean;
  offset?: number;
  limit?: number;
}

export interface MatchLinkPage {
  totalCount: number;
  links: MatchLink[];
}

export interface MatchingRunSummary {
  dataSourceShortNameA: string;
  dataSourceShortNameB: string;
  startedAt: string;
  durationInMilliseconds: number;
  algorithmVersion: number;
  configurationHash: string;
  entityCountA: number;
  entityCountB: number;
  notInAnyTypeGroupCountA: number;
  notInAnyTypeGroupCountB: number;
  untypedEntityCountA: number;
  untypedEntityCountB: number;
  alreadyMatchedEntityCountA: number;
  alreadyMatchedEntityCountB: number;
  identicalIriCount: number;
  possiblePairCount: number;
  comparedPairCount: number;
  excludedRejectedCount: number;
  excludedInvariantCount: number;
  belowThresholdCount: number;
  insufficientEvidenceCount: number;
  proposalCount: number;
  proposalCountByTypeGroupId: Record<string, number>;
}

export interface DataSourceSummary {
  shortName: string;
  displayName: string;
  dataSourceKind: DataSourceKind;
  entityCount: number;
}

/** Where a matching configuration comes from: the project file, the bundled default, or a parsed file (not saved). */
export type ConfigurationOrigin = 'PROJECT' | 'DEFAULT' | 'IMPORT';

export type StaleReason = 'neverRun' | 'dataChanged' | 'configurationChanged' | 'decisionsRevoked';

export interface SourcePairOverview {
  sourcePairKey: string;
  dataSourceShortNameA: string;
  dataSourceShortNameB: string;
  /** The links of the pair by status (every status present). */
  linkCountByStatus: Record<MatchStatus, number>;
  /** PROPOSED links still to review (not superseded). */
  toReviewLinkCount: number;
  /** PROPOSED links superseded by a confirmed link of one of their entities. */
  supersededLinkCount: number;
  /** Links one of whose entities no longer exists in its data source. */
  orphanedLinkCount: number;
  lastRun: MatchingRunSummary | null;
  isStale: boolean;
  staleReasons: StaleReason[];
}

export interface Conflict {
  kind: ConflictKind;
  nodes: EntityNode[];
  linkIds: string[];
  message: string;
}

export interface MatchingOverview {
  dataSources: DataSourceSummary[];
  sourcePairs: SourcePairOverview[];
  conflicts: Conflict[];
  configurationOrigin: ConfigurationOrigin | null;
  configurationHash: string | null;
  configurationError: string | null;
  matchingFileWarning: string | null;
}

export interface LinkChangeResult {
  links: MatchLink[];
  inferredAdded: MatchLink[];
  inferredRemoved: MatchLink[];
  warnings: string[];
  wasApplied: boolean;
}

export interface PropertyValues {
  predicateIri: string;
  curie: string;
  values: string[];
}

export interface EntitySide {
  node: EntityNode;
  propertyValues: PropertyValues[];
}

export interface PairComparison {
  entityA: EntitySide;
  entityB: EntitySide;
  typeGroupId: string | null;
  typeGroupLabel: string | null;
  score: number | null;
  comparedWeight: number | null;
  isProposable: boolean;
  outcome: PairComparisonOutcome | null;
  evidence: ConceptEvidence[];
  predicateIrisOfAAndBByConcept: Record<string, string[][]>;
  existingLink: MatchLink | null;
  blockingReasons: string[];
}

export interface MatchableEntity {
  node: EntityNode;
  typeCuries: string[];
  matchedWith: EntityNode[];
}

export interface MatchCluster {
  id: string;
  nodes: EntityNode[];
  links: MatchLink[];
  hasConflict: boolean;
}

// =========================
//  Configuration (settings page)
// =========================

export type ComparatorName = 'auto' | 'string' | 'name' | 'text' | 'exact' | 'date' | 'number' | 'linkedEntity';

export interface MatchingConcept {
  predicates: string[];
  comparator: ComparatorName;
  weight: number;
  blocking: boolean;
  options: Record<string, number | boolean>;
}

export interface TypeGroup {
  id: string;
  label: string;
  note?: string | null;
  equivalentTypes: string[];
  threshold?: number | null;
  minimumComparedWeight?: number | null;
  requiredConcepts: string[];
  concepts: Record<string, MatchingConcept>;
}

export interface MatchingDefaults {
  threshold: number;
  minimumComparedWeight: number;
  maxProposalsPerEntity: number;
  compareUntypedEntities: boolean;
  includeSubclasses: boolean;
  blockingMinimumPairs: number;
}

export interface MatchingConfiguration {
  formatVersion: number;
  prefixes: Record<string, string>;
  defaults: MatchingDefaults;
  typeGroups: TypeGroup[];
}

export interface ValidationIssue {
  path: string;
  code: string;
  message: string;
}

export interface ValidationReport {
  errors: ValidationIssue[];
  warnings: ValidationIssue[];
}

export interface MatchingConfigurationEnvelope {
  configuration: MatchingConfiguration;
  origin: ConfigurationOrigin;
  configurationHash: string;
  validation: ValidationReport;
}

export interface TypeCandidate {
  iri: string;
  curie: string;
  label: string | null;
  ontologyNamespace: string | null;
  isDefined: boolean;
  usageCountByDataSourceShortName: Record<string, number>;
}

export interface PredicateCandidate {
  iri: string;
  curie: string;
  label: string | null;
  isDefined: boolean;
  /** The most frequent kind of value: "iri", "literal:<datatype curie>", or "unknown". */
  mostFrequentValueKind: string;
  usageCountByDataSourceShortName: Record<string, number>;
  sampleValues: string[];
  averageLength: number | null;
  suggestedComparator: ComparatorName;
}

export interface ConceptCoverage {
  entityWithValueCount: number;
  percentageOfEntities: number;
}

export interface SourceCoverage {
  dataSourceShortName: string;
  entityCount: number;
  coverageByConceptName: Partial<Record<string, ConceptCoverage>>;
}

export interface TypeGroupCoverage {
  coverageOfDataSources: SourceCoverage[];
}

export interface PreviewSample {
  entityA: EntityNode;
  entityB: EntityNode;
  score: number;
  typeGroupLabel: string | null;
  status: MatchStatus | null;
}

export interface ProposalDiff {
  addedCount: number; removedCount: number; unchangedCount: number;
  samplesAdded: PreviewSample[]; samplesRemoved: PreviewSample[];
}

export interface DecisionAgreement {
  confirmedAboveThresholdCount: number; confirmedBelowThresholdCount: number;
  rejectedAboveThresholdCount: number; rejectedBelowThresholdCount: number;
  samples: PreviewSample[];
}

export interface MatchingPreview {
  summary: MatchingRunSummary;
  proposalDiff: ProposalDiff;
  decisionAgreement: DecisionAgreement;
  scoreHistogram: number[];
  validation: ValidationReport;
}
