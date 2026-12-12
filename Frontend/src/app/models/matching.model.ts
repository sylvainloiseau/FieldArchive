import { DataSourceKind } from './entity.model';
/**
 * Data matching: links between IRIs of different data sources that denote the same entity.
 * Mirrors the backend DTOs of /matching (dtos/matching/*).
 */

export type MatchStatus = 'PROPOSED' | 'ACCEPTED' | 'REJECTED' | 'MANUAL' | 'INFERRED';
export type LinkOrigin = 'ALGORITHM' | 'USER' | 'INFERENCE';
export type LinkAction = 'ACCEPT' | 'REJECT' | 'UNDO';

export interface EntityNode {
  dataSourceShortName: string;
  iri: string;
  label?: string | null;
  typeIris?: string[];
}

export interface ConceptEvidence {
  conceptName: string;
  comparator: string;
  weight: number;
  score: number;
  valueA: string;
  valueB: string;
}

export interface InferenceStep {
  kind: 'LINK' | 'IDENTICAL';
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
  kind: DataSourceKind;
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
  kind: 'SAME_SOURCE_IN_CLUSTER' | 'REJECTED_INSIDE_CLUSTER';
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
  outcome: 'PROPOSABLE' | 'INSUFFICIENT_EVIDENCE' | 'BELOW_THRESHOLD' | 'NO_SHARED_GROUP' | null;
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
  kind: string;
  usageCountByDataSourceShortName: Record<string, number>;
  sampleValues: string[];
  averageLength: number | null;
  suggestedComparator: ComparatorName;
}

export interface SourceCoverage {
  dataSourceShortName: string;
  entityCount: number;
  coverageByConceptName: Partial<Record<string, { entityWithValueCount: number; percentageOfEntities: number }>>;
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

export interface MatchingPreview {
  summary: MatchingRunSummary;
  proposalDiff: {
    addedCount: number; removedCount: number; unchangedCount: number;
    samplesAdded: PreviewSample[]; samplesRemoved: PreviewSample[];
  };
  decisionAgreement: {
    confirmedAboveThresholdCount: number; confirmedBelowThresholdCount: number;
    rejectedAboveThresholdCount: number; rejectedBelowThresholdCount: number;
    samples: PreviewSample[];
  };
  scoreHistogram: number[];
  validation: ValidationReport;
}

/** One line of explanation per comparator, for the settings page. */
export const COMPARATOR_HELP: Record<ComparatorName, string> = {
  auto: 'Chosen from each value: dates, numbers, linked entities, else text.',
  string: 'Text similarity (accents, case and punctuation ignored).',
  name: 'Like text, but word order is ignored: "Dupont, Jean" = "Jean Dupont".',
  text: 'Shared words, for long descriptions.',
  exact: 'Equal or not (identifiers, e-mails, gender…).',
  date: 'Same day = 100 %, overlapping dates (e.g. a year and a day in it) = 85 %, else 0.',
  number: 'Equal within a tolerance.',
  linkedEntity: 'Same linked entity, or similar names of the linked entities.'
};

export const STALE_REASON_LABELS: Record<StaleReason, string> = {
  neverRun: 'never run',
  dataChanged: 'a source changed since the last run',
  configurationChanged: 'the settings changed since the last run',
  decisionsRevoked: 'links were undone since the last run'
};

export function nodeName(n: EntityNode | null | undefined): string {
  if (!n) return '';
  return n.label || n.iri;
}

/** Well-known prefixes, usable in CURIEs even when the configuration does not declare them (as in the backend). */
export const IMPLICIT_PREFIXES: Record<string, string> = {
  rdf: 'http://www.w3.org/1999/02/22-rdf-syntax-ns#',
  rdfs: 'http://www.w3.org/2000/01/rdf-schema#',
  owl: 'http://www.w3.org/2002/07/owl#',
  xsd: 'http://www.w3.org/2001/XMLSchema#',
  dcterms: 'http://purl.org/dc/terms/',
  skos: 'http://www.w3.org/2004/02/skos/core#',
  foaf: 'http://xmlns.com/foaf/0.1/',
  rico: 'https://www.ica.org/standards/RiC/ontology#'
};

export function isAbsoluteIri(s: string): boolean {
  return s.includes('://') || s.startsWith('urn:');
}

export function expandCurie(s: string, prefixes: Record<string, string>): string {
  const v = s.trim();
  if (isAbsoluteIri(v)) return v;
  const i = v.indexOf(':');
  if (i <= 0) return v;
  const ns = prefixes[v.substring(0, i)] ?? IMPLICIT_PREFIXES[v.substring(0, i)];
  return ns ? ns + v.substring(i + 1) : v;
}

export function compactIri(iri: string, prefixes: Record<string, string>): string {
  let best: [string, string] | null = null;
  for (const [p, ns] of Object.entries({ ...IMPLICIT_PREFIXES, ...prefixes })) {
    if (ns && iri.startsWith(ns) && (!best || ns.length > best[1].length)) {
      const local = iri.substring(ns.length);
      if (local && !local.includes('/') && !local.includes('#')) best = [p, ns];
    }
  }
  return best ? `${best[0]}:${iri.substring(best[1].length)}` : iri;
}
