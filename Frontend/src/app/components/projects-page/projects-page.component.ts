import { Component, OnInit, OnDestroy, ViewChild, ElementRef } from '@angular/core';
import { CommonModule, DatePipe }        from '@angular/common';
import { FormsModule, ReactiveFormsModule, FormBuilder, FormGroup, Validators } from '@angular/forms';
import { Router }                        from '@angular/router';
import { Subject }                       from 'rxjs';
import { takeUntil, finalize }           from 'rxjs/operators';

import { ProjectHttpService } from '../../services/project-http.service';
import { ProjectDto }     from '../../models/project.model';

import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SavedFileType } from '../../../types/electron';

/** The file types of the exports, for the Electron save dialog (which otherwise changes the extension). */
const TURTLE_FILE_TYPE: SavedFileType = { name: 'Turtle', extensions: ['ttl'] };
const ZIP_ARCHIVE_FILE_TYPE: SavedFileType = { name: 'Zip archive', extensions: ['zip'] };

@Component({
  selector:    'app-projects-page',
  standalone:  true,
  imports: [
    CommonModule,         // @if, @for, DatePipe, AsyncPipe…
    FormsModule,          // [(ngModel)]
    ReactiveFormsModule,  // [formGroup], formControlName
    MatSnackBarModule,
    MatDialogModule
  ],
  providers:   [DatePipe],
  templateUrl: './projects-page.component.html',
  styleUrls:   ['./projects-page.component.scss']
})
export class ProjectsPageComponent implements OnInit, OnDestroy {

  private destroy$ = new Subject<void>();

  // ── State ──────────────────────────────────────────────────────────────────
  allProjects:          ProjectDto[] = [];
  projectsMatchingSearchSorted:  ProjectDto[] = [];
  projectsOnCurrentPage: ProjectDto[] = [];

  activeProject:   ProjectDto | null = null;
  projectEditedInDetailPanel: ProjectDto | null = null;
  projectAsLoadedInDetailPanel: ProjectDto | null = null;

  isProjectRequestRunning = false;

  // ── Modal ──────────────────────────────────────────────────────────────────
  isNewProjectModalShown = false;
  newProjectForm!: FormGroup;

  // ── Search / sort ──────────────────────────────────────────────────────────
  projectSearchText = '';
  projectSortField: 'name' | 'created' | 'modified' = 'modified';
  isProjectSortAscending   = false;

  // ── Pagination ─────────────────────────────────────────────────────────────
  currentProjectPageIndex = 0;
  projectsPerPage    = 10;

  constructor(
    private formBuilder:             FormBuilder,
    private projectHttpService: ProjectHttpService,
    private router:         Router,
    private snackBar : MatSnackBar,
    private matDialog: MatDialog
  ) {}

  private showSnackbar(message: string, type: 'success' | 'error'): void {
    this.snackBar.open(message, 'Close', {
      duration: 5000,
      horizontalPosition: 'center',
      verticalPosition: 'top',
      panelClass: [`snackbar-${type}`]
    });
  }

  @ViewChild('internalSourceRdfFileInput') internalSourceRdfFileInput!: ElementRef<HTMLInputElement>;
  @ViewChild('backupZipFileInput') backupZipFileInput!: ElementRef<HTMLInputElement>;

  private projectAwaitingRdfFileImport: ProjectDto | null = null;

  chooseRdfFileToImportIntoInternalSource(project: ProjectDto): void {
    if (this.activeProject?.name !== project.name) {
      // Import writes into the currently open repository — enforce that here
      // rather than letting the backend fail with a confusing "no project open" error.
      this.showSnackbar(`Open "${project.name}" first before importing into it.`, 'error');
      return;
    }
    this.projectAwaitingRdfFileImport = project;
    this.internalSourceRdfFileInput.nativeElement.value = ''; // reset so re-selecting the same file still fires 'change'
    this.internalSourceRdfFileInput.nativeElement.click();
  }

  onInternalSourceRdfFileChosen(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file || !this.projectAwaitingRdfFileImport) return;
    this.projectAwaitingRdfFileImport = null;

    this.isProjectRequestRunning = true;

    this.projectHttpService.importRdfFileIntoInternalSource(file).subscribe({
      next: (importResult) => {
        this.isProjectRequestRunning = false;
        this.showSnackbar(`${importResult.importedTripleCount.toLocaleString()} statements imported into the internal data source.`, 'success');
      },
      error: (err) => {
        this.isProjectRequestRunning = false;
        const detail = err.error?.lineNumber
          ? `Line ${err.error.lineNumber}, column ${err.error.columnNumber}: ${err.error.message}`
          : err.error?.detail ?? 'Import failed.';
        this.showSnackbar(detail, 'error');
      }
    });
  }

  onBackupZipChosen(event: Event) {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;

    this.isProjectRequestRunning = true;

    this.projectHttpService.importProjectBackupZip(file).subscribe({
      next: () => {
        this.isProjectRequestRunning = false;
        this.showSnackbar('Project restored.', 'success');
        this.reloadProjectsAndActiveProject();      
      },
      error: (err) => {
        this.isProjectRequestRunning = false;
        this.showSnackbar('Error: ' + (err.error?.detail ?? 'Import failed.'), 'error');
      }
    });
  }

  chooseBackupZipToImport(): void {
    this.backupZipFileInput.nativeElement.value = '';
    this.backupZipFileInput.nativeElement.click();
  }

  private async saveBlobWithElectronDialog(blob: Blob, filename: string, fileType: SavedFileType): Promise<void> {
    const buffer = await blob.arrayBuffer();
    const result = await window.electronAPI!.saveFile!(new Uint8Array(buffer), filename, fileType);

    if (!result.success) {
      if (!result.canceled) {
        console.error('Save failed:', result.error);
        this.showSnackbar('The file could not be saved: ' + (result.error ?? 'unknown error'), 'error');
      }
      return;
    }

    // show a success message with result.filePath
    this.snackBar.open('File saved successfully.', 'Close', { duration: 3000 });
  }

  private downloadBlobInBrowser(blob: Blob, filename: string): void {
    if (!blob || blob.size === 0) {
      console.error('Export failed: empty blob received');
      this.snackBar.open('Export failed: no data received.', 'Close', { duration: 5000 });
      return;
    }

    try {
      const url = URL.createObjectURL(blob);
      const a = document.createElement('a');
      a.href = url;
      a.download = filename;
      document.body.appendChild(a); // some browsers (Safari) require the element to be in the DOM
      a.click();
      document.body.removeChild(a);
      URL.revokeObjectURL(url);
    } catch (e) {
      console.error('Export failed:', e);
      this.snackBar.open('Export failed. See console for details.', 'Close', { duration: 5000 });
    }
  }

  async exportInternalDataSourceAsTurtle() {
    try {
      const blob = await this.projectHttpService.exportInternalDataSourceAsTurtle();
      const filename = `${this.activeProject?.name}-internal-export.ttl`;

      if (window.electronAPI?.saveFile) {
        await this.saveBlobWithElectronDialog(blob, filename, TURTLE_FILE_TYPE);
      } else {
        this.downloadBlobInBrowser(blob, filename);
      }
    } catch (e) {
      console.error('Export internal failed:', e);
      this.snackBar.open('Export failed. See console for details.', 'Close', { duration: 5000 });
    }
  }

  async exportProjectBackupZip() {
    try {
      const blob = await this.projectHttpService.exportProjectBackupZip();
      const filename = `${this.activeProject?.name}-backup.zip`;

      if (window.electronAPI?.saveFile) {
        await this.saveBlobWithElectronDialog(blob, filename, ZIP_ARCHIVE_FILE_TYPE);
      } else {
        this.downloadBlobInBrowser(blob, filename);
      }
    } catch (e) {
      console.error('Export backup failed:', e);
      this.snackBar.open('Export failed. See console for details.', 'Close', { duration: 5000 });
    }
  }

  // ── Lifecycle ──────────────────────────────────────────────────────────────

  ngOnInit(): void {
    this.buildNewProjectForm();
    this.reloadProjectsAndActiveProject();

    this.projectHttpService.activeProject$
      .pipe(takeUntil(this.destroy$))
      .subscribe(p => (this.activeProject = p));

    this.newProjectForm.get('projectName')?.valueChanges.subscribe(value => {
      if (this.newProjectForm.get('iriPrefix')?.value.startsWith('http://fr.cnrs.lacito.FieldArchive/')) {
        this.newProjectForm.patchValue({
          iriPrefix: 'http://fr.cnrs.lacito.FieldArchive/' + value
        });
      }
    });
    this.newProjectForm.get('iriPrefix')?.valueChanges.subscribe(value => {
      if (value === '') {
        this.newProjectForm.patchValue({
          iriPrefix: 'http://fr.cnrs.lacito.FieldArchive/'
        });
      }
    });
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  // ── Init ───────────────────────────────────────────────────────────────────

  private buildNewProjectForm(): void {
    this.newProjectForm = this.formBuilder.group({
      projectName: ['', [Validators.required, Validators.pattern(/^[a-zA-Z0-9_-]+$/)]],
      description: [''],
      iriPrefix:   ['http://fr.cnrs.lacito.FieldArchive/', [Validators.required, Validators.pattern(/^(https?:\/\/)?([\da-z\.-]+)\.([a-z]{2,6})([\/\w \.-]*)*\/?$/)]]
    });
  }

  reloadProjectsAndActiveProject(): void {
    this.isProjectRequestRunning = true;

    this.projectHttpService.getProjectsWithDetails()
      .pipe(takeUntil(this.destroy$), finalize(() => (this.isProjectRequestRunning = false)))
      .subscribe({
        next:  (list) => { this.allProjects = list; this.filterAndSortProjects(); },
        error: () => {}
      });

    this.projectHttpService.reloadActiveProject()
      .pipe(takeUntil(this.destroy$))
      .subscribe({ error: () => {} });
  }

  // ── Project actions ────────────────────────────────────────────────────────

  updateProject(): void {
    if (!this.projectEditedInDetailPanel || !this.projectAsLoadedInDetailPanel || this.isProjectRequestRunning) return;
    this.projectHttpService.updateProjectNameAndDescription(this.projectAsLoadedInDetailPanel.name!, { newProjectName: this.projectEditedInDetailPanel.name!, description: this.projectEditedInDetailPanel.description! }).subscribe({
      next: (updatedProject) => {
        // The panel now holds the saved project: a second save starts from the new name.
        this.projectAsLoadedInDetailPanel = structuredClone(updatedProject);
        this.projectEditedInDetailPanel = structuredClone(updatedProject);
        this.reloadProjectsAndActiveProject();
        this.snackBar.open(
          "✅ Project was successfully updated.",
          'Close',
          {
            duration: 5000,
            horizontalPosition: 'center',
            verticalPosition: 'top',
            panelClass: ['snackbar-success']
          }
        );
      },
      error: (error : any) => {
        console.error("Update project failed:", error);
        this.snackBar.open(
          `Failed to update project : "${this.projectEditedInDetailPanel?.name}".`,
          'Close',
          {
            duration: 5000,
            horizontalPosition: 'center',
            verticalPosition: 'top',
            panelClass: ['snackbar-error']
          }
        );
      } 
    }); 
  }

  confirmAndDeleteProject(projectName: string | null): void {
    if (!projectName || this.isProjectRequestRunning) return;

    const confirmDialogData: ConfirmDialogData = {
      title: 'Delete the project?',
      message: 'The project and all its data sources are deleted from the disk.',
      details: [{ label: 'Project', value: projectName }],
      confirmLabel: 'Delete',
      warn: true
    };
    this.matDialog.open(ConfirmDialogComponent, { width: '460px', data: confirmDialogData })
      .afterClosed().subscribe(isConfirmed => {
        if (isConfirmed) this.deleteProject(projectName);
      });
  }

  private deleteProject(projectName: string): void {
    this.projectHttpService.deleteProject(projectName).subscribe({
      next: (response) => {
            this.snackBar.open(
            "✅ Project was successfully deleted.",
            'Close',
            {
              duration: 5000,
              horizontalPosition: 'center',
              verticalPosition: 'top',
              panelClass: ['snackbar-success']
            }
          );
        this.closeProjectDetailPanel();
        this.reloadProjectsAndActiveProject(); // Refresh the list of projects after deletion
        // refresh list 
      },
      error: (error) => {
        console.error('Error:', error);
        this.snackBar.open(
        `Failed to delete project : "${projectName}".`,
        'Close',
        {
          duration: 5000,
          horizontalPosition: 'right',
          verticalPosition: 'bottom',
          panelClass: ['snackbar-error']
        }
        );
      }
    });
  }

  openProjectAndGoToEntitiesPage(project: ProjectDto): void {
    if (!project.name || this.isProjectRequestRunning) return;
    this.isProjectRequestRunning = true;

    this.projectHttpService.openProject({ projectName: project.name! })
      .pipe(takeUntil(this.destroy$), finalize(() => (this.isProjectRequestRunning = false)))
      .subscribe({
        next:  () => this.router.navigate(['/entities']),
        error: () => {}
      });
  }

  closeActiveProject(): void {
    if (this.isProjectRequestRunning) return;
    this.isProjectRequestRunning = true;

    this.projectHttpService.closeProject()
      .pipe(takeUntil(this.destroy$), finalize(() => (this.isProjectRequestRunning = false)))
      .subscribe({
        next:  () => { this.projectEditedInDetailPanel = null; this.reloadProjectsAndActiveProject(); },
        error: () => {}
      });
  }

  // ── Modal ──────────────────────────────────────────────────────────────────

  openNewProjectModal(): void {
    this.newProjectForm.reset(
      { projectName: '', description: '', iriPrefix: 'http://fr.cnrs.lacito.FieldArchive/' }
    );
    this.isNewProjectModalShown = true;
  }

  closeNewProjectModal(): void {
    this.isNewProjectModalShown = false;
  }

  createProjectFromForm(): void {
    if (!this.newProjectForm.valid || this.isProjectRequestRunning) return;
    const { projectName, description, iriPrefix } = this.newProjectForm.value;
    this.isProjectRequestRunning = true;

    this.projectHttpService.createProject({ projectName, description, iriPrefix })
      .pipe(takeUntil(this.destroy$), finalize(() => (this.isProjectRequestRunning = false)))
      .subscribe({
        next:  () => { this.closeNewProjectModal(); this.reloadProjectsAndActiveProject() },
        error: () => {}
      });
  }
  
  navigateToDataSourcesPage(): void {
    this.router.navigate(['/data-sources']);
  }

  // ── Detail panel ───────────────────────────────────────────────────────────

  toggleProjectDetailPanel(project: ProjectDto): void {
    const isSame = this.projectEditedInDetailPanel?.name === project.name;

    if (isSame) {
      this.projectEditedInDetailPanel = null;
      this.projectAsLoadedInDetailPanel = null;
      return;
    }

    this.projectEditedInDetailPanel = structuredClone(project); // editable copy
    this.projectAsLoadedInDetailPanel = structuredClone(project);  // original reference
  }

  closeProjectDetailPanel(): void {
    this.projectEditedInDetailPanel = null;
    this.projectAsLoadedInDetailPanel = null;
  }

  hasUnsavedProjectDetailEdits(): boolean {
    if (!this.projectEditedInDetailPanel || !this.projectAsLoadedInDetailPanel) return false;

    return (
      this.projectEditedInDetailPanel.name !== this.projectAsLoadedInDetailPanel.name ||
      this.projectEditedInDetailPanel.description !== this.projectAsLoadedInDetailPanel.description
    );
  }

  // ── Search / sort ──────────────────────────────────────────────────────────

  onProjectSearchTextChanged():      void { this.currentProjectPageIndex = 0; this.filterAndSortProjects(); }
  onProjectSortFieldChanged():        void { this.currentProjectPageIndex = 0; this.filterAndSortProjects(); }
  toggleProjectSortOrder(): void { this.isProjectSortAscending = !this.isProjectSortAscending; this.filterAndSortProjects(); }

  private filterAndSortProjects(): void {
    let result = [...this.allProjects];

    if (this.projectSearchText.trim()) {
      const lowerCaseSearchText = this.projectSearchText.toLowerCase();
      result = result.filter(p =>
        p.name?.toLowerCase().includes(lowerCaseSearchText) ||
        p.description?.toLowerCase().includes(lowerCaseSearchText)
      );
    }

    // Dates are compared as instants: older projects store them with a time-zone offset, newer ones in UTC
    const timeOf = (isoDate: string | null) => (isoDate ? Date.parse(isoDate) : NaN) || 0;
    result.sort((a, b) => {
      const comparison = this.projectSortField === 'name'
        ? (a.name ?? '').localeCompare(b.name ?? '')
        : this.projectSortField === 'created'
          ? timeOf(a.createdAt) - timeOf(b.createdAt)
          : timeOf(a.modifiedAt) - timeOf(b.modifiedAt);
      return this.isProjectSortAscending ? comparison : -comparison;
    });

    this.projectsMatchingSearchSorted = result;
    this.sliceProjectsOfCurrentPage();
  }

  // ── Pagination ─────────────────────────────────────────────────────────────

  get projectPageCount():     number   { return Math.max(1, Math.ceil(this.projectsMatchingSearchSorted.length / this.projectsPerPage)); }
  get projectPageIndexes():    number[] { return Array.from({ length: this.projectPageCount }, (_, i) => i); }
  get firstProjectIndexOfPage():number   { return this.currentProjectPageIndex * this.projectsPerPage; }
  get endProjectIndexOfPage():  number   { return Math.min(this.firstProjectIndexOfPage + this.projectsPerPage, this.projectsMatchingSearchSorted.length); }

  private sliceProjectsOfCurrentPage(): void {
    this.projectsOnCurrentPage = this.projectsMatchingSearchSorted.slice(this.firstProjectIndexOfPage, this.endProjectIndexOfPage);
  }

  showPreviousProjectPage():        void { if (this.currentProjectPageIndex > 0) { this.currentProjectPageIndex--; this.sliceProjectsOfCurrentPage(); } }
  showNextProjectPage():        void { if (this.currentProjectPageIndex < this.projectPageCount - 1) { this.currentProjectPageIndex++; this.sliceProjectsOfCurrentPage(); } }
  showProjectPage(p: number): void { this.currentProjectPageIndex = p; this.sliceProjectsOfCurrentPage(); }
  onProjectsPerPageChanged():  void { this.currentProjectPageIndex = 0; this.sliceProjectsOfCurrentPage(); }

  // ── Utils ──────────────────────────────────────────────────────────────────

  copyToClipboard(value: string): void {
    navigator.clipboard.writeText(value);
  }

}