import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';

/** The ontology catalog of the open project. */
@Injectable({
  providedIn: 'root'
})
export class OntologyHttpService {

  private readonly ontologiesApiUrl = 'http://localhost:8080/ontologies';

  constructor(private httpClient: HttpClient) {}

  /** GET /ontologies/catalog: the ontology catalog, keyed by namespace. */
  getOntologyCatalog(): Observable<any> {
    return this.httpClient.get<any>(`${this.ontologiesApiUrl}/catalog`);
  }
}
