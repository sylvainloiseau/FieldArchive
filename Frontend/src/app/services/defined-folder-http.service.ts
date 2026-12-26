import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  CreateDefinedFolderRequest, DefinedFolder, DefinedFolderDeletion, DefinedFolderSettings, FolderFilterPreview, RootPathCheck, UpdateDefinedFolderRequest
} from '../models/defined-folder.model';

/** The defined folders of the open project (/files/defined-folders). */
@Injectable({
  providedIn: 'root'
})
export class DefinedFolderHttpService {

  private readonly definedFoldersApiUrl = 'http://localhost:8080/files/defined-folders';

  constructor(private httpClient: HttpClient) {}

  getDefinedFolders(): Observable<DefinedFolder[]> {
    return this.httpClient.get<DefinedFolder[]>(this.definedFoldersApiUrl);
  }

  createDefinedFolder(createDefinedFolderRequest: CreateDefinedFolderRequest): Observable<DefinedFolder> {
    return this.httpClient.post<DefinedFolder>(this.definedFoldersApiUrl, createDefinedFolderRequest);
  }

  updateDefinedFolder(definedFolderIri: string, updateDefinedFolderRequest: UpdateDefinedFolderRequest): Observable<DefinedFolder> {
    return this.httpClient.put<DefinedFolder>(`${this.definedFoldersApiUrl}/by-iri`, updateDefinedFolderRequest, { params: this.paramsOf(definedFolderIri) });
  }

  /** How many associated files exist under a new path; writes nothing. */
  checkRootPath(definedFolderIri: string, rootPath: string): Observable<RootPathCheck> {
    return this.httpClient.post<RootPathCheck>(`${this.definedFoldersApiUrl}/by-iri/root-path-check`, { rootPath }, { params: this.paramsOf(definedFolderIri) });
  }

  locateDefinedFolder(definedFolderIri: string, rootPath: string): Observable<DefinedFolder> {
    return this.httpClient.put<DefinedFolder>(`${this.definedFoldersApiUrl}/by-iri/root-path`, { rootPath }, { params: this.paramsOf(definedFolderIri) });
  }

  /** Deletes the path and the settings of the folder; no file and no description. */
  deleteDefinedFolder(definedFolderIri: string, isDryRun: boolean): Observable<DefinedFolderDeletion> {
    return this.httpClient.delete<DefinedFolderDeletion>(`${this.definedFoldersApiUrl}/by-iri`, { params: this.paramsOf(definedFolderIri).set('dryRun', isDryRun) });
  }

  previewFilter(rootPath: string, settings: DefinedFolderSettings): Observable<FolderFilterPreview> {
    return this.httpClient.post<FolderFilterPreview>(`${this.definedFoldersApiUrl}/filter-preview`, { rootPath, settings });
  }

  private paramsOf(definedFolderIri: string): HttpParams {
    return new HttpParams().set('iri', definedFolderIri);
  }
}
