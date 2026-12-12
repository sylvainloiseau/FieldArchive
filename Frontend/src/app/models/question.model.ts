// Questions in natural language: the shapes of /nl-query (backend dtos Question*, AgentStatusDto…)
// and of the SPARQL hand-off.
import { DataSourceKind } from './entity.model';
import { SparqlOperation } from './sparql.model';

export type ClarificationKind = 'ENTITY' | 'ENCODING';
export type ProposalKind = 'SELECT' | 'UPDATE' | 'CLARIFY' | 'UNSUPPORTED';
/** Where an agent's API key comes from: an environment variable, or the key saved from the dialog. */
export type ApiKeySource = 'ENVIRONMENT' | 'SETTINGS';

/** An answer the user gave to a CLARIFY round (which entity, or which encoding). */
export interface QuestionClarification {
  kind: ClarificationKind;
  entityIri?: string | null;
  encodingOptionId?: string | null;
  statement: string;
}

/** The question a SPARQL run comes from, sent with the run so that it is recorded in the history. */
export interface QuestionContext {
  question: string;
  clarifications: QuestionClarification[];
  generatedSparql: string;
  targetEntityIri: string | null;
  createdEntityIris: string[];
  agentId: string;
  model: string;
}

/** An entity the agent offers when it asks which entity the question is about. */
export interface CandidateEntity {
  iri: string;
  displayName: string;
  typeIris: string[];
  dataSourceKind: DataSourceKind;
  dataSourceShortName: string | null;
}

export interface EncodingOption {
  id: string;
  label: string;
  description: string;
  basis: string;
  exampleTriple: string;
  statement: string;
}

/** The agent's proposal (or its clarification request). */
export interface QuestionProposal {
  proposalKind: ProposalKind;
  sparql: string | null;
  explanation: string;
  targetEntityIri: string | null;
  createdEntityIris: string[];
  clarificationKind: ClarificationKind | null;
  candidateEntities: CandidateEntity[];
  encodingOptions: EncodingOption[];
  lookups: string[];
  exampleQuestions: string[];
  agentId: string;
  model: string;
}

/** Whether an agent can be used now, and why not. */
export interface AgentStatus {
  agentId: string;
  label: string;
  model: string;
  isAvailable: boolean;
  isFree: boolean;
  apiKeySource: ApiKeySource | null;
  unavailabilityReason: string | null;
}

export interface QuestionHistoryEntry {
  id: string;
  lastUsedAt: string;
  question: string;
  clarifications: QuestionClarification[];
  /** SELECT | UPDATE: the operation run. */
  sparqlOperation: SparqlOperation;
  executedSparql: string;
  wasEditedBeforeRun: boolean;
  agentId: string;
  model: string;
  useCount: number;
}

/** A proposal handed from the question dialog to the SPARQL page. */
export interface SparqlHandOff {
  sparql: string;
  operationKind: SparqlOperation;
  /** Run at once (SELECT), or only shown (Open in SPARQL editor). */
  runAtOnce: boolean;
  questionContext: QuestionContext;
}
