import { ChangeDetectorRef, Component, EventEmitter, OnDestroy, OnInit, Output, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { HttpErrorResponse } from '@angular/common/http';
import { MatButtonModule } from '@angular/material/button';
import { MatButtonToggleModule } from '@angular/material/button-toggle';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Observable, Subscription, firstValueFrom } from 'rxjs';
import { SparqlHttpService } from '../../services/sparql-http.service';
import { SavedQueryHttpService } from '../../services/saved-query-http.service';
import { EntityHttpService } from '../../services/entity-http.service';
import { NlQueryService } from '../../services/nl-query.service';
import { OntologyHttpService } from '../../services/ontology-http.service';
import { DataSourceHttpService } from '../../services/data-source-http.service';
import { EntityEditorDialogService } from '../../services/entity-editor-dialog.service';
import { QuestionContext } from '../../models/question.model';
import { DataSource } from '../../models/data-source.model';
import {
  DemoQuery, PrefixDeclaration, QueryPlaceholder, QueryPlaceholderKind, SaveQueryRequest, SavedQuery, SparqlOperation, SparqlSelectResult
} from '../../models/sparql.model';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';
import {
  PlaceholderOfText, QueryPlaceholderValue, placeholderDeclarationsToSave, placeholdersOfSparqlText, placeholdersWithoutValue,
  sparqlTextWithPlaceholderValues
} from '../../shared/utils/query-placeholders';
import {
  detectedSparqlOperationOf, missingPrefixDeclarationsOf, sparqlTextWithCompactIris, sparqlTextWithLimit, sparqlTextWithPrefixDeclarations, usedPrefixesIn
} from '../../shared/utils/sparql-texts';
import { SparqlTerm, curieOrBracketedIriOf, curieOrIriOf, prefixDeclarationOfIri, sparqlTermsOfOntologyCatalog } from '../../shared/utils/sparql-terms';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SparqlCodeEditorComponent, SparqlCompletionVocabulary, SparqlSyntaxErrorPosition } from '../sparql-code-editor/sparql-code-editor.component';
import { SparqlResultTableComponent } from '../sparql-result-table/sparql-result-table.component';
import { PlaceholderKindChange, PlaceholderValueChange, QueryPlaceholderFormComponent } from '../query-placeholder-form/query-placeholder-form.component';
import {
  PickedSparqlTerm, SparqlTermPickerDialogComponent, SparqlTermPickerDialogData, SparqlTermPickerKind
} from '../sparql-term-picker-dialog/sparql-term-picker-dialog.component';

/** Where the query in the editor comes from: what the state line says, and what Save does. */
export type SparqlEditorOrigin =
  | { kind: 'NEW' }
  | { kind: 'SAVED_QUERY'; savedQuery: SavedQuery }
  | { kind: 'DUPLICATE'; savedQuery: SavedQuery }
  | { kind: 'DEMO'; demoQuery: DemoQuery }
  | { kind: 'QUESTION'; question: string };

/** How a saved query is loaded from the saved queries page. */
export type SavedQueryLoadMode = 'run' | 'edit' | 'duplicate';

const SAME_AS_GRAPH_IRI = 'http://cnrs.lacito/app#/context/matching';
const METADATA_GRAPH_IRI = 'http://cnrs.lacito/app#/context/metadata';

/**
 * The SPARQL editor of the SPARQL page: the query's name and description, the code editor and its helpers, the
 * placeholders form, Save and Run, and the result (the SPARQL result table, or the outcome of an update).
 */
@Component({
  selector: 'app-sparql-editor',
  standalone: true,
  imports: [CommonModule, FormsModule, MatButtonModule, MatButtonToggleModule, MatFormFieldModule, MatInputModule, MatMenuModule,
    MatProgressBarModule, MatTooltipModule, SparqlCodeEditorComponent, SparqlResultTableComponent, QueryPlaceholderFormComponent],
  templateUrl: './sparql-editor.component.html'
})
export class SparqlEditorComponent implements OnInit, OnDestroy {
  @ViewChild(SparqlCodeEditorComponent) sparqlCodeEditor?: SparqlCodeEditorComponent;
  /** A saved query was created, changed, or run: the lists showing them reload. */
  @Output() savedQueriesChanged = new EventEmitter<void>();

  readonly sparqlOperations: SparqlOperation[] = ['SELECT', 'UPDATE'];

  queryName = '';
  queryDescription = '';
  sparqlText = '';
  operationKind: SparqlOperation = 'SELECT';
  editorOrigin: SparqlEditorOrigin = { kind: 'NEW' };
  /** Set while the editor holds a query that comes from a natural-language question; cleared after its first successful run. */
  questionContextOfSparqlText: QuestionContext | null = null;

  /** The declarations of the query loaded (demo or saved query). */
  declaredPlaceholders: QueryPlaceholder[] = [];
  /** The kinds the user corrected in the placeholders form. */
  correctedKindByPlaceholderName: Record<string, QueryPlaceholderKind> = {};
  placeholdersOfText: PlaceholderOfText[] = [];
  valueByPlaceholderName: Record<string, QueryPlaceholderValue | undefined> = {};
  loadedQueryKey = 'new-0';
  private loadedQueryCount = 0;

  /** What was last saved or loaded from a saved query, to tell whether Save has anything to do. */
  private lastSavedQuerySnapshot: string | null = null;

  selectResult: SparqlSelectResult | null = null;
  errorMessage: string | null = null;
  sparqlSyntaxError: SparqlSyntaxErrorPosition | null = null;
  isRunning = false;
  isSaving = false;

  prefixDeclarations: PrefixDeclaration[] = [];
  typeTerms: SparqlTerm[] = [];
  propertyTerms: SparqlTerm[] = [];
  dataSources: DataSource[] = [];
  completionVocabulary: SparqlCompletionVocabulary = { prefixDeclarations: [], sparqlTerms: [] };

  private sparqlHandOffSubscription?: Subscription;

  constructor(private sparqlHttpService: SparqlHttpService,
              private savedQueryHttpService: SavedQueryHttpService,
              private entityHttpService: EntityHttpService,
              private nlQueryService: NlQueryService,
              private ontologyHttpService: OntologyHttpService,
              private dataSourceHttpService: DataSourceHttpService,
              private entityEditorDialogService: EntityEditorDialogService,
              private matDialog: MatDialog,
              private snackBar: MatSnackBar,
              private changeDetectorRef: ChangeDetectorRef) {}

  ngOnInit(): void {
    this.loadVocabularyOfOpenProject();
    // A query handed over by the question dialog (also when this page is already open).
    this.sparqlHandOffSubscription = this.nlQueryService.sparqlHandOffToSparqlPage$.subscribe(sparqlHandOff => {
      if (!sparqlHandOff) return;
      this.nlQueryService.sparqlHandOffToSparqlPage$.next(null);
      this.startLoadedQuery({ kind: 'QUESTION', question: sparqlHandOff.questionContext.question }, '', '', sparqlHandOff.sparql, [], null);
      this.operationKind = sparqlHandOff.operationKind;
      this.questionContextOfSparqlText = sparqlHandOff.questionContext;
      this.changeDetectorRef.detectChanges();
      if (sparqlHandOff.runAtOnce) this.runSparqlText();
    });
  }

  ngOnDestroy(): void {
    this.sparqlHandOffSubscription?.unsubscribe();
  }

  // =========================
  //  Loading a query
  // =========================

  /** The demo query in the editor; the name stays empty, so that the user names it to save it. */
  loadDemoQuery(demoQuery: DemoQuery): void {
    this.startLoadedQuery({ kind: 'DEMO', demoQuery }, '', demoQuery.description, demoQuery.sparql, demoQuery.placeholders, null);
    this.operationKind = demoQuery.operation;
  }

  /** run: name and text, then run (an update after a confirmation); edit: name and text; duplicate: text only. */
  loadSavedQuery(savedQuery: SavedQuery, savedQueryLoadMode: SavedQueryLoadMode): void {
    if (savedQueryLoadMode === 'duplicate') {
      this.startLoadedQuery({ kind: 'DUPLICATE', savedQuery }, '', savedQuery.description, savedQuery.sparql, savedQuery.placeholders, null);
    } else {
      this.startLoadedQuery({ kind: 'SAVED_QUERY', savedQuery }, savedQuery.name, savedQuery.description, savedQuery.sparql, savedQuery.placeholders, savedQuery);
    }
    this.operationKind = savedQuery.operation;
    if (savedQueryLoadMode !== 'run') return;
    const missingPlaceholderNames = placeholdersWithoutValue(this.placeholdersOfText, this.valueByPlaceholderName);
    if (missingPlaceholderNames.length) {
      this.errorMessage = null;
      this.snackBar.open('Give a value to each placeholder, then run the query.', 'Close', { duration: 6000, panelClass: ['snackbar-info'] });
      return;
    }
    if (savedQuery.operation === 'UPDATE') {
      this.confirm({
        title: 'Run this update?',
        message: 'The saved query is an UPDATE: it changes the project\'s data.',
        details: [{ label: 'Saved query', value: savedQuery.name }, { label: 'SPARQL', value: savedQuery.sparql, isMonospace: true }],
        confirmLabel: 'Run the update',
        isDestructive: true
      }).subscribe(isConfirmed => { if (isConfirmed) this.runSparqlText(); });
      return;
    }
    this.runSparqlText();
  }

  /** An empty editor, for a new query. */
  startNewQuery(): void {
    this.startLoadedQuery({ kind: 'NEW' }, '', '', '', [], null);
    this.operationKind = 'SELECT';
  }

  private startLoadedQuery(editorOrigin: SparqlEditorOrigin, queryName: string, queryDescription: string, sparqlText: string,
                           declaredPlaceholders: QueryPlaceholder[], savedQuery: SavedQuery | null): void {
    this.editorOrigin = editorOrigin;
    this.queryName = queryName;
    this.queryDescription = queryDescription;
    this.sparqlText = sparqlText;
    this.declaredPlaceholders = [...declaredPlaceholders];
    this.correctedKindByPlaceholderName = {};
    this.questionContextOfSparqlText = null;
    this.loadedQueryKey = `${editorOrigin.kind}-${++this.loadedQueryCount}`;
    this.valueByPlaceholderName = {};
    for (const declaredPlaceholder of declaredPlaceholders) {
      if (declaredPlaceholder.defaultIri) {
        this.valueByPlaceholderName[declaredPlaceholder.name] = {
          value: declaredPlaceholder.defaultIri, displayedValue: curieOrIriOf(declaredPlaceholder.defaultIri, this.prefixDeclarations)
        };
      }
    }
    this.recomputePlaceholdersOfText();
    this.lastSavedQuerySnapshot = savedQuery ? this.snapshotOf(savedQuery.name, savedQuery.description, savedQuery.sparql, savedQuery.operation, savedQuery.placeholders) : null;
    this.clearResults();
  }

  clearSparqlTextAndResults(): void {
    this.startNewQuery();
  }

  private clearResults(): void {
    this.selectResult = null;
    this.errorMessage = null;
    this.sparqlSyntaxError = null;
  }

  // =========================
  //  Text, placeholders, state line
  // =========================

  onSparqlTextChanged(sparqlText: string): void {
    this.sparqlText = sparqlText;
    const detectedOperation = detectedSparqlOperationOf(sparqlText);
    if (detectedOperation) this.operationKind = detectedOperation;
    if (this.sparqlSyntaxError) this.sparqlSyntaxError = null;
    this.recomputePlaceholdersOfText();
  }

  private recomputePlaceholdersOfText(): void {
    this.placeholdersOfText = placeholdersOfSparqlText(this.sparqlText, this.declaredPlaceholders).map(placeholder =>
      this.correctedKindByPlaceholderName[placeholder.name] ? { ...placeholder, kind: this.correctedKindByPlaceholderName[placeholder.name] } : placeholder);
  }

  onPlaceholderValueChanged(placeholderValueChange: PlaceholderValueChange): void {
    this.valueByPlaceholderName = { ...this.valueByPlaceholderName, [placeholderValueChange.placeholderName]: placeholderValueChange.placeholderValue };
  }

  onPlaceholderKindChanged(placeholderKindChange: PlaceholderKindChange): void {
    this.correctedKindByPlaceholderName = { ...this.correctedKindByPlaceholderName, [placeholderKindChange.placeholderName]: placeholderKindChange.placeholderKind };
    this.valueByPlaceholderName = { ...this.valueByPlaceholderName, [placeholderKindChange.placeholderName]: undefined };
    this.recomputePlaceholdersOfText();
  }

  /** A demo's declarations are fixed; the user's own queries may correct the kinds. */
  get areDeclaredPlaceholderKindsEditable(): boolean {
    return this.editorOrigin.kind !== 'DEMO';
  }

  get savedQueryInEditor(): SavedQuery | null {
    return this.editorOrigin.kind === 'SAVED_QUERY' ? this.editorOrigin.savedQuery : null;
  }

  get hasUnsavedChanges(): boolean {
    return this.lastSavedQuerySnapshot !== null && this.lastSavedQuerySnapshot !== this.currentQuerySnapshot();
  }

  get isSaveEnabled(): boolean {
    if (this.isSaving || !this.queryName.trim() || !this.sparqlText.trim()) return false;
    return this.editorOrigin.kind !== 'SAVED_QUERY' || this.hasUnsavedChanges;
  }

  get stateLineText(): string {
    switch (this.editorOrigin.kind) {
      case 'SAVED_QUERY': {
        const savedQuery = this.editorOrigin.savedQuery;
        const runText = savedQuery.runCount ? ` · ${savedQuery.runCount} run${savedQuery.runCount === 1 ? '' : 's'}` : ' · never run';
        return `Editing the saved query "${savedQuery.name}"${runText}${this.hasUnsavedChanges ? ' · modified' : ''}`;
      }
      case 'DUPLICATE': return `Duplicate of "${this.editorOrigin.savedQuery.name}": give it a name to save it`;
      case 'DEMO': return `From the demo query "${this.editorOrigin.demoQuery.name}": give it a name to save it`;
      case 'QUESTION': return `From the question: ${this.editorOrigin.question}`;
      default: return 'New query';
    }
  }

  get exportFileBaseName(): string {
    return this.queryName.trim() || 'sparql-results';
  }

  // =========================
  //  Run
  // =========================

  runSparqlText(): void {
    if (this.isRunning || !this.sparqlText.trim()) return;
    const missingPlaceholderNames = placeholdersWithoutValue(this.placeholdersOfText, this.valueByPlaceholderName);
    if (missingPlaceholderNames.length) {
      this.errorMessage = `Give a value to ${missingPlaceholderNames.map(placeholderName => `{{${placeholderName}}}`).join(', ')} first.`;
      this.sparqlSyntaxError = null;
      return;
    }
    // Line breaks are kept: they end "#" comments, so collapsing them would comment out the rest of the query.
    const sparqlToRun = sparqlTextWithPlaceholderValues(this.sparqlText, this.placeholdersOfText, this.valueByPlaceholderName).trim();
    const operationToRun = detectedSparqlOperationOf(sparqlToRun) ?? this.operationKind;
    const questionContext = this.questionContextOfSparqlText;
    const savedQueryName = this.queryName.trim() || null;

    this.isRunning = true;
    this.clearResults();

    if (operationToRun === 'SELECT') {
      this.sparqlHttpService.runSparqlSelect(sparqlToRun, questionContext, savedQueryName).subscribe({
        next: selectResult => {
          this.isRunning = false;
          this.selectResult = selectResult;
          if (questionContext) this.questionContextOfSparqlText = null; // recorded once; later manual runs are not
          this.afterRunOfNamedQuery(savedQueryName);
        },
        error: httpError => this.showRunError(httpError)
      });
    } else {
      this.sparqlHttpService.runSparqlUpdate(sparqlToRun, questionContext, savedQueryName).subscribe({
        next: () => {
          this.isRunning = false;
          this.snackBar.open('The update was applied.', 'Close', { duration: 4000, panelClass: ['snackbar-success'] });
          this.sparqlHttpService.sparqlUpdateApplied$.next();
          if (questionContext) {
            this.questionContextOfSparqlText = null;
            // An update decided from a question ends like the dialog's "Apply changes": open the entity it targets.
            if (questionContext.targetEntityIri) this.openEntityEditorIfEntityStillExists(questionContext.targetEntityIri);
          }
          this.afterRunOfNamedQuery(savedQueryName);
        },
        error: httpError => this.showRunError(httpError)
      });
    }
  }

  /** The run counted for the saved query of that name: the lists reload, and the state line shows the new count. */
  private afterRunOfNamedQuery(savedQueryName: string | null): void {
    if (!savedQueryName) return;
    this.savedQueriesChanged.emit();
    const savedQueryInEditor = this.savedQueryInEditor;
    if (savedQueryInEditor && savedQueryInEditor.name.trim().toLowerCase() === savedQueryName.toLowerCase()) {
      const now = new Date().toISOString();
      this.editorOrigin = {
        kind: 'SAVED_QUERY',
        savedQuery: { ...savedQueryInEditor, runCount: savedQueryInEditor.runCount + 1, lastRunAt: now, firstRunAt: savedQueryInEditor.firstRunAt ?? now }
      };
    }
  }

  private showRunError(httpError: unknown): void {
    this.isRunning = false;
    this.errorMessage = backendErrorMessageOf(httpError, 'An error occurred while executing the query.');
    const problemDetails = httpError instanceof HttpErrorResponse && httpError.error && typeof httpError.error === 'object' ? httpError.error : null;
    this.sparqlSyntaxError = problemDetails && typeof problemDetails.line === 'number'
      ? { line: problemDetails.line, column: typeof problemDetails.column === 'number' ? problemDetails.column : 1, message: this.errorMessage }
      : null;
  }

  private openEntityEditorIfEntityStillExists(entityIri: string): void {
    this.entityHttpService.getEntity(entityIri).subscribe({
      next: () => this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entityIri).subscribe(),
      error: () => {} // deleted by the update: nothing to open
    });
  }

  // =========================
  //  Save
  // =========================

  async saveQuery(): Promise<void> {
    if (!this.isSaveEnabled) return;
    const saveQueryRequest = this.saveQueryRequestOfEditor();
    const savedQueryInEditor = this.savedQueryInEditor;
    this.isSaving = true;
    try {
      let savedQuery: SavedQuery;
      try {
        savedQuery = await firstValueFrom(savedQueryInEditor
          ? this.savedQueryHttpService.updateSavedQuery(savedQueryInEditor.id, saveQueryRequest)
          : this.savedQueryHttpService.createSavedQuery(saveQueryRequest));
      } catch (saveError) {
        const existingSavedQueryId = this.existingSavedQueryIdOfConflict(saveError);
        if (!existingSavedQueryId) throw saveError;
        const isReplacementConfirmed = await this.confirmReplacementOfSavedQuery(existingSavedQueryId, saveQueryRequest.name);
        if (!isReplacementConfirmed) return;
        savedQuery = await firstValueFrom(savedQueryInEditor
          ? this.savedQueryHttpService.updateSavedQuery(savedQueryInEditor.id, saveQueryRequest, true)
          : this.savedQueryHttpService.createSavedQuery(saveQueryRequest, true));
      }
      this.editorOrigin = { kind: 'SAVED_QUERY', savedQuery };
      this.queryName = savedQuery.name;
      this.declaredPlaceholders = [...savedQuery.placeholders];
      this.correctedKindByPlaceholderName = {};
      this.recomputePlaceholdersOfText();
      this.lastSavedQuerySnapshot = this.snapshotOf(savedQuery.name, savedQuery.description, savedQuery.sparql, savedQuery.operation, savedQuery.placeholders);
      this.snackBar.open(`Saved as "${savedQuery.name}".`, 'Close', { duration: 3000, panelClass: ['snackbar-success'] });
      this.savedQueriesChanged.emit();
    } catch (saveError) {
      this.snackBar.open(backendErrorMessageOf(saveError, 'The query could not be saved.'), 'Close', { duration: 8000, panelClass: ['snackbar-error'] });
    } finally {
      this.isSaving = false;
    }
  }

  private saveQueryRequestOfEditor(): SaveQueryRequest {
    return {
      name: this.queryName.trim(),
      description: this.queryDescription.trim(),
      sparql: this.sparqlText,
      operation: detectedSparqlOperationOf(this.sparqlText) ?? this.operationKind,
      placeholders: placeholderDeclarationsToSave(this.placeholdersOfText),
      demoQueryId: this.editorOrigin.kind === 'DEMO' ? this.editorOrigin.demoQuery.id
        : this.editorOrigin.kind === 'DUPLICATE' ? this.editorOrigin.savedQuery.demoQueryId : null
    };
  }

  private existingSavedQueryIdOfConflict(saveError: unknown): string | null {
    if (!(saveError instanceof HttpErrorResponse) || saveError.status !== 409) return null;
    const existingSavedQueryId = saveError.error?.existingSavedQueryId;
    return typeof existingSavedQueryId === 'string' ? existingSavedQueryId : null;
  }

  private async confirmReplacementOfSavedQuery(existingSavedQueryId: string, savedQueryName: string): Promise<boolean> {
    const savedQueries = await firstValueFrom(this.savedQueryHttpService.getSavedQueries()).catch(() => [] as SavedQuery[]);
    const existingSavedQuery = savedQueries.find(savedQuery => savedQuery.id === existingSavedQueryId);
    const isRenaming = this.savedQueryInEditor !== null;
    const confirmDialogData: ConfirmDialogData = {
      title: 'Replace the saved query?',
      message: isRenaming
        ? `Another saved query is named "${existingSavedQuery?.name ?? savedQueryName}". It will be deleted, with its run statistics; this query keeps its own.`
        : `A saved query named "${existingSavedQuery?.name ?? savedQueryName}" already exists. It will be replaced by this query, and keep its run statistics.`,
      details: existingSavedQuery ? [
        { label: 'Runs', value: String(existingSavedQuery.runCount) },
        { label: 'Last run', value: existingSavedQuery.lastRunAt ? new Date(existingSavedQuery.lastRunAt).toLocaleString() : 'never' },
        { label: 'Its SPARQL', value: existingSavedQuery.sparql, isMonospace: true }
      ] : [],
      confirmLabel: 'Replace',
      isDestructive: true
    };
    return (await firstValueFrom(this.confirm(confirmDialogData))) === true;
  }

  private currentQuerySnapshot(): string {
    return this.snapshotOf(this.queryName.trim(), this.queryDescription.trim(), this.sparqlText,
      detectedSparqlOperationOf(this.sparqlText) ?? this.operationKind, placeholderDeclarationsToSave(this.placeholdersOfText));
  }

  private snapshotOf(name: string, description: string, sparql: string, operation: SparqlOperation, placeholders: QueryPlaceholder[]): string {
    const comparablePlaceholders = placeholders.map(placeholder => [placeholder.name, placeholder.kind, placeholder.label ?? null, placeholder.typeIri ?? null, placeholder.defaultIri ?? null]);
    return JSON.stringify([name.trim(), (description ?? '').trim(), sparql, operation, comparablePlaceholders]);
  }

  // =========================
  //  Writing helpers
  // =========================

  declarePrefixesUsedInText(): void {
    const missingPrefixDeclarations = missingPrefixDeclarationsOf(this.sparqlText, this.prefixDeclarations);
    const knownPrefixes = new Set(this.prefixDeclarations.map(prefixDeclaration => prefixDeclaration.prefix));
    const unknownPrefixes = usedPrefixesIn(this.sparqlText).filter(prefix => !knownPrefixes.has(prefix));
    if (missingPrefixDeclarations.length) this.replaceSparqlText(sparqlTextWithPrefixDeclarations(this.sparqlText, missingPrefixDeclarations));
    if (unknownPrefixes.length) {
      this.snackBar.open(`Unknown prefix${unknownPrefixes.length > 1 ? 'es' : ''}: ${unknownPrefixes.join(', ')}.`, 'Close', { duration: 6000, panelClass: ['snackbar-info'] });
    } else if (!missingPrefixDeclarations.length) {
      this.snackBar.open('Every prefix used is declared.', 'Close', { duration: 3000, panelClass: ['snackbar-info'] });
    }
  }

  declarePrefixesOfProject(): void {
    const projectPrefixDeclarations = this.prefixDeclarations.filter(prefixDeclaration => prefixDeclaration.isUsedInProject);
    this.replaceSparqlText(sparqlTextWithPrefixDeclarations(this.sparqlText, projectPrefixDeclarations));
  }

  insertPickedTerm(termPickerKind: SparqlTermPickerKind): void {
    const sparqlTermPickerDialogData: SparqlTermPickerDialogData = {
      termPickerKind,
      sparqlTerms: termPickerKind === 'TYPE' ? this.typeTerms : termPickerKind === 'PROPERTY' ? this.propertyTerms : [],
      prefixDeclarations: this.prefixDeclarations
    };
    this.matDialog.open<SparqlTermPickerDialogComponent, SparqlTermPickerDialogData, PickedSparqlTerm>(SparqlTermPickerDialogComponent,
      { width: '40rem', data: sparqlTermPickerDialogData })
      .afterClosed().subscribe(pickedSparqlTerm => {
        if (!pickedSparqlTerm) return;
        if (termPickerKind === 'ENTITY') {
          this.insertTextAtCursor(`<${pickedSparqlTerm.iri}>`);
          return;
        }
        this.insertTextAtCursor(curieOrBracketedIriOf(pickedSparqlTerm.iri, this.prefixDeclarations));
        const prefixDeclaration = prefixDeclarationOfIri(pickedSparqlTerm.iri, this.prefixDeclarations);
        if (prefixDeclaration) this.replaceSparqlText(sparqlTextWithPrefixDeclarations(this.sparqlText, [prefixDeclaration]));
      });
  }

  insertGraphOfDataSource(dataSource: DataSource): void {
    this.insertTextAtCursor(`GRAPH <${dataSource.graphIri}> {\n  \n}`);
  }

  insertEveryDataSourceGraph(): void {
    this.insertTextAtCursor(`# the data source graphs\nGRAPH <${METADATA_GRAPH_IRI}> { ?descriptor app:graph ?g ; app:shortName ?dataSourceShortName }\nGRAPH ?g {\n  \n}`);
    this.declarePrefixesNamed(['app']);
  }

  insertSameAsBlock(): void {
    this.insertTextAtCursor(`# the entity and its same-as entities (confirmed matches)\n{ BIND({{entity}} AS ?member) }\nUNION\n{ GRAPH <${SAME_AS_GRAPH_IRI}> { {{entity}} owl:sameAs ?member } }\n`);
    this.declarePrefixesNamed(['owl']);
  }

  appendLimit(): void {
    this.replaceSparqlText(sparqlTextWithLimit(this.sparqlText, 100));
  }

  compactIris(): void {
    this.replaceSparqlText(sparqlTextWithCompactIris(this.sparqlText, this.prefixDeclarations));
  }

  get dataSourcesWithGraph(): DataSource[] {
    return this.dataSources.filter(dataSource => !!dataSource.graphIri);
  }

  private declarePrefixesNamed(prefixes: string[]): void {
    const prefixDeclarations = this.prefixDeclarations.filter(prefixDeclaration => prefixes.includes(prefixDeclaration.prefix));
    this.replaceSparqlText(sparqlTextWithPrefixDeclarations(this.sparqlText, prefixDeclarations));
  }

  private insertTextAtCursor(insertedText: string): void {
    if (this.sparqlCodeEditor) this.sparqlCodeEditor.insertTextAtCursor(insertedText);
    else this.onSparqlTextChanged(this.sparqlText + insertedText);
  }

  private replaceSparqlText(newSparqlText: string): void {
    if (this.sparqlCodeEditor) this.sparqlCodeEditor.replaceWholeText(newSparqlText);
    else this.onSparqlTextChanged(newSparqlText);
  }

  // =========================
  //  Vocabulary of the open project
  // =========================

  private loadVocabularyOfOpenProject(): void {
    this.sparqlHttpService.getPrefixDeclarations().subscribe({
      next: prefixDeclarations => {
        this.prefixDeclarations = prefixDeclarations;
        this.updateCompletionVocabulary();
      },
      error: () => this.prefixDeclarations = []
    });
    this.ontologyHttpService.getOntologyCatalog().subscribe({
      next: ontologyCatalog => {
        this.typeTerms = sparqlTermsOfOntologyCatalog(ontologyCatalog, 'TYPE');
        this.propertyTerms = sparqlTermsOfOntologyCatalog(ontologyCatalog, 'PROPERTY');
        this.updateCompletionVocabulary();
      },
      error: () => {}
    });
    this.dataSourceHttpService.reloadDataSources().subscribe({
      next: dataSources => this.dataSources = [...dataSources].sort((dataSourceA, dataSourceB) =>
        (dataSourceA.dataSourceKind === 'INTERNAL' ? 0 : 1) - (dataSourceB.dataSourceKind === 'INTERNAL' ? 0 : 1) || dataSourceA.shortName.localeCompare(dataSourceB.shortName)),
      error: () => this.dataSources = []
    });
  }

  private updateCompletionVocabulary(): void {
    this.completionVocabulary = { prefixDeclarations: this.prefixDeclarations, sparqlTerms: [...this.typeTerms, ...this.propertyTerms] };
  }

  private confirm(confirmDialogData: ConfirmDialogData): Observable<boolean | undefined> {
    return this.matDialog.open<ConfirmDialogComponent, ConfirmDialogData, boolean>(ConfirmDialogComponent, { width: '36rem', data: confirmDialogData }).afterClosed();
  }
}
