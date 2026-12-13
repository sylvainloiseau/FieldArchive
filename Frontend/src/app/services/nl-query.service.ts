import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable } from 'rxjs';
import { AgentStatus, QuestionClarification, QuestionHistoryEntry, QuestionProposal, SparqlHandOff } from '../models/question.model';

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

  constructor(private httpClient: HttpClient) {}

  getAgentStatuses(): Observable<AgentStatus[]> {
    return this.httpClient.get<AgentStatus[]>(`${this.nlQueryApiUrl}/agents`);
  }

  translateQuestion(translationRequestId: string, agentId: string, question: string,
                    clarifications: QuestionClarification[]): Observable<QuestionProposal> {
    return this.httpClient.post<QuestionProposal>(`${this.nlQueryApiUrl}/translations`,
      { translationRequestId, agentId, question, clarifications });
  }

  cancelTranslation(translationRequestId: string): Observable<void> {
    return this.httpClient.post<void>(`${this.nlQueryApiUrl}/translations/${encodeURIComponent(translationRequestId)}/cancel`, {});
  }

  saveApiKey(agentId: string, apiKey: string): Observable<void> {
    return this.httpClient.put<void>(`${this.nlQueryApiUrl}/api-keys`, { agentId, apiKey });
  }

  deleteSavedApiKey(agentId: string): Observable<void> {
    return this.httpClient.delete<void>(`${this.nlQueryApiUrl}/api-keys/${agentId}`);
  }

  getQuestionHistory(): Observable<QuestionHistoryEntry[]> {
    return this.httpClient.get<QuestionHistoryEntry[]>(`${this.nlQueryApiUrl}/history`);
  }

  deleteQuestionHistoryEntry(historyEntryId: string): Observable<void> {
    return this.httpClient.delete<void>(`${this.nlQueryApiUrl}/history/${encodeURIComponent(historyEntryId)}`);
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
