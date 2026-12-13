import { Component, NgZone, ChangeDetectorRef, ChangeDetectionStrategy, OnInit, OnDestroy } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Subscription } from 'rxjs';
import { finalize } from 'rxjs/operators';
import { SparqlHttpService } from '../../services/sparql-http.service';
import { EntityHttpService } from '../../services/entity-http.service';
import { NlQueryService } from '../../services/nl-query.service';
import { QuestionContext } from '../../models/question.model';
import { EntityEditorDialogService } from '../../services/entity-editor-dialog.service';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';

@Component({
  selector: 'app-sparql-editor',
  standalone: true,
  imports: [CommonModule, FormsModule],
  templateUrl: './sparql-editor.component.html',
  changeDetection: ChangeDetectionStrategy.Default
})
export class SparqlEditorComponent implements OnInit, OnDestroy {

  sparqlText = '';
  /** Set while the editor holds a query that comes from a natural-language question; cleared after its first successful run. */
  questionContextOfSparqlText: QuestionContext | null = null;
  private sparqlHandOffSubscription?: Subscription;
  selectResultRows: any[] = [];
  selectResultColumns: string[] = [];
  errorMessage: string | null = null;
  isRunning = false;
  hasRunAtLeastOnce = false;
  wasUpdateApplied = false;
  operationKind: 'SELECT' | 'UPDATE' = 'SELECT';
  selectResultView: 'table' | 'json' = 'table';

  operationKinds: Array<'SELECT' | 'UPDATE'> = ['SELECT', 'UPDATE'];

  activeResultViewButtonClass = 'px-3 py-1 text-xs rounded-lg bg-white dark:bg-gray-700 border border-gray-200 dark:border-gray-600 text-gray-800 dark:text-gray-100 font-medium shadow-sm';
  inactiveResultViewButtonClass = 'px-3 py-1 text-xs rounded-lg text-gray-500 dark:text-gray-400 hover:bg-white dark:hover:bg-gray-700 transition-colors';

  exampleSparqlQueries = [
    {
      label: 'All classes',
      type: 'SELECT' as const,
      query: `PREFIX owl: <http://www.w3.org/2002/07/owl#>
PREFIX rdfs: <http://www.w3.org/2000/01/rdf-schema#>
SELECT ?class ?label WHERE {
  ?class a owl:Class .
  OPTIONAL { ?class rdfs:label ?label . }
} LIMIT 20`
    },
    {
      label: 'All triples',
      type: 'SELECT' as const,
      query: `SELECT ?s ?p ?o WHERE {
  ?s ?p ?o .
} LIMIT 50`
    },
    {
      label: 'Named graphs',
      type: 'SELECT' as const,
      query: `SELECT DISTINCT ?g WHERE {
  GRAPH ?g { ?s ?p ?o }
}`
    }
  ];

  constructor(
    private sparqlHttpService: SparqlHttpService,
    private entityHttpService: EntityHttpService,
    private nlQueryService: NlQueryService,
    private entityEditorDialogService: EntityEditorDialogService,
    private ngZone: NgZone,
    private changeDetectorRef: ChangeDetectorRef
  ) {}

  ngOnInit(): void {
    // A query handed over by the question dialog (also when this page is already open).
    this.sparqlHandOffSubscription = this.nlQueryService.sparqlHandOffToSparqlPage$.subscribe(sparqlHandOff => {
      if (!sparqlHandOff) return;
      this.nlQueryService.sparqlHandOffToSparqlPage$.next(null);
      this.sparqlText = sparqlHandOff.sparql;
      this.operationKind = sparqlHandOff.operationKind;
      this.questionContextOfSparqlText = sparqlHandOff.questionContext;
      this.clearResults();
      this.changeDetectorRef.detectChanges();
      if (sparqlHandOff.runAtOnce) this.runSparqlText();
    });
  }

  ngOnDestroy(): void {
    this.sparqlHandOffSubscription?.unsubscribe();
  }

  loadExampleSparqlQuery(exampleSparqlQuery: { label: string; type: 'SELECT' | 'UPDATE'; query: string }): void {
    this.sparqlText = exampleSparqlQuery.query;
    this.operationKind = exampleSparqlQuery.type;
    this.questionContextOfSparqlText = null;
    this.clearResults();
  }

  clearSparqlTextAndResults(): void {
    this.sparqlText = '';
    this.questionContextOfSparqlText = null;
    this.clearResults();
  }

  private clearResults(): void {
    this.selectResultRows = [];
    this.selectResultColumns = [];
    this.errorMessage = null;
    this.wasUpdateApplied = false;
    this.hasRunAtLeastOnce = false;
  }

  runSparqlText(): void {
    if (!this.sparqlText.trim()) return;

    // Line breaks are kept: they end "#" comments, so collapsing them would comment out the rest of the query.
    const sparqlWithUnescapedQuotes = this.sparqlText
      .replace(/\\"/g, '"')
      .replace(/\\\\/g, '\\')
      .trim();
    const questionContext = this.questionContextOfSparqlText;

    this.isRunning = true;
    this.errorMessage = null;
    this.wasUpdateApplied = false;
    this.selectResultRows = [];
    this.selectResultColumns = [];
    this.hasRunAtLeastOnce = true;
    this.changeDetectorRef.detectChanges();

    if (this.operationKind === 'SELECT') {
      this.sparqlHttpService.runSparqlSelect(sparqlWithUnescapedQuotes, questionContext).pipe(
        finalize(() => {
          this.ngZone.run(() => {
            this.isRunning = false;
            this.changeDetectorRef.detectChanges();
          });
        })
      ).subscribe({
        next: (selectResultRows: any[]) => {
          this.ngZone.run(() => {
            this.selectResultRows = selectResultRows ?? [];
            if (this.selectResultRows.length > 0) {
              this.selectResultColumns = Object.keys(this.selectResultRows[0]);
            }
            if (questionContext) this.questionContextOfSparqlText = null; // recorded once; later manual runs are not
            this.changeDetectorRef.detectChanges();
          });
        },
        error: (httpError: any) => {
          this.ngZone.run(() => {
            this.errorMessage = this.errorMessageOf(httpError);
            this.changeDetectorRef.detectChanges();
          });
        }
      });
    } else {
      this.sparqlHttpService.runSparqlUpdate(sparqlWithUnescapedQuotes, questionContext).pipe(
        finalize(() => {
          this.ngZone.run(() => {
            this.isRunning = false;
            this.changeDetectorRef.detectChanges();
          });
        })
      ).subscribe({
        next: () => {
          this.ngZone.run(() => {
            this.wasUpdateApplied = true;
            this.sparqlHttpService.sparqlUpdateApplied$.next();
            if (questionContext) {
              this.questionContextOfSparqlText = null;
              // An update decided from a question ends like the dialog's "Apply changes": open the entity it targets.
              if (questionContext.targetEntityIri) this.openEntityEditorIfEntityStillExists(questionContext.targetEntityIri);
            }
            this.changeDetectorRef.detectChanges();
          });
        },
        error: (httpError: any) => {
          this.ngZone.run(() => {
            this.errorMessage = this.errorMessageOf(httpError);
            this.changeDetectorRef.detectChanges();
          });
        }
      });
    }
  }

  private errorMessageOf(httpError: any): string {
    return backendErrorMessageOf(httpError, 'An error occurred while executing the query.');
  }

  private openEntityEditorIfEntityStillExists(entityIri: string): void {
    this.entityHttpService.getEntity(entityIri).subscribe({
      next: () => this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entityIri).subscribe(),
      error: () => {} // deleted by the update: nothing to open
    });
  }
}