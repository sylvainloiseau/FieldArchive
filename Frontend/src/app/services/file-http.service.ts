import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import { FilesSettings, FilesSettingsAnswer } from '../models/defined-folder.model';
import {
  AssociationProposal, AssociationRemovalResult, DescribeTogetherRequest, DescriptionCandidate, EntityWithoutFilePage, FileAssociationRequest, FileAssociationResult,
  FileVerification, RelinkCandidate, RelinkRequest, RelinkResult, SureSuggestion, TechnicalPropertiesUpdate
} from '../models/file-association.model';
import { DescriptionLevel, EntityFilePage, FolderItemDetails, FolderItemPage, FolderItemQuery, FolderRole, FolderScan } from '../models/folder-item.model';

/** What a search among the entities that can describe an item asks for. */
export interface CandidateSearch {
  definedFolderIri: string;
  /** null: a search that does not concern an item. */
  relativePath: string | null;
  level?: DescriptionLevel | null;
  searchText?: string;
  /** YYYY-MM-DD */
  from?: string | null;
  to?: string | null;
  limit?: number;
}

/** The files of the defined folders, their associations and what follows them (/files). */
@Injectable({
  providedIn: 'root'
})
export class FileHttpService {

  private readonly filesApiUrl = 'http://localhost:8080/files';

  constructor(private httpClient: HttpClient) {}

  // Scans and items

  startScan(definedFolderIri: string): Observable<FolderScan> {
    return this.httpClient.post<FolderScan>(`${this.filesApiUrl}/scans`, null, { params: { definedFolderIri } });
  }

  getScan(definedFolderIri: string): Observable<FolderScan> {
    return this.httpClient.get<FolderScan>(`${this.filesApiUrl}/scans`, { params: { definedFolderIri } });
  }

  getFolderItems(folderItemQuery: FolderItemQuery): Observable<FolderItemPage> {
    return this.httpClient.get<FolderItemPage>(`${this.filesApiUrl}/items`, { params: this.paramsOf(folderItemQuery) });
  }

  getItemDetails(definedFolderIri: string, relativePath: string): Observable<FolderItemDetails> {
    return this.httpClient.get<FolderItemDetails>(`${this.filesApiUrl}/items/by-path`, { params: { definedFolderIri, relativePath } });
  }

  getFilesOfEntity(entityIri: string, offset: number, limit: number): Observable<EntityFilePage> {
    return this.httpClient.get<EntityFilePage>(`${this.filesApiUrl}/items/of-entity`, { params: { iri: entityIri, offset, limit } });
  }

  // Suggestions

  findCandidates(candidateSearch: CandidateSearch): Observable<DescriptionCandidate[]> {
    return this.httpClient.get<DescriptionCandidate[]>(`${this.filesApiUrl}/candidates`, { params: this.paramsOf(candidateSearch) });
  }

  getProposal(definedFolderIri: string, relativePaths: string[], folderRole: FolderRole | null = null): Observable<AssociationProposal> {
return this.httpClient.post<AssociationProposal>(`${this.filesApiUrl}/associations/proposal`, { definedFolderIri, relativePaths, folderRole });
  }

  getSureSuggestions(definedFolderIri: string): Observable<SureSuggestion[]> {
    return this.httpClient.get<SureSuggestion[]>(`${this.filesApiUrl}/associations/sure-suggestions`, { params: { definedFolderIri } });
  }

  // Changes; a dry run writes nothing

  associate(fileAssociationRequest: FileAssociationRequest, isDryRun: boolean): Observable<FileAssociationResult> {
    return this.httpClient.post<FileAssociationResult>(`${this.filesApiUrl}/associations`, fileAssociationRequest, { params: { dryRun: isDryRun } });
  }

  describeTogether(describeTogetherRequest: DescribeTogetherRequest, isDryRun: boolean): Observable<FileAssociationResult> {
    return this.httpClient.post<FileAssociationResult>(`${this.filesApiUrl}/associations/batch`, describeTogetherRequest, { params: { dryRun: isDryRun } });
  }

  acceptSureSuggestions(definedFolderIri: string, suggestionIds: string[], isDryRun: boolean): Observable<FileAssociationResult> {
    return this.httpClient.post<FileAssociationResult>(`${this.filesApiUrl}/associations/sure-suggestions`, { definedFolderIri, suggestionIds }, { params: { dryRun: isDryRun } });
  }

  /** @param entityIri null: every internal association of the item. */
  removeAssociation(definedFolderIri: string, relativePath: string, entityIri: string | null, areFilesKept: boolean, isDryRun: boolean): Observable<AssociationRemovalResult> {
    return this.httpClient.delete<AssociationRemovalResult>(`${this.filesApiUrl}/associations`,
      { params: this.paramsOf({ definedFolderIri, relativePath, entityIri, areFilesKept, dryRun: isDryRun }) });
  }

  findRelinkCandidates(definedFolderIri: string, relativePath: string): Observable<RelinkCandidate[]> {
    return this.httpClient.get<RelinkCandidate[]>(`${this.filesApiUrl}/associations/relink-candidates`, { params: { definedFolderIri, relativePath } });
  }

  relink(relinkRequest: RelinkRequest, isDryRun: boolean): Observable<RelinkResult> {
    return this.httpClient.post<RelinkResult>(`${this.filesApiUrl}/associations/relink`, relinkRequest, { params: { dryRun: isDryRun } });
  }

  undoChange(changeId: string): Observable<void> {
    return this.httpClient.post<void>(`${this.filesApiUrl}/association-changes/${encodeURIComponent(changeId)}/undo`, null);
  }

  updateTechnicalProperties(definedFolderIri: string, relativePaths: string[]): Observable<TechnicalPropertiesUpdate> {
    return this.httpClient.post<TechnicalPropertiesUpdate>(`${this.filesApiUrl}/technical-properties`, { definedFolderIri, relativePaths });
  }

  // Verification, reverse view, report, settings

  startVerification(definedFolderIri: string): Observable<FileVerification> {
    return this.httpClient.post<FileVerification>(`${this.filesApiUrl}/verifications`, null, { params: { definedFolderIri } });
  }

  getVerification(definedFolderIri: string): Observable<FileVerification> {
    return this.httpClient.get<FileVerification>(`${this.filesApiUrl}/verifications`, { params: { definedFolderIri } });
  }

  cancelVerification(definedFolderIri: string): Observable<FileVerification> {
    return this.httpClient.post<FileVerification>(`${this.filesApiUrl}/verifications/cancel`, null, { params: { definedFolderIri } });
  }

  getEntitiesWithoutFile(dataSourceShortName: string | null, searchText: string, offset: number, limit: number): Observable<EntityWithoutFilePage> {
    return this.httpClient.get<EntityWithoutFilePage>(`${this.filesApiUrl}/entities-without-file`, { params: this.paramsOf({ dataSourceShortName, searchText, offset, limit }) });
  }

  /** The CSV report; the view, the page and the sort of the query are ignored. */
  getReport(folderItemQuery: FolderItemQuery, areEntitiesWithoutFileIncluded: boolean): Observable<string> {
    return this.httpClient.get(`${this.filesApiUrl}/report`, { params: this.paramsOf({ ...folderItemQuery, areEntitiesWithoutFileIncluded }), responseType: 'text' });
  }

  getFilesSettings(): Observable<FilesSettingsAnswer> {
    return this.httpClient.get<FilesSettingsAnswer>(`${this.filesApiUrl}/settings`);
  }

  saveFilesSettings(filesSettings: FilesSettings): Observable<FilesSettingsAnswer> {
    return this.httpClient.put<FilesSettingsAnswer>(`${this.filesApiUrl}/settings`, filesSettings);
  }

  /** Null, undefined and empty values are left out, except an empty relative path, which is the defined folder itself; an array gives a repeated parameter. */
  private paramsOf(values: object): HttpParams {
    let params = new HttpParams();
    for (const [name, value] of Object.entries(values)) {
      if (Array.isArray(value)) for (const element of value) params = params.append(name, element);
      else if (value !== null && value !== undefined && (value !== '' || name === 'relativePath')) params = params.set(name, value);
    }
    return params;
  }
}
