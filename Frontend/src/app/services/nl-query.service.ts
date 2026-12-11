import { DataSourceKind } from '../models/entity.model';
import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable } from 'rxjs';

/** An answer the user gave to a CLARIFY round (which entity, or which encoding). */
export interface QuestionClarification {
  kind: 'ENTITY' | 'ENCODING';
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
  label: string;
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
  proposalKind: 'SELECT' | 'UPDATE' | 'CLARIFY' | 'UNSUPPORTED';
  sparql: string | null;
  explanation: string;
  targetEntityIri: string | null;
  createdEntityIris: string[];
  clarificationKind: 'ENTITY' | 'ENCODING' | null;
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
  apiKeySource: 'ENVIRONMENT' | 'SETTINGS' | null;
  unavailabilityReason: string | null;
}

export interface QuestionHistoryEntry {
  id: string;
  lastUsedAt: string;
  question: string;
  clarifications: QuestionClarification[];
  /** SELECT | UPDATE: the operation run. */
  sparqlOperation: 'SELECT' | 'UPDATE';
  executedSparql: string;
  wasEditedBeforeRun: boolean;
  agentId: string;
  model: string;
  useCount: number;
}

/** A proposal handed from the question dialog to the SPARQL page. */
export interface SparqlHandOff {
  sparql: string;
  operationKind: 'SELECT' | 'UPDATE';
  /** Run at once (SELECT), or only shown (Open in SPARQL editor). */
  runAtOnce: boolean;
  questionContext: QuestionContext;
}

const LAST_USED_AGENT_ID_STORAGE_KEY = 'fieldarchive.nlQuery.lastUsedAgentId';
/** The key of earlier versions, read once and moved to the new one. */
const EARLIER_LAST_USED_AGENT_ID_STORAGE_KEY = 'fieldarchive.nlquery.provider';

@Injectable({
  providedIn: 'root'
})
export class NlQueryService {

  private readonly nlQueryApiUrl = 'http://localhost:8080/nl-query';

  /**
   * A subject rather than a plain field: navigating to /sparql while already on /sparql does
   * not re-create the page, so it must be able to receive a new hand-off at any time.
   * The consumer sets it back to null after reading it.
   */
  readonly sparqlHandOffToSparqlPage$ = new BehaviorSubject<SparqlHandOff | null>(null);

  constructor(private http: HttpClient) {}

  getAgentStatuses(): Observable<AgentStatus[]> {
    return this.http.get<AgentStatus[]>(`${this.nlQueryApiUrl}/agents`);
  }

  translateQuestion(translationRequestId: string, agentId: string, question: string,
                    clarifications: QuestionClarification[]): Observable<QuestionProposal> {
    return this.http.post<QuestionProposal>(`${this.nlQueryApiUrl}/translations`,
      { translationRequestId, agentId, question, clarifications });
  }

  cancelTranslation(translationRequestId: string): Observable<void> {
    return this.http.post<void>(`${this.nlQueryApiUrl}/translations/${encodeURIComponent(translationRequestId)}/cancel`, {});
  }

  saveApiKey(agentId: string, apiKey: string): Observable<void> {
    return this.http.put<void>(`${this.nlQueryApiUrl}/api-keys`, { agentId, apiKey });
  }

  deleteSavedApiKey(agentId: string): Observable<void> {
    return this.http.delete<void>(`${this.nlQueryApiUrl}/api-keys/${agentId}`);
  }

  getQuestionHistory(): Observable<QuestionHistoryEntry[]> {
    return this.http.get<QuestionHistoryEntry[]>(`${this.nlQueryApiUrl}/history`);
  }

  deleteQuestionHistoryEntry(historyEntryId: string): Observable<void> {
    return this.http.delete<void>(`${this.nlQueryApiUrl}/history/${encodeURIComponent(historyEntryId)}`);
  }

  /** The last agent used, remembered in this browser only (the key of earlier versions is moved once). */
  lastUsedAgentId(): string | null {
    try {
      const lastUsedAgentId = localStorage.getItem(LAST_USED_AGENT_ID_STORAGE_KEY);
      if (lastUsedAgentId !== null) return lastUsedAgentId;
      const agentIdUnderEarlierKey = localStorage.getItem(EARLIER_LAST_USED_AGENT_ID_STORAGE_KEY);
      if (agentIdUnderEarlierKey !== null) {
        localStorage.setItem(LAST_USED_AGENT_ID_STORAGE_KEY, agentIdUnderEarlierKey);
        localStorage.removeItem(EARLIER_LAST_USED_AGENT_ID_STORAGE_KEY);
      }
      return agentIdUnderEarlierKey;
    } catch {
      return null;
    }
  }

  rememberLastUsedAgentId(agentId: string): void {
    try {
      localStorage.setItem(LAST_USED_AGENT_ID_STORAGE_KEY, agentId);
    } catch {
      // private window or storage blocked: not remembering is fine
    }
  }
}
