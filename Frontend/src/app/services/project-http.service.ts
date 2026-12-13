import { Injectable } from '@angular/core';
import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Observable, throwError, BehaviorSubject } from 'rxjs';
import { catchError, map, switchMap, tap } from 'rxjs/operators';
import { Project, OpenProjectRequest, CreateProjectRequest, UpdateProjectRequest } from '../models/project.model';
import { MatSnackBar } from '@angular/material/snack-bar';
import { firstValueFrom } from 'rxjs';
import { ImportResult } from '../models/importer.model';
import { backendErrorMessageOf } from '../shared/utils/backend-error-message';

@Injectable({
  providedIn: 'root'
})
export class ProjectHttpService {

  private readonly projectsApiUrl = 'http://localhost:8080/projects';

  // ── Global State ──────────────────────────────────────────
  private activeProjectSubject = new BehaviorSubject<Project | null>(null);
  /** The open project, for the whole application (null when none is open). */
  readonly activeProject$ = this.activeProjectSubject.asObservable();

  constructor(private httpClient: HttpClient, private snackBar: MatSnackBar) {}

  /** GET /projects: every project, with its metadata and whether it is the open one. */
  getProjectsWithDetails(): Observable<Project[]> {
    return this.httpClient.get<Project[]>(this.projectsApiUrl).pipe(
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while loading the projects'))
    );
  }

  /**
   * GET /projects/current, then publishes it as the active project. Answers null when no project
   * is open (the backend then answers a project without name).
   */
  reloadActiveProject(): Observable<Project | null> {
    return this.httpClient.get<Project>(`${this.projectsApiUrl}/current`).pipe(
      map(currentProject => currentProject.name ? currentProject : null),
      tap(activeProject => {
        this.activeProjectSubject.next(activeProject);
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while retrieving the project'))
    );
  }

  /** POST /projects/open, then reloads the active project. */
  openProject(openProjectRequest: OpenProjectRequest): Observable<Project | null> {
    return this.httpClient.post<Project>(`${this.projectsApiUrl}/open`, openProjectRequest).pipe(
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
  createProject(createProjectRequest: CreateProjectRequest): Observable<Project | null> {
    return this.httpClient.post<Project>(this.projectsApiUrl, createProjectRequest).pipe(
      switchMap(() => this.reloadActiveProject()),
      tap(() => {
        this.snackBar.open(`Project created`, 'Close', {
          duration: 3000, panelClass: ['snackbar-success']
        });
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while creating the project'))
    );
  }

  /** DELETE /projects/{projectName}, then reloads the active project. A failure shows the backend's reason. */
  deleteProject(projectName: string): Observable<void> {
    return this.httpClient.delete<void>(`${this.projectsApiUrl}/${projectName}`).pipe(
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while deleting the project')),
      switchMap(() => this.reloadActiveProject().pipe(map(() => undefined)))
    );
  }

  /** PUT /projects/{currentProjectName}: renames the project and sets its description. */
  updateProjectNameAndDescription(currentProjectName: string, updateProjectRequest: UpdateProjectRequest): Observable<Project> {
    return this.httpClient.put<Project>(`${this.projectsApiUrl}/${currentProjectName}`, updateProjectRequest).pipe(
      switchMap(updatedProject => this.reloadActiveProject().pipe(map(() => updatedProject))),
      catchError(httpError => {
        console.error("Update project failed:", httpError);
        return throwError(() => httpError);
      })
    );
  }

  /** Closes the active project. The data remains on disk. */
  closeProject(): Observable<void> {
    return this.httpClient.post<void>(`${this.projectsApiUrl}/close`, {}).pipe(
      tap(() => {
        this.activeProjectSubject.next(null);
        this.snackBar.open('Project closed', 'Close', {
          duration: 3000, panelClass: ['snackbar-info']
        });
      }),
      catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while closing the project'))
    );
  }

  private showErrorAndRethrow(httpError: HttpErrorResponse, fallbackMessage: string): Observable<never> {
    const errorMessage = httpError.status === 0
      ? 'Cannot reach the server.'
      : backendErrorMessageOf(httpError, fallbackMessage);

    this.snackBar.open(errorMessage, 'Close', {
      duration: 5000, panelClass: ['snackbar-error']
    });
    return throwError(() => new Error(errorMessage));
  }

  /** POST /projects/backups: restores a backup zip as a project, which becomes the open one. */
  restoreProjectBackupZip(backupZipFile: File): Observable<Project> {
    const formData = new FormData();
    formData.append('file', backupZipFile);

    return this.httpClient.post<Project>(`${this.projectsApiUrl}/backups`, formData).pipe(
      switchMap(restoredProject => this.reloadActiveProject().pipe(map(() => restoredProject)))
    );
  }

  /** POST /projects/current/internal-source/import: imports an RDF (Turtle) file into the internal data source. */
  importRdfFileIntoInternalDataSource(rdfFile: File): Observable<ImportResult> {
    const formData = new FormData();
    formData.append('file', rdfFile);

    return this.httpClient.post<ImportResult>(`${this.projectsApiUrl}/current/internal-source/import`, formData);
  }

  async exportInternalDataSourceAsTurtle(): Promise<Blob> {
    return firstValueFrom(
      this.httpClient.get(`${this.projectsApiUrl}/current/internal-source/export`, {
        responseType: 'blob',
      })
    );
  }

  async exportProjectBackupZip(): Promise<Blob> {
    return firstValueFrom(
      this.httpClient.get(`${this.projectsApiUrl}/current/backup`, {
        responseType: 'blob',
      })
    );
  }
}
