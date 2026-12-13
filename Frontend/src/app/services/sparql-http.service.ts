import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, Subject } from 'rxjs';
import { QuestionContext } from '../models/question.model';
import { SparqlRunRequest, SparqlSelectResultRow } from '../models/sparql.model';

/** Raw SPARQL runs against the open project. */
@Injectable({
  providedIn: 'root'
})
export class SparqlHttpService {

  private readonly sparqlApiUrl = 'http://localhost:8080/sparql';

  /** Emitted after a SPARQL update was applied (SPARQL page or question dialog): the entities may have changed. */
  readonly sparqlUpdateApplied$ = new Subject<void>();

  constructor(private httpClient: HttpClient) {}

  /** `questionContext` is set only for SPARQL that comes from a question in natural language: the run is then recorded in the history. */
  runSparqlSelect(sparqlQuery: string, questionContext?: QuestionContext | null): Observable<SparqlSelectResultRow[]> {
    console.log("QUERY : ", { sparqlQuery });
    const sparqlRunRequest: SparqlRunRequest = questionContext ? { sparql: sparqlQuery, questionContext } : { sparql: sparqlQuery };
    return this.httpClient.post<SparqlSelectResultRow[]>(`${this.sparqlApiUrl}/select`, sparqlRunRequest);
  }

  runSparqlUpdate(sparqlUpdate: string, questionContext?: QuestionContext | null): Observable<void> {
    const sparqlRunRequest: SparqlRunRequest = questionContext ? { sparql: sparqlUpdate, questionContext } : { sparql: sparqlUpdate };
    return this.httpClient.post<void>(`${this.sparqlApiUrl}/update`, sparqlRunRequest);
  }
}
