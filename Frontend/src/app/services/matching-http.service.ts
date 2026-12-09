import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  LinkAction, LinkChangeResult, MatchableEntity, MatchCluster, MatchingOverview, MatchingRunSummary,
  MatchLinkPage, MatchStatus, PairComparison
} from '../models/matching.model';

export interface LinkQuery {
  dataSourceShortNameA: string;
  dataSourceShortNameB: string;
  status?: MatchStatus[];
  typeGroupId?: string | null;
  minimumScore?: number | null;
  searchText?: string | null;
  includeSuperseded?: boolean;
  includeOrphaned?: boolean;
  offset?: number;
  limit?: number;
}

/** The /matching endpoints: runs, review of the links, manual links, comparison, clusters. */
@Injectable({
  providedIn: 'root'
})
export class MatchingHttpService {

  private readonly matchingApiUrl = 'http://localhost:8080/matching';

  constructor(private http: HttpClient) {}

  overview(): Observable<MatchingOverview> {
    return this.http.get<MatchingOverview>(`${this.matchingApiUrl}/overview`);
  }

  run(dataSourceShortNameA: string, dataSourceShortNameB: string): Observable<MatchingRunSummary[]> {
    return this.http.post<MatchingRunSummary[]>(`${this.matchingApiUrl}/runs`, { dataSourceShortNameA, dataSourceShortNameB });
  }

  runAll(): Observable<MatchingRunSummary[]> {
    return this.http.post<MatchingRunSummary[]>(`${this.matchingApiUrl}/runs`, { allSourcePairs: true });
  }

  getLinks(linkQuery: LinkQuery): Observable<MatchLinkPage> {
    let params = new HttpParams()
      .set('dataSourceShortNameA', linkQuery.dataSourceShortNameA)
      .set('dataSourceShortNameB', linkQuery.dataSourceShortNameB)
      .set('includeSuperseded', String(!!linkQuery.includeSuperseded))
      .set('includeOrphaned', String(linkQuery.includeOrphaned ?? true))
      .set('offset', String(linkQuery.offset ?? 0))
      .set('limit', String(linkQuery.limit ?? 200));
    (linkQuery.status ?? []).forEach(matchStatus => params = params.append('status', matchStatus));
    if (linkQuery.typeGroupId) params = params.set('typeGroupId', linkQuery.typeGroupId);
    if (linkQuery.minimumScore != null) params = params.set('minimumScore', String(linkQuery.minimumScore));
    if (linkQuery.searchText) params = params.set('searchText', linkQuery.searchText);
    return this.http.get<MatchLinkPage>(`${this.matchingApiUrl}/links`, { params });
  }

  applyLinkAction(linkId: string, action: LinkAction, dryRun: boolean, note?: string | null): Observable<LinkChangeResult> {
    return this.http.post<LinkChangeResult>(`${this.matchingApiUrl}/links/${encodeURIComponent(linkId)}/actions`,
      { action, note: note ?? null }, { params: { dryRun: String(dryRun) } });
  }

  applyLinkActionToLinks(linkIds: string[], action: LinkAction, dryRun: boolean): Observable<LinkChangeResult> {
    return this.http.post<LinkChangeResult>(`${this.matchingApiUrl}/links/actions`, { linkIds, action },
      { params: { dryRun: String(dryRun) } });
  }

  updateNote(linkId: string, note: string | null): Observable<LinkChangeResult> {
    return this.http.put<LinkChangeResult>(`${this.matchingApiUrl}/links/${encodeURIComponent(linkId)}/note`, { note });
  }

  createManualLink(entityA: { dataSourceShortName: string; iri: string }, entityB: { dataSourceShortName: string; iri: string },
                   dryRun: boolean, note?: string | null): Observable<LinkChangeResult> {
    return this.http.post<LinkChangeResult>(`${this.matchingApiUrl}/links`, { entityA, entityB, note: note ?? null },
      { params: { dryRun: String(dryRun) } });
  }

  removeOrphaned(sourcePairKey: string | null, dataSourceShortName: string | null, dryRun: boolean): Observable<LinkChangeResult> {
    let params = new HttpParams().set('dryRun', String(dryRun));
    if (sourcePairKey) params = params.set('sourcePairKey', sourcePairKey);
    if (dataSourceShortName) params = params.set('dataSourceShortName', dataSourceShortName);
    return this.http.delete<LinkChangeResult>(`${this.matchingApiUrl}/links/orphaned`, { params });
  }

  comparePair(dataSourceShortNameA: string, iriA: string, dataSourceShortNameB: string, iriB: string): Observable<PairComparison> {
    return this.http.get<PairComparison>(`${this.matchingApiUrl}/compare`, { params: { dataSourceShortNameA, iriA, dataSourceShortNameB, iriB } });
  }

  searchMatchableEntities(dataSourceShortName: string, searchText: string, typeGroupId: string | null,
                          unmatchedWithDataSourceShortName: string | null, limit = 50): Observable<MatchableEntity[]> {
    let params = new HttpParams().set('dataSourceShortName', dataSourceShortName).set('limit', String(limit));
    if (searchText) params = params.set('searchText', searchText);
    if (typeGroupId) params = params.set('typeGroupId', typeGroupId);
    if (unmatchedWithDataSourceShortName) params = params.set('unmatchedWithDataSourceShortName', unmatchedWithDataSourceShortName);
    return this.http.get<MatchableEntity[]>(`${this.matchingApiUrl}/matchable-entities`, { params });
  }

  getClusters(minimumClusterSize = 3): Observable<MatchCluster[]> {
    return this.http.get<MatchCluster[]>(`${this.matchingApiUrl}/clusters`, { params: { minimumClusterSize: String(minimumClusterSize) } });
  }

  /** The message of a failed call: the detail of the backend's Problem Details when there is one. */
  static errorMessage(err: unknown): string {
    if (err instanceof HttpErrorResponse) {
      if (err.error && typeof err.error === 'object' && err.error.detail) return err.error.detail;
      if (typeof err.error === 'string' && err.error) return err.error;
      if (err.status === 0) return 'The backend is not reachable.';
      return `${err.status} ${err.statusText}`;
    }
    return String(err);
  }
}
