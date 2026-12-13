import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  EntityNodeReference, LinkAction, LinkChangeResult, MatchableEntity, MatchCluster, MatchingOverview, MatchingRunSummary,
  MatchLinkPage, MatchLinkQuery, PairComparison
} from '../models/matching.model';

/** The /matching endpoints: runs, review of the links, manual links, comparison, clusters. */
@Injectable({
  providedIn: 'root'
})
export class MatchingHttpService {

  private readonly matchingApiUrl = 'http://localhost:8080/matching';

  constructor(private httpClient: HttpClient) {}

  getMatchingOverview(): Observable<MatchingOverview> {
    return this.httpClient.get<MatchingOverview>(`${this.matchingApiUrl}/overview`);
  }

  /** POST /matching/runs: a matching run of one source pair. */
  runMatchingOfSourcePair(dataSourceShortNameA: string, dataSourceShortNameB: string): Observable<MatchingRunSummary[]> {
    return this.httpClient.post<MatchingRunSummary[]>(`${this.matchingApiUrl}/runs`,
      { dataSourceShortNameA: dataSourceShortNameA, dataSourceShortNameB: dataSourceShortNameB });
  }

  /** POST /matching/runs: a matching run of every source pair. */
  runMatchingOfAllSourcePairs(): Observable<MatchingRunSummary[]> {
    return this.httpClient.post<MatchingRunSummary[]>(`${this.matchingApiUrl}/runs`, { allSourcePairs: true });
  }

  getLinks(matchLinkQuery: MatchLinkQuery): Observable<MatchLinkPage> {
    let linkQueryParameters = new HttpParams()
      .set('dataSourceShortNameA', matchLinkQuery.dataSourceShortNameA)
      .set('dataSourceShortNameB', matchLinkQuery.dataSourceShortNameB)
      .set('includeSuperseded', String(!!matchLinkQuery.includeSuperseded))
      .set('includeOrphaned', String(matchLinkQuery.includeOrphaned ?? true))
      .set('offset', String(matchLinkQuery.offset ?? 0))
      .set('limit', String(matchLinkQuery.limit ?? 200));
    (matchLinkQuery.status ?? []).forEach(matchStatus => linkQueryParameters = linkQueryParameters.append('status', matchStatus));
    if (matchLinkQuery.typeGroupId) linkQueryParameters = linkQueryParameters.set('typeGroupId', matchLinkQuery.typeGroupId);
    if (matchLinkQuery.minimumScore != null) linkQueryParameters = linkQueryParameters.set('minimumScore', String(matchLinkQuery.minimumScore));
    if (matchLinkQuery.searchText) linkQueryParameters = linkQueryParameters.set('searchText', matchLinkQuery.searchText);
    return this.httpClient.get<MatchLinkPage>(`${this.matchingApiUrl}/links`, { params: linkQueryParameters });
  }

  applyLinkAction(linkId: string, linkAction: LinkAction, isDryRun: boolean, note?: string | null): Observable<LinkChangeResult> {
    return this.httpClient.post<LinkChangeResult>(`${this.matchingApiUrl}/links/${encodeURIComponent(linkId)}/actions`,
      { action: linkAction, note: note ?? null }, { params: { dryRun: String(isDryRun) } });
  }

  applyLinkActionToLinks(linkIds: string[], linkAction: LinkAction, isDryRun: boolean): Observable<LinkChangeResult> {
    return this.httpClient.post<LinkChangeResult>(`${this.matchingApiUrl}/links/actions`, { linkIds: linkIds, action: linkAction },
      { params: { dryRun: String(isDryRun) } });
  }

  updateLinkNote(linkId: string, note: string | null): Observable<LinkChangeResult> {
    return this.httpClient.put<LinkChangeResult>(`${this.matchingApiUrl}/links/${encodeURIComponent(linkId)}/note`, { note });
  }

  createManualLink(entityA: EntityNodeReference, entityB: EntityNodeReference,
                   isDryRun: boolean, note?: string | null): Observable<LinkChangeResult> {
    return this.httpClient.post<LinkChangeResult>(`${this.matchingApiUrl}/links`, { entityA: entityA, entityB: entityB, note: note ?? null },
      { params: { dryRun: String(isDryRun) } });
  }

  /** DELETE /matching/links/orphaned: of one source pair, or of one data source, or every one when both are null. */
  deleteOrphanedLinks(sourcePairKey: string | null, dataSourceShortName: string | null, isDryRun: boolean): Observable<LinkChangeResult> {
    let orphanedLinkQueryParameters = new HttpParams().set('dryRun', String(isDryRun));
    if (sourcePairKey) orphanedLinkQueryParameters = orphanedLinkQueryParameters.set('sourcePairKey', sourcePairKey);
    if (dataSourceShortName) orphanedLinkQueryParameters = orphanedLinkQueryParameters.set('dataSourceShortName', dataSourceShortName);
    return this.httpClient.delete<LinkChangeResult>(`${this.matchingApiUrl}/links/orphaned`, { params: orphanedLinkQueryParameters });
  }

  comparePair(dataSourceShortNameA: string, iriA: string, dataSourceShortNameB: string, iriB: string): Observable<PairComparison> {
    return this.httpClient.get<PairComparison>(`${this.matchingApiUrl}/compare`, { params: { dataSourceShortNameA, iriA, dataSourceShortNameB, iriB } });
  }

  searchMatchableEntities(dataSourceShortName: string, searchText: string, typeGroupId: string | null,
                          unmatchedWithDataSourceShortName: string | null, limit = 50): Observable<MatchableEntity[]> {
    let matchableEntityQueryParameters = new HttpParams().set('dataSourceShortName', dataSourceShortName).set('limit', String(limit));
    if (searchText) matchableEntityQueryParameters = matchableEntityQueryParameters.set('searchText', searchText);
    if (typeGroupId) matchableEntityQueryParameters = matchableEntityQueryParameters.set('typeGroupId', typeGroupId);
    if (unmatchedWithDataSourceShortName) matchableEntityQueryParameters = matchableEntityQueryParameters.set('unmatchedWithDataSourceShortName', unmatchedWithDataSourceShortName);
    return this.httpClient.get<MatchableEntity[]>(`${this.matchingApiUrl}/matchable-entities`, { params: matchableEntityQueryParameters });
  }

  getClusters(minimumClusterSize = 3): Observable<MatchCluster[]> {
    return this.httpClient.get<MatchCluster[]>(`${this.matchingApiUrl}/clusters`, { params: { minimumClusterSize: String(minimumClusterSize) } });
  }
}
