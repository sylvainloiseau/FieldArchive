import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { BehaviorSubject, Observable, throwError } from 'rxjs';
import { catchError, map, tap } from 'rxjs/operators';
import {
  CreateExternalDataSourceRequest, CreateInternalDataSourceRequest, DataSource, DataSourceDto, DataSourceFormValue,
  ExternalDataSourceToCreate, ImporterSettings, UpdateDataSourceRequest
} from '../models/data-source.model';
import { ImportResult, RDF_FILE_IMPORTER_ID } from '../models/importer.model';
import { DataSourceKind } from '../models/entity.model';

@Injectable({
  providedIn: 'root'
})
export class DataSourceHttpService {
  private readonly dataSourcesApiUrl = 'http://localhost:8080/data-sources';

  private dataSourcesSubject = new BehaviorSubject<DataSource[]>([]);
  public dataSources$ = this.dataSourcesSubject.asObservable();

  constructor(private httpClient: HttpClient) {
  }

  /**
   * GET /data-sources - Every data source, also published to dataSources$
   */
  reloadDataSources(): Observable<DataSource[]> {

    return this.httpClient.get<DataSourceDto[]>(this.dataSourcesApiUrl).pipe(
      map(dataSourceDtos => this.toDataSources(dataSourceDtos)),
      tap(dataSources => {
        this.dataSourcesSubject.next(dataSources);
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * GET /data-sources - The short name of the open project's internal data source, or null when it has none
   * (the list is republished to dataSources$ too)
   */
  findInternalDataSourceShortName(): Observable<string | null> {
    return this.reloadDataSources().pipe(
      map(dataSources => dataSources.find(dataSource => dataSource.dataSourceKind === 'INTERNAL')?.shortName ?? null)
    );
  }

  /**
   * POST /data-sources/internal - Creates an internal source (the backend answers it)
   */
  createInternalDataSource(dataSourceFormValue: DataSourceFormValue): Observable<DataSource> {

    const createInternalDataSourceRequest: CreateInternalDataSourceRequest = {
      shortName: dataSourceFormValue.shortName,
      displayName: dataSourceFormValue.displayName,
      description: dataSourceFormValue.description || ''
    };

    return this.httpClient.post<DataSourceDto>(`${this.dataSourcesApiUrl}/internal`, createInternalDataSourceRequest).pipe(
      map(dataSourceDto => this.toDataSource(dataSourceDto)),
      tap(() => {
        this.reloadDataSourcesInBackground();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
  * POST /data-sources/external - Creates an external source and imports it: the uploaded file, else
  * the path (an RDF file, or the folder a plugin reads). Answers the import result, or null
  * when there was nothing to import.
  */
  createExternalDataSourceAndImport(externalDataSourceToCreate: ExternalDataSourceToCreate): Observable<ImportResult | null> {

    const formData = new FormData();

    const createExternalDataSourceRequest: CreateExternalDataSourceRequest = {
      shortName: externalDataSourceToCreate.dataSourceFormValue.shortName,
      displayName: externalDataSourceToCreate.dataSourceFormValue.displayName,
      description: externalDataSourceToCreate.dataSourceFormValue.description || '',
      sourceLocation: externalDataSourceToCreate.dataSourceFormValue.sourceLocation || '',
      ...externalDataSourceToCreate.importerSettings
    };

    // Datasource metadata
    formData.append(
      'dataSource',
      new Blob(
        [JSON.stringify(createExternalDataSourceRequest)],
        { type: 'application/json' }
      )
    );

    // File to import, if any
    if (externalDataSourceToCreate.uploadedRdfFile) {
      formData.append('file', externalDataSourceToCreate.uploadedRdfFile, externalDataSourceToCreate.uploadedRdfFile.name);
    }

    return this.httpClient.post<ImportResult | null>(
      `${this.dataSourcesApiUrl}/external`,
      formData
    ).pipe(
      map(importResult => importResult ?? null),
      tap(() => {
        this.reloadDataSourcesInBackground();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * PUT /data-sources/{shortName} - Updates the descriptor (the backend answers the updated source)
   */
  updateDataSource(dataSourceShortName: string, dataSourceChanges: Partial<DataSource>, importerSettings?: ImporterSettings): Observable<DataSource> {

    const updateDataSourceRequest: UpdateDataSourceRequest = {
      displayName: dataSourceChanges.displayName,
      description: dataSourceChanges.description,
      sourceLocation: dataSourceChanges.sourceLocation,
      ...(importerSettings ?? {})
    };

    return this.httpClient.put<DataSourceDto>(`${this.dataSourcesApiUrl}/${dataSourceShortName}`, updateDataSourceRequest).pipe(
      map(dataSourceDto => this.toDataSource(dataSourceDto)),
      tap(() => {
        this.reloadDataSourcesInBackground();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * DELETE /data-sources/{shortName} - Deletes the source
   */
  deleteDataSource(dataSourceShortName: string): Observable<void> {

    return this.httpClient.delete<void>(`${this.dataSourcesApiUrl}/${dataSourceShortName}`).pipe(
      tap(() => {
        this.reloadDataSourcesInBackground();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * POST /data-sources/{shortName}/sync - Re-imports from the file
   *
   * Without `uploadedRdfFile`, the backend re-reads the path it recorded for the source. With one,
   * it imports the uploaded bytes instead — which also works when no path is known, or
   * when the backend runs on another machine.
   */
  syncExternalDataSource(dataSourceShortName: string, uploadedRdfFile?: File, sourceLocation?: string,
                     importerSettings?: ImporterSettings): Observable<ImportResult> {

    // With a file: its bytes (and its path, to remember). Without: the path for the backend to
    // read, or nothing to re-read the recorded one. The importer settings, when given, are the
    // form's (recorded by the backend once the import succeeds).
    const syncRequestFieldValueByName: Record<string, string> = {};
    if (sourceLocation) syncRequestFieldValueByName['sourceLocation'] = sourceLocation;
    if (importerSettings) {
      syncRequestFieldValueByName['importerId'] = importerSettings.importerId;
      if (importerSettings.importerOptions) syncRequestFieldValueByName['importerOptions'] = JSON.stringify(importerSettings.importerOptions);
      if (importerSettings.importBaseIri != null) syncRequestFieldValueByName['importBaseIri'] = importerSettings.importBaseIri;
    }

    let syncRequestBody: FormData | {} = {};
    let syncQueryParameters = new HttpParams();
    if (uploadedRdfFile) {
      const syncFormData = new FormData();
      syncFormData.append('file', uploadedRdfFile, uploadedRdfFile.name);
      Object.entries(syncRequestFieldValueByName).forEach(([fieldName, fieldValue]) => syncFormData.append(fieldName, fieldValue));
      syncRequestBody = syncFormData;
    } else {
      Object.entries(syncRequestFieldValueByName).forEach(([fieldName, fieldValue]) => syncQueryParameters = syncQueryParameters.set(fieldName, fieldValue));
    }

    return this.httpClient.post<ImportResult>(`${this.dataSourcesApiUrl}/${dataSourceShortName}/sync`, syncRequestBody, { params: syncQueryParameters }).pipe(
      tap(() => {
        this.reloadDataSourcesInBackground();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * Mapping Backend → Frontend
   */
  private toDataSources(dataSourceDtos: DataSourceDto[]): DataSource[] {
    return dataSourceDtos.map(dataSourceDto => this.toDataSource(dataSourceDto));
  }

  private toDataSource(dataSourceDto: DataSourceDto): DataSource {

    if (!dataSourceDto) {
      console.error('❌ Source is null or undefined');
      return {
        shortName: '', displayName: '', description: '',
        dataSourceKind: 'INTERNAL', graphIri: '', isEditable: false
      } as DataSource;
    }

    const dataSourceKind = (dataSourceDto.dataSourceKind || 'INTERNAL').toString().toUpperCase() as DataSourceKind;

    const dataSource: DataSource = {
      shortName: dataSourceDto.shortName || '',
      displayName: dataSourceDto.displayName || dataSourceDto.shortName || '',
      description: dataSourceDto.description || '',
      dataSourceKind: dataSourceKind,
      graphIri: dataSourceDto.graphIri || `urn:datasource:${dataSourceDto.shortName}`,
      isEditable: dataSourceDto.isEditable !== false,
      sourceLocation: dataSourceDto.sourceLocation,
      importerLabel: this.importerLabelOf(dataSourceDto),
      importerId: dataSourceDto.importerId,
      importerStatus: dataSourceDto.importerStatus,
      importerOptions: dataSourceDto.importerOptions || {},
      importBaseIri: dataSourceDto.importBaseIri,
      defaultImportBaseIri: dataSourceDto.defaultImportBaseIri,
      lastImport: dataSourceDto.lastImport,
      lastSyncedAt: dataSourceDto.lastSyncedAt ? new Date(dataSourceDto.lastSyncedAt) : undefined,
      tripleCount: dataSourceDto.tripleCount
    };

    return dataSource;
  }

  /** What the "Source" column shows: the plugin name, "RDF file", or the stored value without plugin. */
  private importerLabelOf(dataSourceDto: DataSourceDto): string | undefined {
    if (!dataSourceDto.importerId) return dataSourceDto.storedImporterValue || undefined;
    return dataSourceDto.importerId === RDF_FILE_IMPORTER_ID ? 'RDF file' : dataSourceDto.importerId;
  }

  private reloadDataSourcesInBackground(): void {
    this.reloadDataSources().subscribe();
  }

  /** An Error carrying the backend's message (the `detail` of its Problem Details) and the HTTP status. */
  private toErrorWithBackendMessage(httpError: HttpErrorResponse): Observable<never> {
    let errorMessage = 'An error occurred';

    if (httpError.error instanceof ErrorEvent) {
      // Error on the client side
      errorMessage = `Error: ${httpError.error.message}`;
    } else if (httpError.error && typeof httpError.error === 'object' && httpError.error.detail) {
      // ApiExceptionHandler answers Problem Details — its detail is the useful message,
      // and callers branch on it (e.g. to offer a file picker when no path is recorded).
      errorMessage = httpError.error.detail;
    } else {
      // Error on the server side
      errorMessage = `Error ${httpError.status}: ${httpError.message}`;

      if (httpError.error && typeof httpError.error === 'string') {
        errorMessage += ` - ${httpError.error}`;
      }
    }

    console.error('❌ HTTP Error:', errorMessage, httpError);
    const errorWithStatus = new Error(errorMessage) as Error & { status?: number };
    errorWithStatus.status = httpError.status;
    return throwError(() => errorWithStatus);
  }
}
