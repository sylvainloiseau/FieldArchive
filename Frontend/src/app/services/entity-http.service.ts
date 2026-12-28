import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { EntitySummary } from '../models/entity-summary.model';
import { CandidateEntity } from '../models/question.model';
import {
  CreateEntityRequest, CreateRelationRequest, DirectLinkToRelationRequest, Entity, EntityProperty, IncomingStatementPage, IncomingStatements, RelationToDirectLinksResult,
  ReplaceInternalPartOfEntityRequest
} from '../models/entity.model';

/** The entities of the open project: their summaries, one entity, and the writes in the internal data source. */
@Injectable({
  providedIn: 'root'
})
export class EntityHttpService {

  private readonly entitiesApiUrl = 'http://localhost:8080/entities';

  constructor(private httpClient: HttpClient) {}

  /**
   * GET /entities/search: the entities whose name matches the text, best first; with one or several typeIri, of one of
   * those types or of a subtype.
   */
  searchEntitiesByName(searchText: string, typeIriOrIris?: string | string[] | null, limit = 20): Observable<CandidateEntity[]> {
    let searchQueryParameters = new HttpParams().set('searchText', searchText).set('limit', String(limit));
    const typeIris = typeIriOrIris == null ? [] : Array.isArray(typeIriOrIris) ? typeIriOrIris : [typeIriOrIris];
    for (const typeIri of typeIris) {
      if (typeIri) searchQueryParameters = searchQueryParameters.append('typeIri', typeIri);
    }
    return this.httpClient.get<CandidateEntity[]>(`${this.entitiesApiUrl}/search`, { params: searchQueryParameters });
  }

  /** GET /entities?typeIri=…: the entity summaries of one or several types; with a limit, at most that many. */
  getEntitySummariesOfTypes(typeIriOrIris: string | string[], includeSubtypes = false, limit: number | null = null): Observable<EntitySummary[]> {
    const typeIris = Array.isArray(typeIriOrIris) ? typeIriOrIris : [typeIriOrIris];
    let entityQueryParameters = new HttpParams();
    for (const typeIri of typeIris) {
      entityQueryParameters = entityQueryParameters.append('typeIri', typeIri);
    }
    if (includeSubtypes) entityQueryParameters = entityQueryParameters.set('includeSubtypes', 'true');
    if (limit != null) entityQueryParameters = entityQueryParameters.set('limit', String(limit));
    return this.httpClient.get<EntitySummary[]>(this.entitiesApiUrl, { params: entityQueryParameters });
  }

  /** GET /entities/of-any-type: at most `limit` entities of the data sources, whatever their type. */
  getEntitySummariesOfAnyType(limit: number): Observable<EntitySummary[]> {
    return this.httpClient.get<EntitySummary[]>(`${this.entitiesApiUrl}/of-any-type`, { params: new HttpParams().set('limit', String(limit)) });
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

  /** GET /entities/by-iri/property-values: one page of the values of a property that GET /entities/by-iri only gives in part. */
  getPropertyValuePage(entityIri: string, predicateIri: string, offset: number, limit: number): Observable<EntityProperty> {
    const propertyValueQueryParameters = new HttpParams().set('iri', entityIri).set('predicateIri', predicateIri).set('offset', offset).set('limit', limit);
    return this.httpClient.get<EntityProperty>(`${this.entitiesApiUrl}/by-iri/property-values`, { params: propertyValueQueryParameters });
  }

  /**
   * GET /entities/by-iri/incoming-statements: the triples of the data sources whose object is the entity, grouped by
   * predicate, the first statements of each; with `page`, one page of one predicate.
   */
  getIncomingStatementsOfEntity(entityIri: string, page?: IncomingStatementPage): Observable<IncomingStatements> {
    let incomingStatementQueryParameters = new HttpParams().set('iri', entityIri);
    if (page) {
      incomingStatementQueryParameters = incomingStatementQueryParameters
        .set('predicateIri', page.predicateIri).set('offset', page.offset).set('limit', page.limit);
    }
    return this.httpClient.get<IncomingStatements>(`${this.entitiesApiUrl}/by-iri/incoming-statements`, { params: incomingStatementQueryParameters });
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
