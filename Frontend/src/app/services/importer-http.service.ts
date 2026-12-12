import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { Observable } from 'rxjs';
import { ImporterCatalog } from '../models/importer.model';

/** The importers of external data sources: the RDF file importer and the plugins found by the backend. */
@Injectable({ providedIn: 'root' })
export class ImporterHttpService {
  private readonly importersApiUrl = 'http://localhost:8080/importers';

  constructor(private httpClient: HttpClient) {}

  /** GET /importers: the importer catalog (importers, plugin problems, plugin directories). */
  getImporterCatalog(): Observable<ImporterCatalog> {
    return this.httpClient.get<ImporterCatalog>(this.importersApiUrl);
  }

  /** Scans the plugin directories again (a plugin was added or removed). */
  rescanPluginDirectories(): Observable<ImporterCatalog> {
    return this.httpClient.post<ImporterCatalog>(`${this.importersApiUrl}/rescan`, {});
  }
}
