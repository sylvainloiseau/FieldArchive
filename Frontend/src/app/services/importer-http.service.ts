// src/app/services/importer-http.service.ts

import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { ImporterCatalog } from '../models/importer.model';

/** The importers of external data sources: the RDF file importer and the plugins found by the backend. */
@Injectable({ providedIn: 'root' })
export class ImporterHttpService {
  private readonly importersApiUrl = 'http://localhost:8080/importers';

  constructor(private http: HttpClient) {}

  loadImporters(): Observable<ImporterCatalog> {
    return this.http.get<ImporterCatalog>(this.importersApiUrl);
  }

  /** Scans the plugin directories again (a plugin was added or removed). */
  rescanPluginDirectories(): Observable<ImporterCatalog> {
    return this.http.post<ImporterCatalog>(`${this.importersApiUrl}/rescan`, {});
  }
}
