import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, Subject } from 'rxjs';
import { QuestionContext } from '../models/question.model';
import { DemoQuery, PrefixDeclaration, SparqlRunRequest, SparqlSelectResult } from '../models/sparql.model';

/** SPARQL runs against the open project, the demo queries and the prefix declarations. */
@Injectable({
  providedIn: 'root'
})
export class SparqlHttpService {

  private readonly sparqlApiUrl = 'http://localhost:8080/sparql';

  /** Emitted after a SPARQL update was applied (SPARQL page or question dialog): the entities may have changed. */
  readonly sparqlUpdateApplied$ = new Subject<void>();

  constructor(private httpClient: HttpClient) {}

  /**
   * `questionContext` is set only for SPARQL that comes from a question in natural language: the run is then recorded in the history.
   * `savedQueryName`: the run counts for the saved query of that name, if any.
   */
  runSparqlSelect(sparqlQuery: string, questionContext?: QuestionContext | null, savedQueryName?: string | null): Observable<SparqlSelectResult> {
    return this.httpClient.post<SparqlSelectResult>(`${this.sparqlApiUrl}/select`, this.sparqlRunRequestOf(sparqlQuery, questionContext, savedQueryName));
  }

  runSparqlUpdate(sparqlUpdate: string, questionContext?: QuestionContext | null, savedQueryName?: string | null): Observable<void> {
    return this.httpClient.post<void>(`${this.sparqlApiUrl}/update`, this.sparqlRunRequestOf(sparqlUpdate, questionContext, savedQueryName));
  }

  /** GET /sparql/demo-queries */
  getDemoQueries(): Observable<DemoQuery[]> {
    return this.httpClient.get<DemoQuery[]>(`${this.sparqlApiUrl}/demo-queries`);
  }

  /** GET /sparql/prefix-declarations */
  getPrefixDeclarations(): Observable<PrefixDeclaration[]> {
    return this.httpClient.get<PrefixDeclaration[]>(`${this.sparqlApiUrl}/prefix-declarations`);
  }

  private sparqlRunRequestOf(sparql: string, questionContext?: QuestionContext | null, savedQueryName?: string | null): SparqlRunRequest {
    const sparqlRunRequest: SparqlRunRequest = { sparql };
    if (questionContext) sparqlRunRequest.questionContext = questionContext;
    if (savedQueryName && savedQueryName.trim()) sparqlRunRequest.savedQueryName = savedQueryName.trim();
    return sparqlRunRequest;
  }
}
