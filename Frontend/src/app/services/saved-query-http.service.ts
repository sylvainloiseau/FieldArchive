import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { SaveQueryRequest, SavedQuery } from '../models/sparql.model';

/** The saved queries of the open project (/sparql/saved-queries). A name already taken answers 409 with `existingSavedQueryId`. */
@Injectable({
  providedIn: 'root'
})
export class SavedQueryHttpService {

  private readonly savedQueriesApiUrl = 'http://localhost:8080/sparql/saved-queries';

  constructor(private httpClient: HttpClient) {}

  getSavedQueries(): Observable<SavedQuery[]> {
    return this.httpClient.get<SavedQuery[]>(this.savedQueriesApiUrl);
  }

  createSavedQuery(saveQueryRequest: SaveQueryRequest, replaceExisting = false): Observable<SavedQuery> {
    return this.httpClient.post<SavedQuery>(this.savedQueriesApiUrl, saveQueryRequest, { params: this.replaceExistingParams(replaceExisting) });
  }

  updateSavedQuery(savedQueryId: string, saveQueryRequest: SaveQueryRequest, replaceExisting = false): Observable<SavedQuery> {
    return this.httpClient.put<SavedQuery>(`${this.savedQueriesApiUrl}/${encodeURIComponent(savedQueryId)}`, saveQueryRequest,
      { params: this.replaceExistingParams(replaceExisting) });
  }

  deleteSavedQuery(savedQueryId: string): Observable<void> {
    return this.httpClient.delete<void>(`${this.savedQueriesApiUrl}/${encodeURIComponent(savedQueryId)}`);
  }

  private replaceExistingParams(replaceExisting: boolean): HttpParams {
    return replaceExisting ? new HttpParams().set('replaceExisting', 'true') : new HttpParams();
  }
}
