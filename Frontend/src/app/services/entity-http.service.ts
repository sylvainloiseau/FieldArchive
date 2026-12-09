import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { EntitySummary } from '../models/entity-summary.model';

/** The entities of the open project: their summaries, one entity, and the writes in the internal data source. */
@Injectable({
  providedIn: 'root'
})
export class EntityHttpService {

  private readonly entitiesApiUrl = 'http://localhost:8080/entities';

  constructor(private http: HttpClient) {}

  /** GET /entities?typeIri=…: the entity summaries of one or several types. */
  getEntitySummariesOfTypes(typeIriOrIris: string | string[], includeSubtypes = false): Observable<EntitySummary[]> {
    const typeIris = Array.isArray(typeIriOrIris) ? typeIriOrIris : [typeIriOrIris];
    let params = new HttpParams();
    for (const typeIri of typeIris) {
      params = params.append('typeIri', typeIri);
    }
    if (includeSubtypes) params = params.set('includeSubtypes', 'true');
    return this.http.get<EntitySummary[]>(this.entitiesApiUrl, { params });
  }

  /** GET /entities without type: the summaries of the untyped entities (no rdf:type). */
  getUntypedEntitySummaries(): Observable<EntitySummary[]> {
    return this.http.get<EntitySummary[]>(this.entitiesApiUrl);
  }

  /** GET /entities/by-iri: one entity, its statements of every data source merged. */
  getEntity(entityIri: string): Observable<any> {
    const params = new HttpParams().set('iri', entityIri);
    return this.http.get<any>(`${this.entitiesApiUrl}/by-iri`, { params });
  }

  /** POST /entities: creates an entity in the internal data source. */
  createEntityInInternalSource(newEntityPayload: any): Observable<any> {
    return this.http.post<any>(this.entitiesApiUrl, newEntityPayload);
  }

  /** DELETE /entities/by-iri: deletes the statements of an entity in the internal data source. */
  deleteEntityFromInternalSource(entityIri: string): Observable<void> {
    const params = new HttpParams().set('iri', entityIri);
    return this.http.delete<void>(`${this.entitiesApiUrl}/by-iri`, { params });
  }

  /** PUT /entities/by-iri: replaces the internal part of an entity (its internal properties and types). */
  replaceInternalPartOfEntity(entityIri: string, entityPayload: any): Observable<any> {
    const params = new HttpParams().set('iri', entityIri);
    return this.http.put<any>(`${this.entitiesApiUrl}/by-iri`, entityPayload, { params });
  }
}
