import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { EntitySummary } from '../models/entity-summary.model';
import {
  CreateEntityRequest, CreateRelationRequest, DirectLinkToRelationRequest, Entity, RelationToDirectLinksResult, ReplaceInternalPartOfEntityRequest
} from '../models/entity.model';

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

  /** POST /entities/relations: creates a relation entity (its type and the entities it links); answers it. */
  createRelation(createRelationRequest: CreateRelationRequest): Observable<Entity> {
    return this.httpClient.post<Entity>(`${this.entitiesApiUrl}/relations`, createRelationRequest);
  }

  /** POST /entities/relations/from-direct-link: replaces an internal direct link by a relation entity; answers the relation. */
  turnDirectLinkIntoRelation(directLinkToRelationRequest: DirectLinkToRelationRequest): Observable<Entity> {
    return this.httpClient.post<Entity>(`${this.entitiesApiUrl}/relations/from-direct-link`, directLinkToRelationRequest);
  }

  /**
   * POST /entities/relations/to-direct-links: replaces a relation entity by direct links of its class's equivalent
   * property (`fromEntityIri` is the subject of its pairs in a connecting relation). With `isDryRun`, writes nothing.
   */
  turnRelationIntoDirectLinks(relationIri: string, fromEntityIri: string, isDryRun: boolean): Observable<RelationToDirectLinksResult> {
    const relationQueryParameters = new HttpParams().set('iri', relationIri).set('fromEntityIri', fromEntityIri).set('dryRun', String(isDryRun));
    return this.httpClient.post<RelationToDirectLinksResult>(`${this.entitiesApiUrl}/relations/to-direct-links`, null, { params: relationQueryParameters });
  }
}
