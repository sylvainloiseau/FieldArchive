import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Observable, throwError, BehaviorSubject } from 'rxjs';
import { catchError, map, switchMap, tap } from 'rxjs/operators';
import { ProjectDto, OpenOrCreateProjectRequest, UpdateProjectRequest } from '../models/project.model';
import { MatSnackBar } from '@angular/material/snack-bar';
import { firstValueFrom } from 'rxjs';
import { ImportResult } from '../models/importer.model';

@Injectable({
  providedIn: 'root'
})
export class ProjectHttpService {

  private readonly projectsApiUrl = 'http://localhost:8080/projects';

  // ── Global State ──────────────────────────────────────────
  private activeProjectSubject = new BehaviorSubject<ProjectDto | null>(null);
  /** The open project, for the whole application (null when none is open). */
  readonly activeProject$ = this.activeProjectSubject.asObservable();

  constructor(private http: HttpClient, private snackBar: MatSnackBar) {}

  /** GET /projects: every project, with its metadata and whether it is the open one. */
  getProjectsWithDetails(): Observable<ProjectDto[]> {
    return this.http.get<ProjectDto[]>(this.projectsApiUrl).pipe(
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while loading the projects'))
    );
  }

  /** GET /projects/current, then publishes it as the active project (null when none is open). */
  reloadActiveProject(): Observable<ProjectDto> {
    return this.http.get<ProjectDto>(`${this.projectsApiUrl}/current`).pipe(
      tap(project => {
        this.activeProjectSubject.next(project.name ? project : null);
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while retrieving the project'))
    );
  }

  /** POST /projects/open, then reloads the active project. */
  openProject(request: OpenOrCreateProjectRequest): Observable<ProjectDto> {
    return this.http.post<ProjectDto>(`${this.projectsApiUrl}/open`, request).pipe(
      switchMap(() => this.reloadActiveProject()),
      tap(() => {
        this.snackBar.open(`Project opened`, 'Close', {
          duration: 3000, panelClass: ['snackbar-success']
        });
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while opening the project'))
    );
  }

  /** POST /projects (the new project is opened), then reloads the active project. */
  createProject(request: OpenOrCreateProjectRequest): Observable<ProjectDto> {
    return this.http.post<ProjectDto>(this.projectsApiUrl, request).pipe(
      switchMap(() => this.reloadActiveProject()),
      tap(() => {
        this.snackBar.open(`Project created`, 'Close', {
          duration: 3000, panelClass: ['snackbar-success']
        });
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while creating the project'))
    );
  }

  deleteProject(projectName: string): Observable<void> {
    return this.http.delete<void>(`${this.projectsApiUrl}/${projectName}`).pipe(
      switchMap(() => this.reloadActiveProject().pipe(map(() => undefined)))
    );
  }

  /** PUT /projects/{currentProjectName}: renames the project and sets its description. */
  updateProjectNameAndDescription(currentProjectName: string, nameAndDescription: UpdateProjectRequest): Observable<ProjectDto> {
    return this.http.put<ProjectDto>(`${this.projectsApiUrl}/${currentProjectName}`, nameAndDescription).pipe(
      switchMap(updatedProject => this.reloadActiveProject().pipe(map(() => updatedProject))),
      catchError(httpError => {
        console.error("Update project failed:", httpError);
        return throwError(() => httpError);
      })
    );
  }

  /** Closes the active project. The data remains on disk. */
  closeProject(): Observable<void> {
    return this.http.post<void>(`${this.projectsApiUrl}/close`, {}).pipe(
      tap(() => {
        this.activeProjectSubject.next(null);
        this.snackBar.open('Project closed', 'Close', {
          duration: 3000, panelClass: ['snackbar-info']
        });
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while closing the project'))
    );
  }

  publishActiveProject(project: ProjectDto | null): void {
    this.activeProjectSubject.next(project);
  }

  private showErrorAndRethrow(httpError: HttpErrorResponse, fallbackMessage: string): Observable<never> {
    let errorMessage = fallbackMessage;
    if (httpError.status === 400) errorMessage = 'Name of project is invalid or already exists';
    else if (httpError.status === 0) errorMessage = 'Impossible to reach the server.';
    else if (httpError.error?.detail) errorMessage = httpError.error.detail;

    this.snackBar.open(errorMessage, 'Fermer', {
      duration: 5000, panelClass: ['snackbar-error']
    });
    return throwError(() => new Error(errorMessage));
  }

  /** POST /projects/backups: restores a backup zip as a project, which becomes the open one. */
  importProjectBackupZip(backupZipFile: File): Observable<ProjectDto> {
    const formData = new FormData();
    formData.append('file', backupZipFile);

    return this.http.post<ProjectDto>(`${this.projectsApiUrl}/backups`, formData).pipe(
      switchMap(restoredProject => this.reloadActiveProject().pipe(map(() => restoredProject)))
    );
  }

  /** POST /projects/current/internal-source/import: imports an RDF (Turtle) file into the internal data source. */
  importRdfFileIntoInternalSource(rdfFile: File): Observable<ImportResult> {
    const formData = new FormData();
    formData.append('file', rdfFile);

    return this.http.post<ImportResult>(`${this.projectsApiUrl}/current/internal-source/import`, formData);
  }

  async exportInternalDataSourceAsTurtle(): Promise<Blob> {
    return firstValueFrom(
      this.http.get(`${this.projectsApiUrl}/current/internal-source/export`, {
        responseType: 'blob',
      })
    );
  }

  async exportProjectBackupZip(): Promise<Blob> {
    return firstValueFrom(
      this.http.get(`${this.projectsApiUrl}/current/backup`, {
        responseType: 'blob',
      })
    );
  }
}
