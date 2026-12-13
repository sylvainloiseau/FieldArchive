import { Component, ElementRef, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { RouterModule } from '@angular/router';
import { CdkDragDrop, DragDropModule, moveItemInArray } from '@angular/cdk/drag-drop';
import { MatButtonModule } from '@angular/material/button';
import { MatCheckboxModule } from '@angular/material/checkbox';
import { MatTooltipModule } from '@angular/material/tooltip';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatDialog } from '@angular/material/dialog';
import { MatSnackBar } from '@angular/material/snack-bar';
import { Observable, Subject, debounceTime, map, of, switchMap, takeUntil, catchError } from 'rxjs';
import { MatchingSettingsHttpService } from '../../services/matching-settings-http.service';
import { MatchingHttpService } from '../../services/matching-http.service';
import { ConfigurationOrigin, MatchingConfiguration, MatchingConfigurationEnvelope, TypeCandidate, TypeGroup, ValidationIssue, ValidationReport } from '../../models/matching.model';
import { compactIri } from '../../shared/utils/curies';
import { TypeGroupEditorComponent } from './type-group-editor/type-group-editor.component';
import { MatchingPreviewPanelComponent } from './matching-preview-panel/matching-preview-panel.component';
import { ConfirmDialogComponent } from '../../shared/ui/confirm-dialog.component';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';

/**
 * Edits the project's data matching configuration (matching-configuration.json): defaults,
 * type groups and their compared concepts, with live validation, coverage, a JSON view and a
 * preview of the effect before saving.
 */
@Component({
  selector: 'app-matching-settings-page',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, DragDropModule, MatButtonModule, MatCheckboxModule, MatTooltipModule,
    MatProgressBarModule, TypeGroupEditorComponent, MatchingPreviewPanelComponent],
  template: `
    <div class="flex flex-col h-full bg-gray-50">
      <div class="px-6 pt-4 pb-2 flex flex-wrap items-center gap-2">
        <button mat-button routerLink="/data-matching">← Data matching</button>
        <h1 class="text-xl font-semibold">Matching settings</h1>
        <span class="text-xs px-2 py-0.5 rounded-full" [ngClass]="configurationOrigin === 'PROJECT' ? 'bg-blue-100 text-blue-700' : 'bg-gray-200 text-gray-700'">
          {{ configurationOrigin === 'PROJECT' ? 'project configuration' : configurationOrigin === 'IMPORT' ? 'imported, not saved' : 'default configuration' }}
        </span>
        <span *ngIf="hasUnsavedChanges" class="text-xs text-amber-700">● unsaved changes</span>
        <span class="flex-1"></span>
        <button mat-flat-button color="primary" [disabled]="!editedConfiguration || !hasUnsavedChanges || hasValidationErrors || isSaving" (click)="saveConfiguration()"
                [matTooltip]="hasValidationErrors ? 'Fix the errors first' : ''">Save</button>
        <button mat-stroked-button [disabled]="!hasUnsavedChanges" (click)="discardUnsavedChanges()">Discard</button>
        <button mat-stroked-button (click)="confirmAndResetToDefaultConfiguration()">Reset to default…</button>
        <button mat-stroked-button (click)="configurationFileInput.click()">Import…</button>
        <button mat-stroked-button (click)="downloadConfigurationFile()">Export</button>
        <input #configurationFileInput type="file" accept=".json,application/json" class="hidden" (change)="onConfigurationFileChosen($event)">
        <div class="ml-2 inline-flex rounded-lg border overflow-hidden text-sm border-gray-200">
          <button class="px-3 py-1" [ngClass]="editorView === 'form' ? 'bg-blue-600 text-white' : 'bg-white'" (click)="showEditorView('form')">Form</button>
          <button class="px-3 py-1" [ngClass]="editorView === 'json' ? 'bg-blue-600 text-white' : 'bg-white'" (click)="showEditorView('json')">JSON</button>
        </div>
      </div>
      <mat-progress-bar *ngIf="isLoading || isSaving" mode="indeterminate"></mat-progress-bar>
      <div *ngIf="loadErrorMessage" class="mx-6 p-3 rounded bg-red-50 text-red-700 text-sm">{{ loadErrorMessage }}</div>

      <ng-container *ngIf="editedConfiguration">
        <!-- JSON view -->
        <div *ngIf="editorView === 'json'" class="flex-1 flex flex-col px-6 pb-4 overflow-hidden">
          <textarea class="flex-1 w-full font-mono text-xs p-3 border rounded-lg bg-white border-gray-200" spellcheck="false"
                    [(ngModel)]="configurationJsonText"></textarea>
          <div class="flex items-center gap-2 mt-2">
            <button mat-flat-button color="primary" (click)="loadConfigurationJsonText()">Apply to form</button>
            <span class="text-xs text-gray-500">CURIEs, the short notebook form (a concept as a list of predicates) and missing ids are accepted.</span>
            <span *ngIf="configurationJsonError" class="text-sm text-red-700">{{ configurationJsonError }}</span>
          </div>
        </div>

        <!-- form view -->
        <div *ngIf="editorView === 'form'" class="flex flex-1 overflow-hidden gap-4 px-6 pb-2">
          <aside class="w-72 flex flex-col gap-4 overflow-y-auto">
            <div class="bg-white rounded-xl border p-3 space-y-2 text-sm border-gray-200">
              <div class="text-xs uppercase tracking-wide text-gray-500">Global defaults</div>
              <label class="flex items-center justify-between gap-2"
                     matTooltip="A pair is proposed when its score reaches this value (0–1).">
                Threshold
                <input type="number" min="0" max="1" step="0.05" class="w-20 px-1 border rounded border-gray-200" [(ngModel)]="editedConfiguration.defaults.threshold" (ngModelChange)="markEditedAndRevalidate()">
              </label>
              <label class="flex items-center justify-between gap-2"
                     matTooltip="The total weight of the properties that must be comparable before a pair can be proposed. Prevents a match on a single minor property.">
                Min. evidence
                <input type="number" min="0" step="0.5" class="w-20 px-1 border rounded border-gray-200" [(ngModel)]="editedConfiguration.defaults.minimumComparedWeight" (ngModelChange)="markEditedAndRevalidate()">
              </label>
              <label class="flex items-center justify-between gap-2" matTooltip="Each entity keeps only its best proposals.">
                Proposals / entity
                <input type="number" min="1" max="50" step="1" class="w-20 px-1 border rounded border-gray-200" [(ngModel)]="editedConfiguration.defaults.maxProposalsPerEntity" (ngModelChange)="markEditedAndRevalidate()">
              </label>
              <label class="flex items-center justify-between gap-2"
                     matTooltip="Above this number of possible pairs in a group, only entities sharing a blocking key are compared.">
                Blocking above
                <input type="number" min="0" step="10000" class="w-24 px-1 border rounded border-gray-200" [(ngModel)]="editedConfiguration.defaults.blockingMinimumPairs" (ngModelChange)="markEditedAndRevalidate()">
              </label>
              <mat-checkbox [(ngModel)]="editedConfiguration.defaults.compareUntypedEntities" (ngModelChange)="markEditedAndRevalidate()">Compare untyped entities</mat-checkbox>
              <mat-checkbox [(ngModel)]="editedConfiguration.defaults.includeSubclasses" (ngModelChange)="markEditedAndRevalidate()">Include subclasses</mat-checkbox>
              <p *ngFor="let issue of validationErrorsAtPath('defaults')" class="text-xs text-red-700">✕ {{ issue.path }}: {{ issue.message }}</p>
            </div>

            <div class="bg-white rounded-xl border p-3 text-sm border-gray-200">
              <div class="flex items-center mb-2">
                <div class="text-xs uppercase tracking-wide text-gray-500">Type groups</div>
                <span class="flex-1"></span>
                <button class="text-blue-700 text-sm" (click)="addTypeGroup()">+ New</button>
              </div>
              <div cdkDropList (cdkDropListDropped)="moveDraggedTypeGroup($event)" class="space-y-1">
                <div *ngFor="let typeGroup of editedConfiguration.typeGroups; let typeGroupIndex = index" cdkDrag
                     class="flex items-center gap-1 px-2 py-1.5 rounded cursor-pointer border"
                     [ngClass]="typeGroupIndex === selectedTypeGroupIndex ? 'bg-blue-50 border-blue-300' : 'bg-white border-transparent hover:bg-gray-50'"
                     (click)="selectedTypeGroupIndex = typeGroupIndex">
                  <span cdkDragHandle class="text-gray-400 cursor-move" matTooltip="Drag to reorder: the order breaks ties">⋮⋮</span>
                  <span class="flex-1 truncate">{{ typeGroup.label || '(no label)' }}</span>
                  <span class="text-xs text-gray-400">{{ conceptCountOf(typeGroup) }}</span>
                  <span *ngIf="typeGroupHasIssueOfSeverity(typeGroupIndex, 'error')" class="text-red-600 text-xs">✕</span>
                  <span *ngIf="!typeGroupHasIssueOfSeverity(typeGroupIndex, 'error') && typeGroupHasIssueOfSeverity(typeGroupIndex, 'warning')" class="text-amber-600 text-xs">⚠</span>
                </div>
              </div>
              <p class="text-xs text-gray-500 mt-2">The order breaks ties between equally specific groups.</p>
            </div>
            <div class="text-xs">
              <span [ngClass]="hasValidationErrors ? 'text-red-700' : 'text-gray-500'">{{ validationReport.errors.length }} error(s)</span> ·
              <span class="text-gray-500">{{ validationReport.warnings.length - unusedPredicateCount }} warning(s)</span>
              <span *ngIf="unusedPredicateCount" class="text-gray-400"
                    matTooltip="Predicates of the configuration that the project's data never uses; they are greyed in the lists">
                · {{ unusedPredicateCount }} unused predicate(s)</span>
            </div>
          </aside>

          <section class="flex-1 overflow-y-auto bg-white rounded-xl border p-4 border-gray-200">
            <ng-container *ngIf="selectedTypeGroup as typeGroup; else noTypeGroup">
              <div class="flex items-center mb-3">
                <h2 class="text-lg font-semibold flex-1">{{ typeGroup.label || 'New group' }}</h2>
                <button mat-button (click)="duplicateTypeGroup(selectedTypeGroupIndex)">Duplicate</button>
                <button mat-button color="warn" (click)="confirmAndDeleteTypeGroup(selectedTypeGroupIndex)">Delete</button>
              </div>
              <app-type-group-editor [typeGroup]="typeGroup" [defaults]="editedConfiguration.defaults" [prefixes]="editedConfiguration.prefixes"
                                         [includeSubclasses]="editedConfiguration.defaults.includeSubclasses"
                                         [typeCandidates]="typeCandidates" [isTypeGroupIdLocked]="idsOfTypeGroupsInSavedProjectConfiguration.has(typeGroup.id)"
                                         [issuesOfTypeGroup]="issuesOfTypeGroup(selectedTypeGroupIndex)" (typeGroupEdited)="markEditedAndRevalidate()">
              </app-type-group-editor>
            </ng-container>
            <ng-template #noTypeGroup><p class="text-sm text-gray-500">Select or create a type group.</p></ng-template>
          </section>
        </div>

        <div class="mx-6 mb-4 p-3 bg-white rounded-xl border border-gray-200">
          <app-matching-preview-panel [configurationToPreview]="editedConfiguration" [dataSourceShortNames]="dataSourceShortNames"></app-matching-preview-panel>
        </div>
      </ng-container>
    </div>
  `
})
export class MatchingSettingsPageComponent implements OnInit, OnDestroy {
  @ViewChild('configurationFileInput') configurationFileInput!: ElementRef<HTMLInputElement>;

  editedConfiguration: MatchingConfiguration | null = null;
  configurationOrigin: ConfigurationOrigin = 'DEFAULT';
  validationReport: ValidationReport = { errors: [], warnings: [] };
  typeCandidates: TypeCandidate[] = [];
  dataSourceShortNames: string[] = [];
  idsOfTypeGroupsInSavedProjectConfiguration = new Set<string>();
  selectedTypeGroupIndex = 0;
  editorView: 'form' | 'json' = 'form';
  configurationJsonText = '';
  configurationJsonError: string | null = null;
  isLoading = false;
  isSaving = false;
  loadErrorMessage: string | null = null;
  private savedConfigurationJson = '';
  private validationRequested$ = new Subject<void>();
  private destroy$ = new Subject<void>();

  constructor(private matchingSettingsHttpService: MatchingSettingsHttpService,
              private matchingHttpService: MatchingHttpService,
              private matDialog: MatDialog,
              private snackBar: MatSnackBar) {}

  ngOnInit(): void {
    this.validationRequested$.pipe(
      debounceTime(500),
      switchMap(() => this.editedConfiguration
        ? this.matchingSettingsHttpService.validateConfiguration(this.editedConfiguration).pipe(catchError(() => of(null)))
        : of(null)),
      takeUntil(this.destroy$)
    ).subscribe(validationReport => { if (validationReport) this.validationReport = validationReport; });
    this.loadConfiguration();
    this.matchingSettingsHttpService.getTypeCandidates().subscribe({
      next: typeCandidates => this.typeCandidates = typeCandidates,
      error: () => this.typeCandidates = []
    });
    this.matchingHttpService.getMatchingOverview().subscribe({
      next: overview => this.dataSourceShortNames = overview.dataSources.map(dataSourceSummary => dataSourceSummary.shortName),
      error: () => this.dataSourceShortNames = []
    });
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get hasUnsavedChanges(): boolean {
    return !!this.editedConfiguration && JSON.stringify(this.editedConfiguration) !== this.savedConfigurationJson;
  }

  get unusedPredicateCount(): number {
    return this.validationReport.warnings.filter(warning => warning.code === 'UNUSED_PREDICATE').length;
  }

  get hasValidationErrors(): boolean {
    return this.validationReport.errors.length > 0;
  }

  get selectedTypeGroup(): TypeGroup | null {
    return this.editedConfiguration?.typeGroups[this.selectedTypeGroupIndex] ?? null;
  }

  /** Used by the route guard. */
  canLeave(): Observable<boolean> {
    if (!this.hasUnsavedChanges) return of(true);
    return this.askConfirmation('Leave the settings?', 'Your changes are not saved and will be lost.', 'Leave');
  }

  private loadConfiguration(): void {
    this.isLoading = true;
    this.matchingSettingsHttpService.getConfiguration().subscribe({
      next: configurationEnvelope => {
        this.showConfigurationEnvelope(configurationEnvelope, true);
        this.isLoading = false;
      },
      error: err => {
        this.loadErrorMessage = backendErrorMessageOf(err, 'Cannot load the matching configuration.');
        this.isLoading = false;
      }
    });
  }

  private showConfigurationEnvelope(configurationEnvelope: MatchingConfigurationEnvelope, isSavedConfiguration: boolean): void {
    this.editedConfiguration = configurationEnvelope.configuration;
    this.configurationOrigin = configurationEnvelope.origin;
    this.validationReport = configurationEnvelope.validation;
    if (isSavedConfiguration) {
      this.savedConfigurationJson = JSON.stringify(configurationEnvelope.configuration);
      this.idsOfTypeGroupsInSavedProjectConfiguration = new Set(configurationEnvelope.origin === 'PROJECT'
        ? configurationEnvelope.configuration.typeGroups.map(typeGroup => typeGroup.id) : []);
    }
    this.selectedTypeGroupIndex = Math.min(this.selectedTypeGroupIndex, Math.max(0, configurationEnvelope.configuration.typeGroups.length - 1));
    this.configurationJsonText = this.configurationJsonWithCuries(configurationEnvelope.configuration);
  }

  markEditedAndRevalidate(): void {
    this.validationRequested$.next();
  }

  // =========================
  //  Type groups
  // =========================

  conceptCountOf(typeGroup: TypeGroup): number {
    return Object.keys(typeGroup.concepts ?? {}).length;
  }

  addTypeGroup(): void {
    if (!this.editedConfiguration) return;
    let groupNumber = 1;
    const typeGroupIds = new Set(this.editedConfiguration.typeGroups.map(typeGroup => typeGroup.id));
    while (typeGroupIds.has('group-' + groupNumber)) groupNumber++;
    this.editedConfiguration.typeGroups.push({
      id: 'group-' + groupNumber, label: 'New group', note: null, equivalentTypes: [], threshold: null,
      minimumComparedWeight: null, requiredConcepts: ['name'],
      concepts: { name: { predicates: [], comparator: 'name', weight: 3, blocking: true, options: {} } }
    });
    this.selectedTypeGroupIndex = this.editedConfiguration.typeGroups.length - 1;
    this.markEditedAndRevalidate();
  }

  duplicateTypeGroup(typeGroupIndex: number): void {
    if (!this.editedConfiguration) return;
    const copy: TypeGroup = JSON.parse(JSON.stringify(this.editedConfiguration.typeGroups[typeGroupIndex]));
    const typeGroupIds = new Set(this.editedConfiguration.typeGroups.map(typeGroup => typeGroup.id));
    let copyId = copy.id + '-copy';
    for (let copyNumber = 2; typeGroupIds.has(copyId); copyNumber++) copyId = `${copy.id}-copy-${copyNumber}`;
    copy.id = copyId;
    copy.label = copy.label + ' (copy)';
    this.editedConfiguration.typeGroups.splice(typeGroupIndex + 1, 0, copy);
    this.selectedTypeGroupIndex = typeGroupIndex + 1;
    this.markEditedAndRevalidate();
  }

  confirmAndDeleteTypeGroup(typeGroupIndex: number): void {
    const typeGroup = this.editedConfiguration?.typeGroups[typeGroupIndex];
    if (!typeGroup) return;
    const isReferenced = this.validationReport.warnings.some(warning => warning.code === 'REFERENCED_GROUP_REMOVED')
      || this.idsOfTypeGroupsInSavedProjectConfiguration.has(typeGroup.id);
    this.askConfirmation(`Delete the group "${typeGroup.label}"?`,
      isReferenced ? 'Stored links may refer to this group; they keep their decisions but lose their group.' : 'The group is removed when you save.',
      'Delete').subscribe(isConfirmed => {
      if (!isConfirmed || !this.editedConfiguration) return;
      this.editedConfiguration.typeGroups.splice(typeGroupIndex, 1);
      this.selectedTypeGroupIndex = Math.max(0, typeGroupIndex - 1);
      this.markEditedAndRevalidate();
    });
  }

  moveDraggedTypeGroup(dragDropEvent: CdkDragDrop<TypeGroup[]>): void {
    if (!this.editedConfiguration) return;
    moveItemInArray(this.editedConfiguration.typeGroups, dragDropEvent.previousIndex, dragDropEvent.currentIndex);
    this.selectedTypeGroupIndex = dragDropEvent.currentIndex;
    this.markEditedAndRevalidate();
  }

  // =========================
  //  Validation display
  // =========================

  validationErrorsAtPath(jsonPathPrefix: string): ValidationIssue[] {
    return this.validationReport.errors.filter(issue => issue.path.startsWith(jsonPathPrefix));
  }

  typeGroupHasIssueOfSeverity(typeGroupIndex: number, severity: 'error' | 'warning'): boolean {
    const issues = severity === 'error' ? this.validationReport.errors
      : this.validationReport.warnings.filter(warning => warning.code !== 'UNUSED_PREDICATE');
    return issues.some(issue => issue.path.startsWith(`typeGroups[${typeGroupIndex}]`));
  }

  issuesOfTypeGroup(typeGroupIndex: number) {
    const typeGroupPathPrefix = `typeGroups[${typeGroupIndex}]`;
    const pathRelativeToTypeGroup = (issuePath: string) => issuePath.substring(typeGroupPathPrefix.length).replace(/^\./, '') || 'group';
    return [
      ...this.validationReport.errors.filter(issue => issue.path.startsWith(typeGroupPathPrefix))
        .map(issue => ({ severity: 'error' as const, issue, relativePath: pathRelativeToTypeGroup(issue.path) })),
      ...this.validationReport.warnings.filter(issue => issue.path.startsWith(typeGroupPathPrefix))
        .map(issue => ({ severity: 'warning' as const, issue, relativePath: pathRelativeToTypeGroup(issue.path) }))
    ];
  }

  // =========================
  //  Save, reset, import, export, JSON
  // =========================

  saveConfiguration(): void {
    if (!this.editedConfiguration) return;
    this.isSaving = true;
    const savedConfigurationJsonBefore = this.savedConfigurationJson;
    this.matchingSettingsHttpService.saveConfiguration(this.editedConfiguration).subscribe({
      next: configurationEnvelope => {
        this.isSaving = false;
        const hasConfigurationChanged = savedConfigurationJsonBefore !== JSON.stringify(configurationEnvelope.configuration);
        this.showConfigurationEnvelope(configurationEnvelope, true);
        this.snackBar.open(hasConfigurationChanged ? 'Saved. Proposals computed with the previous settings are now out of date: rerun them in Data matching.'
          : 'Saved.', 'Close', { duration: 6000 });
      },
      error: err => {
        this.isSaving = false;
        if (err?.error?.validation) this.validationReport = err.error.validation;
        this.snackBar.open(backendErrorMessageOf(err, 'Cannot save the matching configuration.'), 'Close', { duration: 8000 });
      }
    });
  }

  discardUnsavedChanges(): void {
    if (!this.editedConfiguration) return;
    this.editedConfiguration = JSON.parse(this.savedConfigurationJson);
    this.configurationJsonText = this.configurationJsonWithCuries(this.editedConfiguration!);
    this.markEditedAndRevalidate();
  }

  confirmAndResetToDefaultConfiguration(): void {
    this.askConfirmation('Reset to the default configuration?',
      "The project's matching settings are deleted and the bundled default applies again. Your link decisions are kept.",
      'Reset').subscribe(isConfirmed => {
      if (!isConfirmed) return;
      this.matchingSettingsHttpService.resetConfigurationToDefault().subscribe({
        next: configurationEnvelope => {
          this.showConfigurationEnvelope(configurationEnvelope, true);
          this.snackBar.open('The default configuration applies.', 'Close', { duration: 4000 });
        },
        error: err => this.snackBar.open(backendErrorMessageOf(err, 'Cannot reset the matching configuration.'), 'Close', { duration: 8000 })
      });
    });
  }

  downloadConfigurationFile(): void {
    this.matchingSettingsHttpService.exportConfigurationFile().subscribe({
      next: blob => {
        const blobUrl = URL.createObjectURL(blob);
        const downloadLink = document.createElement('a');
        downloadLink.href = blobUrl;
        downloadLink.download = 'matching-configuration.json';
        downloadLink.click();
        URL.revokeObjectURL(blobUrl);
      },
      error: err => this.snackBar.open(backendErrorMessageOf(err, 'Cannot export the matching configuration.'), 'Close', { duration: 8000 })
    });
  }

  onConfigurationFileChosen(fileChangeEvent: Event): void {
    const fileInput = fileChangeEvent.target as HTMLInputElement;
    const configurationFile = fileInput.files?.[0];
    fileInput.value = '';
    if (!configurationFile) return;
    this.parseConfigurationIntoEditor(configurationFile);
  }

  showEditorView(editorView: 'form' | 'json'): void {
    if (editorView === 'json' && this.editedConfiguration) this.configurationJsonText = this.configurationJsonWithCuries(this.editedConfiguration);
    this.configurationJsonError = null;
    this.editorView = editorView;
  }

  /** The JSON text goes through the backend parser, which accepts every form the file may have. */
  loadConfigurationJsonText(): void {
    try {
      JSON.parse(this.configurationJsonText);
    } catch (parseError) {
      this.configurationJsonError = 'Not valid JSON: ' + (parseError as Error).message;
      return;
    }
    this.parseConfigurationIntoEditor(new File([this.configurationJsonText], 'configuration.json', { type: 'application/json' }), true);
  }

  private parseConfigurationIntoEditor(configurationFile: File, comesFromJsonView = false): void {
    this.matchingSettingsHttpService.parseConfigurationFile(configurationFile).subscribe({
      next: configurationEnvelope => {
        const configurationOriginBefore = this.configurationOrigin;
        this.showConfigurationEnvelope(configurationEnvelope, false);
        if (comesFromJsonView) this.configurationOrigin = configurationOriginBefore;
        this.configurationJsonError = null;
        if (comesFromJsonView) this.editorView = 'form';
        this.snackBar.open(configurationEnvelope.validation.errors.length
          ? `Loaded with ${configurationEnvelope.validation.errors.length} error(s) to fix before saving.`
          : 'Loaded into the editor; save to apply it.', 'Close', { duration: 5000 });
      },
      error: err => {
        this.configurationJsonError = backendErrorMessageOf(err, 'Cannot read the matching configuration file.');
        this.snackBar.open(this.configurationJsonError, 'Close', { duration: 8000 });
      }
    });
  }

  /** The configuration with CURIEs, as it is written in the project file. */
  private configurationJsonWithCuries(configuration: MatchingConfiguration): string {
    const copy: MatchingConfiguration = JSON.parse(JSON.stringify(configuration));
    for (const typeGroup of copy.typeGroups) {
      typeGroup.equivalentTypes = typeGroup.equivalentTypes.map(typeIri => compactIri(typeIri, copy.prefixes));
      for (const concept of Object.values(typeGroup.concepts)) {
        concept.predicates = concept.predicates.map(predicateIri => compactIri(predicateIri, copy.prefixes));
      }
    }
    return JSON.stringify(copy, null, 2);
  }

  private askConfirmation(title: string, message: string, confirmLabel: string): Observable<boolean> {
    return this.matDialog.open(ConfirmDialogComponent, { width: '460px', data: { title, message, confirmLabel } })
      .afterClosed().pipe(map(isConfirmed => !!isConfirmed));
  }
}
