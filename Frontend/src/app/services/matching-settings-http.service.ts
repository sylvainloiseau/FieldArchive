import { Injectable } from '@angular/core';
import { HttpClient, HttpParams } from '@angular/common/http';
import { Observable } from 'rxjs';
import {
  TypeGroupCoverage, MatchingConfiguration, MatchingConfigurationEnvelope, MatchingPreview, PredicateCandidate,
  TypeCandidate, TypeGroup, ValidationReport
} from '../models/matching.model';

/** The /matching/configuration endpoints, used by the matching settings page. */
@Injectable({
  providedIn: 'root'
})
export class MatchingSettingsHttpService {

  private readonly matchingConfigurationApiUrl = 'http://localhost:8080/matching/configuration';

  constructor(private http: HttpClient) {}

  getConfiguration(): Observable<MatchingConfigurationEnvelope> {
    return this.http.get<MatchingConfigurationEnvelope>(this.matchingConfigurationApiUrl);
  }

  getDefaultConfiguration(): Observable<MatchingConfigurationEnvelope> {
    return this.http.get<MatchingConfigurationEnvelope>(`${this.matchingConfigurationApiUrl}/default`);
  }

  saveConfiguration(configuration: MatchingConfiguration): Observable<MatchingConfigurationEnvelope> {
    return this.http.put<MatchingConfigurationEnvelope>(this.matchingConfigurationApiUrl, configuration);
  }

  resetConfigurationToDefault(): Observable<MatchingConfigurationEnvelope> {
    return this.http.delete<MatchingConfigurationEnvelope>(this.matchingConfigurationApiUrl);
  }

  validateConfiguration(configuration: MatchingConfiguration): Observable<ValidationReport> {
    return this.http.post<ValidationReport>(`${this.matchingConfigurationApiUrl}/validate`, configuration);
  }

  getTypeCandidates(): Observable<TypeCandidate[]> {
    return this.http.get<TypeCandidate[]>(`${this.matchingConfigurationApiUrl}/type-candidates`);
  }

  getPredicateCandidates(typeIris: string[]): Observable<PredicateCandidate[]> {
    let params = new HttpParams();
    typeIris.forEach(typeIri => params = params.append('typeIris', typeIri));
    return this.http.get<PredicateCandidate[]>(`${this.matchingConfigurationApiUrl}/predicate-candidates`, { params });
  }

  getTypeGroupCoverage(typeGroup: TypeGroup, prefixes: Record<string, string>, includeSubclasses: boolean): Observable<TypeGroupCoverage> {
    return this.http.post<TypeGroupCoverage>(`${this.matchingConfigurationApiUrl}/coverage`, { typeGroup, prefixes, includeSubclasses });
  }

  previewConfiguration(configuration: MatchingConfiguration, dataSourceShortNameA: string, dataSourceShortNameB: string): Observable<MatchingPreview> {
    return this.http.post<MatchingPreview>(`${this.matchingConfigurationApiUrl}/preview`, { configuration, dataSourceShortNameA, dataSourceShortNameB });
  }

  exportConfigurationFile(): Observable<Blob> {
    return this.http.get(`${this.matchingConfigurationApiUrl}/export`, { responseType: 'blob' });
  }

  parseConfigurationFile(file: File): Observable<MatchingConfigurationEnvelope> {
    const form = new FormData();
    form.append('file', file);
    return this.http.post<MatchingConfigurationEnvelope>(`${this.matchingConfigurationApiUrl}/parse`, form);
  }
}
