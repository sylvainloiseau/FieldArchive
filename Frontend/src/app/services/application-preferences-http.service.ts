import { Injectable } from '@angular/core';
import { HttpClient } from '@angular/common/http';
import { BehaviorSubject, Observable, tap } from 'rxjs';
import { ApplicationPreferences, UpdateApplicationPreferencesRequest } from '../models/application-preferences.model';

/** The defaults, until the backend answered (the same as ApplicationPreferencesService's). */
export const DEFAULT_APPLICATION_PREFERENCES: ApplicationPreferences = { maximumDropDownSize: 30 };

/**
 * The application preferences: read once from the backend, then kept in `applicationPreferences$` (the defaults
 * until the backend answered, or when it cannot be reached).
 */
@Injectable({
  providedIn: 'root'
})
export class ApplicationPreferencesHttpService {

  private readonly preferencesApiUrl = 'http://localhost:8080/preferences';

  readonly applicationPreferences$ = new BehaviorSubject<ApplicationPreferences>(DEFAULT_APPLICATION_PREFERENCES);

  constructor(private httpClient: HttpClient) {
    this.reloadApplicationPreferences().subscribe({
      error: (error) => console.warn('⚠️ The application preferences could not be read, the defaults are used:', error)
    });
  }

  /** The preferences known now (the defaults while they are being read). */
  get currentApplicationPreferences(): ApplicationPreferences {
    return this.applicationPreferences$.value;
  }

  /** GET /preferences, published to applicationPreferences$. */
  reloadApplicationPreferences(): Observable<ApplicationPreferences> {
    return this.httpClient.get<ApplicationPreferences>(this.preferencesApiUrl)
      .pipe(tap(applicationPreferences => this.applicationPreferences$.next(applicationPreferences)));
  }

  /** PUT /preferences: answers the preferences as saved, published to applicationPreferences$. */
  updateApplicationPreferences(request: UpdateApplicationPreferencesRequest): Observable<ApplicationPreferences> {
    return this.httpClient.put<ApplicationPreferences>(this.preferencesApiUrl, request)
      .pipe(tap(applicationPreferences => this.applicationPreferences$.next(applicationPreferences)));
  }
}
