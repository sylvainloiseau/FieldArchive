import { Component, OnInit, OnDestroy, ViewChild, ElementRef } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule, ReactiveFormsModule, FormBuilder, FormControl, FormGroup, Validators } from '@angular/forms';
import { Observable, Subject } from 'rxjs';
import { map, takeUntil } from 'rxjs/operators';
 
import { DataSourceHttpService } from '../../services/data-source-http.service';
import { DataSource, DataSourceFormValue, ExternalDataSourceToCreate, ImporterSettings } from '../../models/data-source.model';
import { ImporterHttpService } from '../../services/importer-http.service';
import { Importer, ImporterOption, ImporterCatalog, ImportResult, PluginProblem, RDF_FILE_IMPORTER_ID } from '../../models/importer.model';
 
// Angular Material Imports
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSelectModule } from '@angular/material/select';
import { MatIconModule } from '@angular/material/icon';
import { MatDialog, MatDialogModule } from '@angular/material/dialog';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { MatSnackBar, MatSnackBarModule } from '@angular/material/snack-bar';
import { MatChipsModule } from '@angular/material/chips';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Router } from '@angular/router';
import { DefinedFolder } from '../../models/defined-folder.model';
import { DefinedFolderInputComponent } from './defined-folder-input/defined-folder-input.component';
 
@Component({
  selector: 'app-data-sources-page',
  standalone: true,
  imports: [
    CommonModule,
    FormsModule,
    ReactiveFormsModule,
    MatButtonModule,
    MatFormFieldModule,
    MatInputModule,
    MatSelectModule,
    MatIconModule,
    MatDialogModule,
    MatSnackBarModule,
    MatChipsModule,
    MatTooltipModule,
    DefinedFolderInputComponent
  ],
  templateUrl: './data-sources-page.component.html'
})
export class DataSourcesPageComponent implements OnInit, OnDestroy {
  dataSources: DataSource[] = [];
  dataSourceInDetailPanel: DataSource | null = null;
  /** Whether the project has its internal data source (then only external sources can be created). */
  hasInternalDataSource = false;
  
  isDataSourceFormShown = false;
  isEditingExistingDataSource = false;

  shortNameOfEditedDataSource: string | null = null;
  
  dataSourceForm: FormGroup;
  private destroy$ = new Subject<void>();

  // Filters
  isFilterMenuShown = false;
  internalOrExternalFilter: 'ALL' | 'INTERNAL' | 'EXTERNAL' = 'ALL';
  importerLabelFilter: string = 'ALL';
  dataSourceSearchText: string = '';

  // Statistics
  isExportMenuShown = false;
  rdfFileForNewExternalSource: File | null = null;

  // The source awaiting a file for re-import, set while the picker is open.
  private dataSourceAwaitingReimportFile: DataSource | null = null;

  /** Accepted by the RDF file pickers: every format the backend parses, chosen by extension. */
  readonly acceptedRdfFileExtensions = '.ttl,.turtle,.rdf,.xml,.owl,.nt,.nq,.trig,.trix,.n3,.jsonld,.rj,.brf';

  // Importers (GET /importers): "Sync with an RDF file" and the plugins
  importersAndPluginProblems: ImporterCatalog | null = null;
  /** The edited source's stored importer when no plugin has it (the drop-down is then disabled). */
  storedImporterWithoutPlugin: string | null = null;
  /** The last import run from the open form, with its warnings. */
  importResultOfFormSync: ImportResult | null = null;
  areImportResultWarningsShown = false;
  readonly canUseElectronDialogs = !!window.electronAPI;

  // Three distinct hidden inputs: a single #fileInput ref used to resolve to whichever
  // came first in the template (the .json one), so the wrong picker opened.
  @ViewChild('newSourceRdfFileInput') newSourceRdfFileInput!: ElementRef<HTMLInputElement>;
  @ViewChild('dataSourcesConfigurationFileInput') dataSourcesConfigurationFileInput!: ElementRef<HTMLInputElement>;
  @ViewChild('reimportRdfFileInput') reimportRdfFileInput!: ElementRef<HTMLInputElement>;

  constructor(
    private dataSourceHttpService: DataSourceHttpService,
    private importerHttpService: ImporterHttpService,
    private formBuilder: FormBuilder,
    private snackBar: MatSnackBar,
    private matDialog: MatDialog,
    public router:Router
  ) {
    // The form
    this.dataSourceForm = this.formBuilder.group({
      shortName: ['', [
        Validators.required, 
        Validators.pattern(/^[a-zA-Z0-9_-]+$/)
      ]],
      displayName: ['', Validators.required],
      description: [''],
      dataSourceKind: ['INTERNAL', Validators.required],
      sourceLocation: [''],
      definedFolderIri: [''],
      importerId: [RDF_FILE_IMPORTER_ID],
      importBaseIri: [''],
      importerOptions: new FormGroup<Record<string, FormControl>>({})
    });
    this.dataSourceForm.get('importerId')!.valueChanges
      .pipe(takeUntil(this.destroy$))
      .subscribe(id => this.buildImporterOptionControls(id));
  }

  // ===== Importers =====

  private loadImporters(): void {
    this.importerHttpService.getImporterCatalog().pipe(takeUntil(this.destroy$)).subscribe({
      next: importerCatalog => {
        this.importersAndPluginProblems = importerCatalog;
        this.buildImporterOptionControls(this.dataSourceForm.get('importerId')!.value);
      },
      error: err => console.error('Cannot load the importers', err)
    });
  }

  /** The importers offered in the drop-down: the plugins, then "Sync with an RDF file". */
  importersOfferedInDropDown(): Importer[] {
    return this.importersAndPluginProblems?.importers ?? [];
  }

  /** The importer selected in the form (undefined while the stored one has no plugin). */
  importerChosenInForm(): Importer | undefined {
    const id = this.dataSourceForm.get('importerId')?.value;
    return this.importersOfferedInDropDown().find(i => i.id === id);
  }

  isPluginChosenInForm(): boolean {
    const importer = this.importerChosenInForm();
    return !!importer && importer.id !== RDF_FILE_IMPORTER_ID;
  }

  /** The chosen plugin reads a defined folder of the project, chosen in a list instead of a path. */
  isDefinedFolderRequiredByChosenImporter(): boolean {
    return this.importerChosenInForm()?.isDefinedFolderRequired ?? false;
  }

  /** The path of a source imported before it had a defined folder. */
  recordedPathWithoutDefinedFolder(): string | null {
    const source = this.editedExternalDataSource();
    return source && !source.definedFolderIri && source.importerId === this.importerChosenInForm()?.id ? source.sourceLocation ?? null : null;
  }

  /** When editing, offers to import the folder right away, as for another path. */
  onDefinedFolderChosen(definedFolder: DefinedFolder): void {
    this.dataSourceForm.patchValue({ definedFolderIri: definedFolder.iri });
    const source = this.editedExternalDataSource();
    if (source) this.confirmReimportFromForm(source, definedFolder.rootPath ?? definedFolder.name);
  }

  onDefinedFolderRecognised(definedFolder: DefinedFolder): void {
    this.dataSourceForm.patchValue({ definedFolderIri: definedFolder.iri });
  }

  /** The Import button beside the folder, when editing. */
  importChosenDefinedFolder(definedFolder: DefinedFolder | undefined): void {
    const source = this.editedExternalDataSource();
    if (source && definedFolder) this.confirmReimportFromForm(source, definedFolder.rootPath ?? definedFolder.name);
  }

  /** Re-imports with the importer, the options and the defined folder of the form. */
  private confirmReimportFromForm(dataSource: DataSource, readFrom: string, sourceLocation?: string): void {
    this.confirmReimport(dataSource, readFrom).subscribe(isConfirmed => {
      if (isConfirmed) this.synchronizeExternalDataSource(dataSource, undefined, sourceLocation, this.importerSettingsFromForm());
    });
  }

  sourceLocationFieldLabel(): string {
    switch (this.importerChosenInForm()?.inputKind) {
      case 'DIRECTORY': return 'Directory path (on the machine running FieldArchive)';
      case 'FILE_OR_DIRECTORY': return 'File or directory path (on the machine running FieldArchive)';
      default: return 'File path (on the machine running FieldArchive)';
    }
  }

  chosenImporterReadsDirectory(): boolean {
    const kind = this.importerChosenInForm()?.inputKind;
    return kind === 'DIRECTORY' || kind === 'FILE_OR_DIRECTORY';
  }

  chosenImporterReadsFile(): boolean {
    return this.importerChosenInForm()?.inputKind !== 'DIRECTORY';
  }

  get importerOptionsFormGroup(): FormGroup {
    return this.dataSourceForm.get('importerOptions') as FormGroup;
  }

  /** Options whose default is true/false are shown as checkboxes. */
  isCheckboxImporterOption(option: ImporterOption): boolean {
    return option.defaultValue === 'true' || option.defaultValue === 'false';
  }

  /** One control per option of the selected plugin, filled with the edited source's values. */
  private buildImporterOptionControls(importerId: string): void {
    const group = this.importerOptionsFormGroup;
    Object.keys(group.controls).forEach(name => group.removeControl(name));
    const importer = this.importersOfferedInDropDown().find(i => i.id === importerId);
    if (!importer) return;
    const edited = this.editedExternalDataSource();
    const stored = edited && edited.importerId === importerId ? edited.importerOptions ?? {} : {};
    for (const option of importer.optionDefinitions) {
      const value = stored[option.name];
      group.addControl(option.name, new FormControl(this.isCheckboxImporterOption(option)
        ? (value ?? option.defaultValue) === 'true'
        : value ?? ''));
    }
  }

  /** The importer part of the form, for the backend. */
  importerSettingsFromForm(): ImporterSettings {
    const chosenImporterId = this.storedImporterWithoutPlugin ?? this.dataSourceForm.get('importerId')!.value ?? RDF_FILE_IMPORTER_ID;
    if (!this.isPluginChosenInForm()) {
      return { importerId: chosenImporterId };
    }
    const options: Record<string, string> = {};
    for (const option of this.importerChosenInForm()!.optionDefinitions) {
      const value = this.importerOptionsFormGroup.get(option.name)?.value;
      if (typeof value === 'boolean') options[option.name] = String(value);
      else if (value != null && String(value).trim() !== '') options[option.name] = String(value).trim();
    }
    const definedFolderIri = this.dataSourceForm.get('definedFolderIri')!.value;
    return {
      importerId: chosenImporterId,
      ...(this.isDefinedFolderRequiredByChosenImporter() && definedFolderIri ? { definedFolderIri } : {}),
      importerOptions: options,
      importBaseIri: (this.dataSourceForm.get('importBaseIri')!.value || '').trim()
    };
  }

  /** The base IRI the plugin would use if the form were imported now. */
  baseIriUsedByNextImport(): string {
    const typed = (this.dataSourceForm.get('importBaseIri')?.value || '').trim();
    return typed || this.editedExternalDataSource()?.importBaseIri || this.editedExternalDataSource()?.defaultImportBaseIri || '';
  }

  /** True when an already imported source would get another base IRI: every entity would be renamed. */
  isBaseIriChangedAfterFirstImport(): boolean {
    const source = this.editedExternalDataSource();
    if (!source?.lastImport || !source.importBaseIri || !this.isPluginChosenInForm()) return false;
    const typed = (this.dataSourceForm.get('importBaseIri')?.value || '').trim();
    return typed !== '' && typed !== source.importBaseIri;
  }

  userPluginDirectory(): string | null {
    return this.importersAndPluginProblems?.pluginDirectories.userPluginDirectory ?? null;
  }

  pluginProblemsThatAreErrors(): PluginProblem[] {
    return (this.importersAndPluginProblems?.pluginProblems ?? []).filter(pluginProblem => pluginProblem.isError);
  }

  fileNameOfPath(path: string): string {
    return path.split(/[\\/]/).pop() || path;
  }

  async openPluginDirectory(): Promise<void> {
    const dir = this.userPluginDirectory();
    if (!dir) {
      this.showSnackbar('The plugin directory is unknown (FIELD_ARCHIVE_DATA is not set).', 'error');
      return;
    }
    const showDirectoryInFileManager = window.electronAPI?.showDirectoryInFileManager;
    if (!showDirectoryInFileManager) {
      this.copyToClipboard(dir);
      this.showSnackbar(`Plugin directory (copied): ${dir}`, 'info');
      return;
    }
    const error = await showDirectoryInFileManager(dir);
    if (error) this.showSnackbar(error, 'error');
  }

  /** Scans the plugin directories again; a plugin dropped there becomes available. */
  rescanPluginDirectories(): void {
    this.importerHttpService.rescanPluginDirectories().pipe(takeUntil(this.destroy$)).subscribe({
      next: importerCatalog => {
        this.importersAndPluginProblems = importerCatalog;
        const found = this.storedImporterWithoutPlugin
          ? importerCatalog.importers.find(i => i.id.toLowerCase() === this.storedImporterWithoutPlugin!.toLowerCase())
          : undefined;
        if (found) {
          this.storedImporterWithoutPlugin = null;
          const control = this.dataSourceForm.get('importerId')!;
          control.enable();
          control.setValue(found.id);
          this.showSnackbar(`Plugin "${found.id}" found.`, 'success');
        } else {
          this.buildImporterOptionControls(this.dataSourceForm.get('importerId')!.value);
          this.showSnackbar(`${importerCatalog.importers.length - 1} plugin(s) loaded.`, 'info');
        }
        this.loadDataSources();
      },
      error: err => this.showSnackbar(`Error: ${err.message}`, 'error')
    });
  }

  /** Replaces the stored importer without plugin by "Sync with an RDF file" (saved by Update or Import). */
  turnToRawRdf(): void {
    this.storedImporterWithoutPlugin = null;
    const control = this.dataSourceForm.get('importerId')!;
    control.enable();
    control.setValue(RDF_FILE_IMPORTER_ID);
  }

  /** Picks the path a plugin reads (Electron dialogs); when editing, offers to import it right away. */
  async chooseSourceLocationWithElectron(kind: 'file' | 'directory'): Promise<void> {
    const electronBridge = window.electronAPI;
    const chosenPath = kind === 'directory' ? await electronBridge?.chooseDirectoryPath?.() : await electronBridge?.chooseFilePath();
    if (!chosenPath) return;
    this.dataSourceForm.patchValue({ sourceLocation: chosenPath });
    const source = this.editedExternalDataSource();
    if (source) this.confirmReimportFromForm(source, chosenPath, chosenPath);
  }

  /**
   * The form's Import button. Editing an external source with a path in the field: re-import the
   * file at that path, replacing the source's data. Otherwise: pick a file (uploaded on creation,
   * re-imported right away when editing).
   */
  onDataSourceFormImportButton(): void {
    if (this.storedImporterWithoutPlugin) return;
    const source = this.editedExternalDataSource();
    const path = (this.dataSourceForm.get('sourceLocation')?.value || '').trim();
    if (source && path) {
      this.confirmReimportFromForm(source, path, path);
      return;
    }
    if (this.isPluginChosenInForm()) {
      // A plugin reads a path: choose it (desktop app), or type it
      if (this.canUseElectronDialogs) {
        this.chooseSourceLocationWithElectron(this.chosenImporterReadsDirectory() ? 'directory' : 'file');
      } else {
        this.showSnackbar(`Type the path of the ${this.chosenImporterReadsDirectory() ? 'directory' : 'file'} to import.`, 'info');
      }
      return;
    }
    this.newSourceRdfFileInput.nativeElement.value = ''; // reset so re-selecting the same file still fires 'change'
    this.newSourceRdfFileInput.nativeElement.click();
  }

  /** The external source open in the edit form, if any. */
  editedExternalDataSource(): DataSource | null {
    if (!this.isEditingExistingDataSource || !this.shortNameOfEditedDataSource || !this.isExternalSourceChosenInForm()) return null;
    return this.dataSources.find(d => d.shortName === this.shortNameOfEditedDataSource) ?? null;
  }

  onNewSourceRdfFileChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];

    if (!file) return;

    this.rdfFileForNewExternalSource = file;

    // A browser never exposes an absolute path; Electron does, through the preload bridge.
    // Leave whatever the user typed in place when no path comes back.
    const path = this.absolutePathOfFileFromElectron(file);
    if (path) {
      this.dataSourceForm.patchValue({ sourceLocation: path });
    }

    // Editing: the picked file replaces the source's data now (Save only updates the metadata).
    const source = this.editedExternalDataSource();
    if (source) {
      this.confirmReimport(source, file.name).subscribe(isConfirmed => {
        if (isConfirmed) this.synchronizeExternalDataSource(source, file, path, this.importerSettingsFromForm());
      });
    }
  }

  /** Absolute path of a picked file, when running inside Electron. */
  private absolutePathOfFileFromElectron(file: File): string | undefined {
    return window.electronAPI?.getPathForFile?.(file) || undefined;
  }

  onDataSourcesConfigurationFileChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    if (!input.files?.[0]) return;
    input.value = '';
    this.showSnackbar('Configuration import is not available yet.', 'info');
  }
 
  ngOnInit(): void {
    // this.setupConditionalValidation();
    
    this.loadDataSources();
    this.loadImporters();

    this.dataSourceHttpService.dataSources$
      .pipe(takeUntil(this.destroy$))
      .subscribe(sources => {
        this.dataSources = sources;
        this.hasInternalDataSource = sources.some(dataSource => dataSource.dataSourceKind === 'INTERNAL');
      });
  }
 
  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }
 
 
  loadDataSources(): void {
    this.dataSourceHttpService.reloadDataSources()
      .pipe(takeUntil(this.destroy$))
      .subscribe({
        next: (sources) => {
          this.dataSources = sources;
        this.hasInternalDataSource = sources.some(dataSource => dataSource.dataSourceKind === 'INTERNAL');
        },
        error: (error) => {
          this.showSnackbar('Could not load the data sources', 'error');
          console.error('Error:', error);
        }
      });
  }
 
  openDataSourceFormToCreate(): void {
    this.isDataSourceFormShown = true;
    this.isEditingExistingDataSource = false;
    this.shortNameOfEditedDataSource = null;
    this.dataSourceInDetailPanel = null;
    this.resetImporterPartOfForm();
 
    // The default kind, given the constraint
    if (this.hasInternalDataSource) {
      this.dataSourceForm.reset({ dataSourceKind: 'EXTERNAL', importerId: RDF_FILE_IMPORTER_ID });
    } else {
      this.dataSourceForm.reset({ dataSourceKind: 'INTERNAL', importerId: RDF_FILE_IMPORTER_ID });
    }
  }
 
  openDataSourceFormToEdit(dataSource: DataSource): void {
    // The *content* of an external source stays read-only, but its metadata — name,
    // description, and above all the file path used on re-import — must be editable.
    if (dataSource.dataSourceKind === 'EXTERNAL') {
      this.showSnackbar(
        'External data is read-only: you can edit the name, the description and what is imported only.',
        'info'
      );
    }

    this.isDataSourceFormShown = true;
    this.isEditingExistingDataSource = true;
    this.shortNameOfEditedDataSource = dataSource.shortName || null;
    this.resetImporterPartOfForm();

    // A stored importer without plugin: shown as is, drop-down disabled until a plugin is found
    // or the value is turned to raw RDF.
    this.storedImporterWithoutPlugin = dataSource.importerStatus === 'MISSING' ? dataSource.importerId ?? null : null;
    this.dataSourceForm.patchValue({
      shortName: dataSource.shortName,
      displayName: dataSource.displayName,
      description: dataSource.description,
      dataSourceKind: dataSource.dataSourceKind,
      // the path of a defined folder is not one to edit here, nor to give to another importer
      sourceLocation: dataSource.definedFolderIri ? '' : dataSource.sourceLocation || '',
      definedFolderIri: dataSource.definedFolderIri || '',
      importerId: dataSource.importerId || RDF_FILE_IMPORTER_ID,
      importBaseIri: dataSource.importBaseIri || ''
    });
    const importerControl = this.dataSourceForm.get('importerId')!;
    if (this.storedImporterWithoutPlugin) importerControl.disable(); else importerControl.enable();
  }

  private resetImporterPartOfForm(): void {
    this.storedImporterWithoutPlugin = null;
    this.importResultOfFormSync = null;
    this.areImportResultWarningsShown = false;
    this.rdfFileForNewExternalSource = null;
    this.dataSourceForm.get('importerId')?.enable();
  }
 
  closeDataSourceForm(): void {
    this.isDataSourceFormShown = false;
    this.isEditingExistingDataSource = false;
    this.shortNameOfEditedDataSource = null;
    this.resetImporterPartOfForm();
    this.dataSourceForm.reset({ dataSourceKind: 'INTERNAL', importerId: RDF_FILE_IMPORTER_ID });
  }
 
  submitDataSourceForm(): void {
    // Mark every field as "touched" to show the errors
    this.dataSourceForm.markAllAsTouched();
 
    if (this.dataSourceForm.valid) {
      const formValue = this.dataSourceForm.value;
      
      // The INTERNAL constraint
      if (formValue.dataSourceKind === 'INTERNAL' && this.hasInternalDataSource && !this.isEditingExistingDataSource) {
        this.showSnackbar('An internal data source already exists.', 'error');
        return;
      }
      
      // No path check here: an external source can be created from the uploaded bytes
      // alone. Without a path it simply is not syncable in one click (see reimportDataSourceFromList).

      if (this.isEditingExistingDataSource && this.shortNameOfEditedDataSource) {
        this.updateDataSourceFromForm(this.shortNameOfEditedDataSource, formValue,
          formValue.dataSourceKind === 'EXTERNAL' ? this.importerSettingsFromForm() : undefined);
      } else {
        this.createDataSourceFromForm(formValue);
      }
    } else {
      // Detailed error message
      const errors: string[] = [];
      
      if (this.dataSourceForm.get('shortName')?.invalid) {
        errors.push('Short name');
      }
      if (this.dataSourceForm.get('displayName')?.invalid) {
        errors.push('Display name');
      }
      // if (this.dataSourceForm.get('sourceLocation')?.invalid) {
      //   errors.push('File path');
      // }
      
      // const errorMessage = errors.length > 0 
      //   ? `Missing fields: ${errors.join(', ')}`
      //   : 'Please fill in all required fields';
      
      // this.showSnackbar(errorMessage, 'error');
    }
  }

  createDataSourceFromForm(dataSourceFormValue: DataSourceFormValue): void {

    if (dataSourceFormValue.dataSourceKind === 'INTERNAL') {

      const createObservable = this.dataSourceHttpService.createInternalDataSource(dataSourceFormValue);

      createObservable
        .pipe(takeUntil(this.destroy$))
        .subscribe({
          next: (created) => {
            this.showSnackbar(`Source created: ${created.graphIri}`, 'success');
            this.closeDataSourceForm();
          },
          error: (error) => {
            this.showSnackbar(`Error: ${error.message}`, 'error');
            console.error('Error:', error);
          }
        });
      return;
    }

    // External: imported from the uploaded file, else from the path (a plugin always reads a path)
    const path = (dataSourceFormValue.sourceLocation || '').trim();
    const file = this.isPluginChosenInForm() ? null : this.rdfFileForNewExternalSource;
    const isDefinedFolderRequired = this.isDefinedFolderRequiredByChosenImporter();
    if (isDefinedFolderRequired && !this.dataSourceForm.get('definedFolderIri')!.value) {
      this.showSnackbar('Choose the folder of the project to import.', 'error');
      return;
    }
    if (!isDefinedFolderRequired && !file && !path) {
      this.showSnackbar(this.isPluginChosenInForm()
        ? `Give the path of the ${this.chosenImporterReadsDirectory() ? 'directory' : 'file'} to import.`
        : 'Select the RDF file, or give its path.', 'error');
      return;
    }
    const externalData: ExternalDataSourceToCreate = {
      dataSourceFormValue: dataSourceFormValue,
      uploadedRdfFile: file,
      importerSettings: this.importerSettingsFromForm()
    };

    this.dataSourceHttpService.createExternalDataSourceAndImport(externalData)
      .pipe(takeUntil(this.destroy$))
      .subscribe({
        next: (result) => {
          this.showSnackbar(result
            ? `Source created: ${this.importResultSummary(result)}`
            : 'Source created', 'success');
          this.closeDataSourceForm();
        },
        error: (error) => {
          // Nothing was created: the form stays open to fix the input and submit again
          this.showSnackbar(`Error: ${error.message}`, 'error');
          console.error('Error:', error);
        }
      });
  }

  /** "1,234 statements imported (3 warnings)". */
  importResultSummary(result: ImportResult): string {
    const warnings = result.warnings?.length ?? 0;
    return `${result.importedTripleCount.toLocaleString()} statements imported`
      + (warnings ? ` (${warnings} warning${warnings > 1 ? 's' : ''})` : '');
  }
 
  updateDataSourceFromForm(dataSourceShortName: string, dataSourceFormValue: Partial<DataSource>, importerSettings?: ImporterSettings): void {
    this.dataSourceHttpService.updateDataSource(dataSourceShortName, dataSourceFormValue, importerSettings)
      .pipe(takeUntil(this.destroy$))
      .subscribe({
        next: (updated) => {
          this.showSnackbar('Source updated', 'success');
          this.closeDataSourceForm();
        },
        error: (error) => {
          this.showSnackbar(
            `Error: ${error.message}`, 
            'error'
          );
        }
      });
  }
 
  confirmAndDeleteDataSource(dataSource: DataSource): void {
    this.confirmWithDialog({
      title: 'Delete the data source?',
      message: 'Its named graph and all its data are deleted.',
      details: [
        { label: 'Name', value: dataSource.displayName },
        { label: 'Graph', value: dataSource.graphIri, isMonospace: true }
      ],
      confirmLabel: 'Delete',
      isDestructive: true
    }).subscribe(isConfirmed => {
      if (!isConfirmed) return;
      this.dataSourceHttpService.deleteDataSource(dataSource.shortName)
        .pipe(takeUntil(this.destroy$))
        .subscribe({
          next: () => {
            this.showSnackbar('Source deleted', 'success');
            if (this.dataSourceInDetailPanel?.shortName === dataSource.shortName) {
              this.dataSourceInDetailPanel = null;
            }
          },
          error: (error) => {
            this.showSnackbar(
              `Error: ${error.message}`, 
              'error'
            );
          }
        });
    });
  }
 
  reimportDataSourceFromList(dataSource: DataSource): void {
    if (dataSource.importerStatus === 'MISSING') {
      this.openDataSourceFormToEdit(dataSource);
      this.showSnackbar(`No plugin for this data source: "${dataSource.importerId}".`, 'error');
      return;
    }
    if (this.isDefinedFolderToChooseBeforeSync(dataSource)) {
      this.openDataSourceFormToEdit(dataSource);
      this.showSnackbar(dataSource.definedFolderIri
        ? `The folder "${dataSource.definedFolderName}" has no path on this computer: locate it, then Import.`
        : `Choose the folder of "${dataSource.displayName}", then Import.`, 'info');
      return;
    }
    if (dataSource.sourceLocation) {
      this.confirmReimport(dataSource, dataSource.sourceLocation).subscribe(isConfirmed => {
        if (isConfirmed) this.synchronizeExternalDataSource(dataSource);
      });
      return;
    }

    // A plugin reads a path: set it in the form
    if (dataSource.importerStatus === 'PLUGIN') {
      this.openDataSourceFormToEdit(dataSource);
      this.showSnackbar(`No path is recorded for "${dataSource.displayName}": set it, then Import.`, 'info');
      return;
    }

    // Nothing recorded to read back from: ask for the file and upload its bytes.
    this.confirmWithDialog({
      title: 'Select the RDF file?',
      message: `No file path is recorded for "${dataSource.displayName}". Select the RDF file to re-import.`,
      confirmLabel: 'Select the file'
    }).subscribe(isConfirmed => {
      if (isConfirmed) this.chooseRdfFileToReimport(dataSource);
    });
  }

  /** Its importer reads a defined folder, and it has none (imported by an earlier version), or one without path. */
  private isDefinedFolderToChooseBeforeSync(dataSource: DataSource): boolean {
    const importer = this.importersOfferedInDropDown().find(offeredImporter => offeredImporter.id === dataSource.importerId);
    return !!importer?.isDefinedFolderRequired && (!dataSource.definedFolderIri || !dataSource.sourceLocation);
  }

  /**
   * Re-imports a source. From the form, `settings` are the form's importer, options and base IRI
   * (recorded once the import succeeds); from the list, the recorded ones are used.
   */
  private synchronizeExternalDataSource(dataSource: DataSource, file?: File, sourceLocation?: string, settings?: ImporterSettings): void {
    this.dataSourceHttpService.syncExternalDataSource(dataSource.shortName, file, sourceLocation, settings)
      .pipe(takeUntil(this.destroy$))
      .subscribe({
        next: (result) => {
          this.showSnackbar(`Data re-imported: ${this.importResultSummary(result)}`, 'success');
          if (this.editedExternalDataSource()?.shortName === dataSource.shortName) {
            this.importResultOfFormSync = result;
            this.areImportResultWarningsShown = false;
          }
        },
        error: (error) => {
          // The recorded path is unusable — offer the picker rather than dead-ending (RDF files only).
          const rdfFile = (settings?.importerId ?? dataSource.importerId ?? RDF_FILE_IMPORTER_ID) === RDF_FILE_IMPORTER_ID;
          if (!file && rdfFile && this.isUnusableSourceLocationError(error)) {
            this.confirmWithDialog({
              title: 'Select the RDF file?',
              message: `${error.message} Select the RDF file to re-import now.`,
              confirmLabel: 'Select the file'
            }).subscribe(isConfirmed => {
              if (isConfirmed) this.chooseRdfFileToReimport(dataSource);
              else this.showSnackbar(`Error: ${error.message}`, 'error');
            });
            return;
          }
          this.showSnackbar(`Error: ${error.message}`, 'error');
        }
      });
  }

  /** True for the 400s that mean "the file I was told about is not usable". */
  private isUnusableSourceLocationError(error: any): boolean {
    const message = String(error?.message ?? '');
    return error?.status === 400 && (
      message.includes('No location recorded') ||
      message.includes('RDF file not found')
    );
  }

  private chooseRdfFileToReimport(dataSource: DataSource): void {
    this.dataSourceAwaitingReimportFile = dataSource;
    this.reimportRdfFileInput.nativeElement.value = '';
    this.reimportRdfFileInput.nativeElement.click();
  }

  onReimportRdfFileChosen(event: Event): void {
    const input = event.target as HTMLInputElement;
    const file = input.files?.[0];
    const dataSource = this.dataSourceAwaitingReimportFile;
    this.dataSourceAwaitingReimportFile = null;

    if (!file || !dataSource) return;

    // Passing the path along (when Electron gives us one) makes the next sync one-click.
    this.synchronizeExternalDataSource(dataSource, file, this.absolutePathOfFileFromElectron(file));
  }
 
  showDataSourceInDetailPanel(source: DataSource): void {
    this.dataSourceInDetailPanel = source;
    this.isDataSourceFormShown = false;
  }
 
  closeDataSourceDetailPanel(): void {
    this.dataSourceInDetailPanel = null;
  }
 
 
  copyToClipboard(text: string | null | undefined): void {
    if (!text) return;
    
    navigator.clipboard.writeText(text).then(() => {
      this.showSnackbar('Copied to clipboard', 'success');
    }).catch(err => {
      console.error('Copy error', err);
      this.showSnackbar('Copy error', 'error');
    });
  }
 
  isExternalSourceChosenInForm(): boolean {
    return this.dataSourceForm.get('dataSourceKind')?.value === 'EXTERNAL';
  }
 
  private showSnackbar(message: string, type: 'success' | 'error' | 'info'): void {
    this.snackBar.open(message, 'Close', {
      duration: type === 'error' ? 5000 : 3000,
      horizontalPosition: 'end',
      verticalPosition: 'top',
      panelClass: [`snackbar-${type}`]
    });
  }

  /** Opens the shared confirmation dialog; emits true when confirmed. */
  private confirmWithDialog(confirmDialogData: ConfirmDialogData): Observable<boolean> {
    return this.matDialog.open(ConfirmDialogComponent, { width: '460px', data: confirmDialogData })
      .afterClosed().pipe(map(isConfirmed => isConfirmed === true));
  }

  /** Confirmation of a re-import, which replaces the source's data. */
  private confirmReimport(dataSource: DataSource, readFrom: string): Observable<boolean> {
    return this.confirmWithDialog({
      title: 'Re-import the data source?',
      message: 'Its current data will be replaced.',
      details: [
        { label: 'Data source', value: dataSource.displayName },
        { label: 'Read from', value: readFrom, isMonospace: true }
      ],
      confirmLabel: 'Re-import'
    });
  }
 
  toggleFilterMenu(): void {
    this.isFilterMenuShown = !this.isFilterMenuShown;
  }

  applyInternalOrExternalFilter(kind: 'ALL' | 'INTERNAL' | 'EXTERNAL'): void {
    this.internalOrExternalFilter = kind;
  }

  applyImporterLabelFilter(importerLabel: string): void {
    this.importerLabelFilter = importerLabel;
  }

  resetFilters(): void {
    this.internalOrExternalFilter = 'ALL';
    this.importerLabelFilter = 'ALL';
    this.dataSourceSearchText = '';
  }

  dataSourcesPassingFilters(): DataSource[] {
    let filtered = [...this.dataSources];
    
    // Filter by kind
    if (this.internalOrExternalFilter !== 'ALL') {
      filtered = filtered.filter(s => s.dataSourceKind === this.internalOrExternalFilter);
    }
    
    if (this.importerLabelFilter !== 'ALL') {
      filtered = filtered.filter(s => s.importerLabel === this.importerLabelFilter);
    }
    
    // Recherche textuelle
    if (this.dataSourceSearchText.trim() !== '') {
      const term = this.dataSourceSearchText.toLowerCase();
      filtered = filtered.filter(s => 
        s.displayName.toLowerCase().includes(term) ||
        s.shortName.toLowerCase().includes(term) ||
        (s.description && s.description.toLowerCase().includes(term))
      );
    }
    
    return filtered;
  }

  importerLabelsInUse(): string[] {
    return [...new Set(this.dataSources
      .filter(s => s.importerLabel)
      .map(s => s.importerLabel as string))];
  }

  // ===== EXPORT BUTTON =====
  downloadFilteredDataSourcesAsJson(): void {
    const data = this.dataSourcesPassingFilters();
    const json = JSON.stringify(data, null, 2);
    
    const blob = new Blob([json], { type: 'application/json' });
    const url = window.URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `datasources-${new Date().toISOString().split('T')[0]}.json`;
    link.click();
    window.URL.revokeObjectURL(url);
    
    this.showSnackbar('JSON export successful', 'success');
  }

  downloadFilteredDataSourcesAsCsv(): void {
    const data = this.dataSourcesPassingFilters();
    
    // CSV headers
    const headers = ['Short Name', 'Name', 'Type', 'Tool', 'Editable', 'Graph IRI'];
    
    // Lignes CSV
    const rows = data.map(s => [
      s.shortName,
      s.displayName,
      s.dataSourceKind,
      s.importerLabel,
      s.isEditable ? 'Yes' : 'No',
      s.graphIri
    ]);
    
    // Construction CSV
    // RFC 4180: every cell quoted, quotes doubled, CRLF line ends
    const csvCell = (value: unknown) => '"' + String(value ?? '').replaceAll('"', '""') + '"';
    const csv = [headers, ...rows].map(row => row.map(csvCell).join(',')).join('\r\n');
    
    // Download
    const blob = new Blob([csv], { type: 'text/csv;charset=utf-8;' });
    const url = window.URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `datasources-${new Date().toISOString().split('T')[0]}.csv`;
    link.click();
    window.URL.revokeObjectURL(url);
    
    this.showSnackbar('CSV export successful', 'success');
  }

  downloadDataSourcesConfiguration(): void {
    const config = {
      exportDate: new Date().toISOString(),
      totalSources: this.dataSources.length,
      sources: this.dataSources.map(s => ({
        shortName: s.shortName,
        name: s.displayName,
        description: s.description,
        type: s.dataSourceKind,
        url: s.sourceLocation,
        graphIRI: s.graphIri,
        editable: s.isEditable
      }))
    };
    
    const json = JSON.stringify(config, null, 2);
    const blob = new Blob([json], { type: 'application/json' });
    const url = window.URL.createObjectURL(blob);
    const link = document.createElement('a');
    link.href = url;
    link.download = `datasources-config-${new Date().toISOString().split('T')[0]}.json`;
    link.click();
    window.URL.revokeObjectURL(url);
    
    this.showSnackbar('Configuration export successful', 'success');
  }
}
