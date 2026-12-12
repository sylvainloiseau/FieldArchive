import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { EntitySummary } from '../models/entity-summary.model';
import { CreateEntityRequest, Entity, ReplaceInternalPartOfEntityRequest } from '../models/entity.model';

/** The entities of the open project: their summaries, one entity, and the writes in the internal data source. */
@Injectable({
  providedIn: 'root'
})
export class EntityHttpService {

  private readonly entitiesApiUrl = 'http://localhost:8080/entities';

  constructor(private httpClient: HttpClient) {}

  /** GET /entities?typeIri=…: the entity summaries of one or several types. */
  getEntitySummariesOfTypes(typeIriOrIris: string | string[], includeSubtypes = false): Observable<EntitySummary[]> {
    const typeIris = Array.isArray(typeIriOrIris) ? typeIriOrIris : [typeIriOrIris];
    let entityQueryParameters = new HttpParams();
    for (const typeIri of typeIris) {
      entityQueryParameters = entityQueryParameters.append('typeIri', typeIri);
    }
    if (includeSubtypes) entityQueryParameters = entityQueryParameters.set('includeSubtypes', 'true');
    return this.httpClient.get<EntitySummary[]>(this.entitiesApiUrl, { params: entityQueryParameters });
  }

  /** GET /entities without type: the summaries of the untyped entities (no rdf:type). */
  getUntypedEntitySummaries(): Observable<EntitySummary[]> {
    return this.httpClient.get<EntitySummary[]>(this.entitiesApiUrl);
  }

  /** GET /entities/by-iri: one entity, its statements of every data source merged. */
  getEntity(entityIri: string): Observable<Entity> {
    const entityQueryParameters = new HttpParams().set('iri', entityIri);
    return this.httpClient.get<Entity>(`${this.entitiesApiUrl}/by-iri`, { params: entityQueryParameters });
  }

  /** POST /entities: creates an entity in the internal data source. */
  /** POST /entities: creates an entity in the internal data source; answers it. */
  createEntityInInternalDataSource(createEntityRequest: CreateEntityRequest): Observable<Entity> {
    return this.httpClient.post<Entity>(this.entitiesApiUrl, createEntityRequest);
  }

  /** DELETE /entities/by-iri: deletes the statements of an entity in the internal data source. */
  deleteEntityFromInternalDataSource(entityIri: string): Observable<void> {
    const entityQueryParameters = new HttpParams().set('iri', entityIri);
    return this.httpClient.delete<void>(`${this.entitiesApiUrl}/by-iri`, { params: entityQueryParameters });
  }

  /** PUT /entities/by-iri: replaces the internal part of an entity (its internal properties and types). */
  replaceInternalPartOfEntity(entityIri: string, replaceInternalPartOfEntityRequest: ReplaceInternalPartOfEntityRequest): Observable<Entity> {
    const entityQueryParameters = new HttpParams().set('iri', entityIri);
    return this.httpClient.put<Entity>(`${this.entitiesApiUrl}/by-iri`, replaceInternalPartOfEntityRequest, { params: entityQueryParameters });
  }
}
