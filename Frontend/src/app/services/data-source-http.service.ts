// src/app/services/data-source-http.service.ts

import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { BehaviorSubject, Observable, throwError } from 'rxjs';
import { catchError, map, tap } from 'rxjs/operators';
import { DataSource, DataSourceFormValue, CreateExternalDataSourceRequest, ImporterSettings } from '../models/data-source.model';
import { ImportResult, RDF_FILE_IMPORTER } from '../models/importer.model';

@Injectable({
  providedIn: 'root'
})
export class DataSourceHttpService {
  private readonly dataSourcesApiUrl = 'http://localhost:8080/data-sources';

  private dataSourcesSubject = new BehaviorSubject<DataSource[]>([]);
  public dataSources$ = this.dataSourcesSubject.asObservable();

  constructor(private http: HttpClient) {
    console.log('🌐 DataSourceHttpService initialized');
  }

  /**
   * GET /data-sources - Liste toutes les sources
   */
  getAllDataSources(): Observable<DataSource[]> {
    console.log('📡 GET /data-sources');

    return this.http.get<any[]>(this.dataSourcesApiUrl).pipe(
      map(dataSourceDtos => this.toDataSources(dataSourceDtos)),
      tap(dataSources => {
        console.log('✅ Received sources:', dataSources);
        this.dataSourcesSubject.next(dataSources);
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * POST /data-sources/internal - Crée une source interne (the backend answers it)
   */
  createInternalSource(dataSourceFormValue: DataSourceFormValue): Observable<DataSource> {
    console.log('📡 POST /data-sources/internal', dataSourceFormValue);

    const createInternalDataSourceRequest = {
      shortName: dataSourceFormValue.shortName,
      displayName: dataSourceFormValue.displayName,
      description: dataSourceFormValue.description || ''
    };

    return this.http.post<any>(`${this.dataSourcesApiUrl}/internal`, createInternalDataSourceRequest).pipe(
      map(dataSourceDto => this.toDataSource(dataSourceDto)),
      tap(created => {
        console.log('✅ Internal source created:', created);
        this.reloadDataSources();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }


  /**
  * POST /data-sources/external - Crée une source externe et l'importe : le fichier envoyé, sinon
  * le chemin (un fichier RDF, ou le dossier lu par un plugin). Answers the import result, or null
  * when there was nothing to import.
  */
  createExternalSource(request: CreateExternalDataSourceRequest): Observable<ImportResult | null> {
    console.log('📡 POST /data-sources/external', request);

    const formData = new FormData();

    const createExternalDataSourceRequest = {
      shortName: request.dataSourceFormValue.shortName,
      displayName: request.dataSourceFormValue.displayName,
      description: request.dataSourceFormValue.description || '',
      sourceLocation: request.dataSourceFormValue.sourceLocation || '',
      ...request.importerSettings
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
    if (request.uploadedRdfFile) {
      formData.append('file', request.uploadedRdfFile, request.uploadedRdfFile.name);
    }

    return this.http.post<ImportResult | null>(
      `${this.dataSourcesApiUrl}/external`,
      formData
    ).pipe(
      map(importResult => importResult ?? null),
      tap(created => {
        console.log('✅ External source created:', created);
        this.reloadDataSources();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * PUT /data-sources/{shortName} - Modifie les métadonnées (the backend answers the updated source)
   */
  updateDataSource(shortName: string, dataSourceChanges: Partial<DataSource>, importerSettings?: ImporterSettings): Observable<DataSource> {
    console.log(`📡 PUT /data-sources/${shortName}`, dataSourceChanges);

    const updateDataSourceRequest = {
      displayName: dataSourceChanges.displayName,
      description: dataSourceChanges.description,
      sourceLocation: dataSourceChanges.sourceLocation,
      ...(importerSettings ?? {})
    };
    console.log('Payload envoyé:', updateDataSourceRequest);

    return this.http.put<any>(`${this.dataSourcesApiUrl}/${shortName}`, updateDataSourceRequest).pipe(
      map(dataSourceDto => this.toDataSource(dataSourceDto)),
      tap(updated => {
        console.log('✅ Source updated:', updated);
        this.reloadDataSources();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * DELETE /data-sources/{shortName} - Supprime la source
   */
  deleteDataSource(shortName: string): Observable<void> {
    console.log(`📡 DELETE /data-sources/${shortName}`);

    return this.http.delete<void>(`${this.dataSourcesApiUrl}/${shortName}`).pipe(
      tap(() => {
        console.log('✅ Source deleted');
        this.reloadDataSources();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * POST /data-sources/{shortName}/sync - Réimporte depuis le fichier
   *
   * Without `uploadedRdfFile`, the backend re-reads the path it recorded for the source. With one,
   * it imports the uploaded bytes instead — which also works when no path is known, or
   * when the backend runs on another machine.
   */
  syncExternalSource(shortName: string, uploadedRdfFile?: File, sourceLocation?: string,
                     importerSettings?: ImporterSettings): Observable<ImportResult> {
    console.log(`📡 POST /data-sources/${shortName}/sync`, uploadedRdfFile?.name ?? '(no file)');

    // With a file: its bytes (and its path, to remember). Without: the path for the backend to
    // read, or nothing to re-read the recorded one. The importer settings, when given, are the
    // form's (recorded by the backend once the import succeeds).
    const syncFields: Record<string, string> = {};
    if (sourceLocation) syncFields['sourceLocation'] = sourceLocation;
    if (importerSettings) {
      syncFields['importerId'] = importerSettings.importerId;
      if (importerSettings.importerOptions) syncFields['importerOptions'] = JSON.stringify(importerSettings.importerOptions);
      if (importerSettings.importBaseIri != null) syncFields['importBaseIri'] = importerSettings.importBaseIri;
    }

    let body: FormData | {} = {};
    let params = new HttpParams();
    if (uploadedRdfFile) {
      const formData = new FormData();
      formData.append('file', uploadedRdfFile, uploadedRdfFile.name);
      Object.entries(syncFields).forEach(([fieldName, fieldValue]) => formData.append(fieldName, fieldValue));
      body = formData;
    } else {
      Object.entries(syncFields).forEach(([fieldName, fieldValue]) => params = params.set(fieldName, fieldValue));
    }

    return this.http.post<ImportResult>(`${this.dataSourcesApiUrl}/${shortName}/sync`, body, { params }).pipe(
      tap(() => {
        console.log('✅ Source synchronized');
        this.reloadDataSources();
      }),
      catchError(this.toErrorWithBackendMessage)
    );
  }

  /**
   * Mapping Backend → Frontend
   */
  private toDataSources(dataSourceDtos: any[]): DataSource[] {
    return dataSourceDtos.map(dataSourceDto => this.toDataSource(dataSourceDto));
  }

  private toDataSource(dataSourceDto: any): DataSource {
    console.log('🔄 Mapping source from backend:', dataSourceDto);

    if (!dataSourceDto) {
      console.error('❌ Source is null or undefined');
      return {
        shortName: '', displayName: '', description: '',
        sourceType: 'INTERNAL', graphIRI: '', isEditable: false
      } as DataSource;
    }

    // Normalise the kind ("internal" / "external") to the frontend's sourceType
    const rawKind = dataSourceDto.kind || 'INTERNAL';
    const sourceType = rawKind.toString().toUpperCase();

    const dataSource: DataSource = {
      shortName: dataSourceDto.shortName || '',
      displayName: dataSourceDto.displayName || dataSourceDto.shortName || '',
      description: dataSourceDto.description || '',
      sourceType: sourceType as 'INTERNAL' | 'EXTERNAL',
      graphIRI: dataSourceDto.graphIri || `urn:datasource:${dataSourceDto.shortName}`,
      isEditable: dataSourceDto.isEditable !== false,
      sourceLocation: dataSourceDto.sourceLocation,
      importerLabel: this.importerLabelOf(dataSourceDto),
      importerId: dataSourceDto.importerId,
      importerStatus: dataSourceDto.importerStatus,
      importerOptions: dataSourceDto.importerOptions || {},
      importBaseIri: dataSourceDto.importBaseIri,
      defaultImportBaseIri: dataSourceDto.defaultImportBaseIri,
      lastImport: dataSourceDto.lastImport,
      lastSyncDate: dataSourceDto.lastSyncedAt ? new Date(dataSourceDto.lastSyncedAt) : undefined,
      previousImportDates: dataSourceDto.previousSyncs ?
        dataSourceDto.previousSyncs.map((importDate: string) => new Date(importDate)) : [],
      createdDate: dataSourceDto.createdAt ? new Date(dataSourceDto.createdAt) : undefined,
      recordCount: dataSourceDto.recordCount,
      tripleCount: dataSourceDto.tripleCount
    };

    console.log('✅ Mapped to frontend:', dataSource);

    return dataSource;
  }

  /** What the "Source" column shows: the plugin name, "RDF file", or the stored value without plugin. */
  private importerLabelOf(dataSourceDto: any): string | undefined {
    if (!dataSourceDto.importerId) return dataSourceDto.storedImporterValue || undefined;
    return dataSourceDto.importerId === RDF_FILE_IMPORTER ? 'RDF file' : dataSourceDto.importerId;
  }

  private reloadDataSources(): void {
    this.getAllDataSources().subscribe();
  }

  /** An Error carrying the backend's message (the `detail` of its Problem Details) and the HTTP status. */
  private toErrorWithBackendMessage(httpError: HttpErrorResponse): Observable<never> {
    let errorMessage = 'Une erreur est survenue';

    if (httpError.error instanceof ErrorEvent) {
      // Erreur côté client
      errorMessage = `Erreur: ${httpError.error.message}`;
    } else if (httpError.error && typeof httpError.error === 'object' && httpError.error.detail) {
      // ApiExceptionHandler answers Problem Details — its detail is the useful message,
      // and callers branch on it (e.g. to offer a file picker when no path is recorded).
      errorMessage = httpError.error.detail;
    } else {
      // Erreur côté serveur
      errorMessage = `Erreur ${httpError.status}: ${httpError.message}`;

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
