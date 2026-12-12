import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable, Subject } from 'rxjs';
import { QuestionContext } from '../models/question.model';

/** Raw SPARQL runs against the open project. */
@Injectable({
  providedIn: 'root'
})
export class SparqlHttpService {

  private readonly sparqlApiUrl = 'http://localhost:8080/sparql';

  constructor(private http: HttpClient) {}

  /** `questionContext` is set only for SPARQL that comes from a question in natural language: the run is then recorded in the history. */
  runSparqlSelect(sparqlQuery: string, questionContext?: QuestionContext | null): Observable<any[]> {
    console.log("QUERY : ", { sparqlQuery });
    return this.http.post<any[]>(`${this.sparqlApiUrl}/select`,
      questionContext ? { sparql: sparqlQuery, questionContext } : { sparql: sparqlQuery });
  }

  runSparqlUpdate(sparqlUpdate: string, questionContext?: QuestionContext | null): Observable<void> {
    return this.http.post<void>(`${this.sparqlApiUrl}/update`,
      questionContext ? { sparql: sparqlUpdate, questionContext } : { sparql: sparqlUpdate });
  }

  /** Emitted after a SPARQL update was applied (SPARQL page or question dialog): the entities may have changed. */
  readonly sparqlUpdateApplied$ = new Subject<void>();
}
