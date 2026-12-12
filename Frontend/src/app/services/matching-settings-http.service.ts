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

  constructor(private httpClient: HttpClient) {}

  getConfiguration(): Observable<MatchingConfigurationEnvelope> {
    return this.httpClient.get<MatchingConfigurationEnvelope>(this.matchingConfigurationApiUrl);
  }

  getDefaultConfiguration(): Observable<MatchingConfigurationEnvelope> {
    return this.httpClient.get<MatchingConfigurationEnvelope>(`${this.matchingConfigurationApiUrl}/default`);
  }

  saveConfiguration(configuration: MatchingConfiguration): Observable<MatchingConfigurationEnvelope> {
    return this.httpClient.put<MatchingConfigurationEnvelope>(this.matchingConfigurationApiUrl, configuration);
  }

  resetConfigurationToDefault(): Observable<MatchingConfigurationEnvelope> {
    return this.httpClient.delete<MatchingConfigurationEnvelope>(this.matchingConfigurationApiUrl);
  }

  validateConfiguration(configuration: MatchingConfiguration): Observable<ValidationReport> {
    return this.httpClient.post<ValidationReport>(`${this.matchingConfigurationApiUrl}/validate`, configuration);
  }

  getTypeCandidates(): Observable<TypeCandidate[]> {
    return this.httpClient.get<TypeCandidate[]>(`${this.matchingConfigurationApiUrl}/type-candidates`);
  }

  getPredicateCandidates(typeIris: string[]): Observable<PredicateCandidate[]> {
    let params = new HttpParams();
    typeIris.forEach(typeIri => params = params.append('typeIris', typeIri));
    return this.httpClient.get<PredicateCandidate[]>(`${this.matchingConfigurationApiUrl}/predicate-candidates`, { params });
  }

  getTypeGroupCoverage(typeGroup: TypeGroup, namespaceByPrefix: Record<string, string>, includeSubclasses: boolean): Observable<TypeGroupCoverage> {
    return this.httpClient.post<TypeGroupCoverage>(`${this.matchingConfigurationApiUrl}/coverage`,
      { typeGroup: typeGroup, prefixes: namespaceByPrefix, includeSubclasses: includeSubclasses });
  }

  previewConfiguration(configuration: MatchingConfiguration, dataSourceShortNameA: string, dataSourceShortNameB: string): Observable<MatchingPreview> {
    return this.httpClient.post<MatchingPreview>(`${this.matchingConfigurationApiUrl}/preview`, { configuration, dataSourceShortNameA, dataSourceShortNameB });
  }

  exportConfigurationFile(): Observable<Blob> {
    return this.httpClient.get(`${this.matchingConfigurationApiUrl}/export`, { responseType: 'blob' });
  }

  parseConfigurationFile(configurationFile: File): Observable<MatchingConfigurationEnvelope> {
    const configurationFormData = new FormData();
    configurationFormData.append('file', configurationFile);
    return this.httpClient.post<MatchingConfigurationEnvelope>(`${this.matchingConfigurationApiUrl}/parse`, configurationFormData);
  }
}
