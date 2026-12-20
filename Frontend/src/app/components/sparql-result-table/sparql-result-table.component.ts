import { Component, Input, OnChanges, SimpleChanges } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatMenuModule } from '@angular/material/menu';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { PrefixDeclaration, SparqlResultCell, SparqlSelectResult, SparqlSelectResultRow } from '../../models/sparql.model';
import { EntityEditorDialogService } from '../../services/entity-editor-dialog.service';
import { FileSaveService } from '../../services/file-save.service';
import { curieOrIriOf } from '../../shared/utils/sparql-terms';
import { csvOfSparqlSelectResult, sparqlResultsJsonOfSparqlSelectResult, tsvOfSparqlSelectResult } from '../../shared/utils/sparql-result-export';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';

type ResultView = 'table' | 'json';
type SortDirection = 'ascending' | 'descending';
type ExportFormat = 'CSV' | 'TSV' | 'JSON';

const NUMERIC_DATATYPE_LOCAL_NAMES = ['integer', 'int', 'long', 'short', 'byte', 'decimal', 'double', 'float', 'nonNegativeInteger',
  'positiveInteger', 'negativeInteger', 'nonPositiveInteger', 'unsignedInt', 'unsignedLong', 'unsignedShort', 'unsignedByte'];
const ROWS_SHOWN_AT_FIRST = 500;

/**
 * The SPARQL result table: typed cells (an entity opens the entity editor, other IRIs show as CURIEs, literals with
 * their datatype or language), sort by column, a filter over every cell, the JSON view, and the exports.
 */
@Component({
  selector: 'app-sparql-result-table',
  standalone: true,
  imports: [CommonModule, FormsModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatMenuModule, MatTooltipModule],
  template: `
    <div class="flex flex-col min-h-0 h-full">
      <!-- tabs, filter, counts, exports -->
      <div class="flex flex-wrap items-end gap-3 border-b border-gray-200 mb-2">
        <div class="flex gap-1">
          <button *ngFor="let resultViewTab of resultViewTabs" type="button" (click)="activeResultView = resultViewTab.id"
                  class="px-3 py-1.5 text-sm -mb-px border-b-2"
                  [ngClass]="activeResultView === resultViewTab.id ? 'border-blue-600 text-blue-700 font-medium' : 'border-transparent text-gray-600 hover:text-gray-900'">
            {{ resultViewTab.label }}
          </button>
        </div>
        <mat-form-field appearance="outline" subscriptSizing="dynamic" class="w-64 mb-1">
          <mat-label>Filter the rows</mat-label>
          <input matInput [(ngModel)]="rowFilterText" (ngModelChange)="recomputeDisplayedRows()">
        </mat-form-field>
        <span class="flex-1"></span>
        <span class="text-xs text-gray-500 mb-2">
          {{ selectResult.rows.length }} row{{ selectResult.rows.length === 1 ? '' : 's' }}<span *ngIf="selectResult.isTruncated"> (cut)</span>
          <span *ngIf="rowFilterText.trim()"> · {{ filteredRows.length }} shown</span>
          · {{ selectResult.durationInMilliseconds }} ms
        </span>
        <button mat-stroked-button class="mb-1" [matMenuTriggerFor]="exportMenu" [disabled]="selectResult.rows.length === 0">⤓ Export</button>
        <mat-menu #exportMenu="matMenu">
          <button mat-menu-item (click)="exportRows('CSV')">CSV (.csv)</button>
          <button mat-menu-item (click)="exportRows('TSV')">TSV (.tsv)</button>
          <button mat-menu-item (click)="exportRows('JSON')">SPARQL results JSON (.srj)</button>
        </mat-menu>
      </div>

      <div *ngIf="selectResult.isTruncated" class="p-2 mb-2 rounded-lg bg-amber-50 border border-amber-200 text-amber-800 text-xs">
        ⚠ Only the first {{ selectResult.rows.length | number }} rows were received: add a LIMIT, or narrow the query.
      </div>

      <!-- table -->
      <div *ngIf="activeResultView === 'table'" class="flex-1 overflow-auto border rounded-lg bg-white border-gray-200">
        <table class="w-full text-sm border-collapse">
          <thead class="sticky top-0 bg-white z-10">
            <tr class="border-b border-gray-200">
              <th *ngFor="let columnName of selectResult.columnNames" class="px-3 py-2 text-left text-xs font-medium text-gray-500 whitespace-nowrap">
                <button type="button" class="hover:text-gray-900" (click)="sortByColumn(columnName)" matTooltip="Sort by this column">
                  ?{{ columnName }}
                  <span *ngIf="sortedColumnName === columnName">{{ sortDirection === 'ascending' ? '▲' : '▼' }}</span>
                </button>
              </th>
            </tr>
          </thead>
          <tbody>
            <tr *ngFor="let resultRow of displayedRows" class="border-b border-gray-100 align-top hover:bg-gray-50">
              <td *ngFor="let columnName of selectResult.columnNames" class="px-3 py-1.5 max-w-md">
                <ng-container *ngIf="resultRow[columnName] as resultCell; else unboundCell">
                  <!-- an entity -->
                  <div *ngIf="resultCell.valueKind === 'IRI' && resultCell.displayName !== null" class="min-w-0">
                    <button type="button" class="font-medium text-left text-blue-700 hover:underline truncate max-w-full"
                            (click)="openEntityEditor(resultCell.value)" [matTooltip]="'Open ' + resultCell.value">{{ resultCell.displayName || curieOrIriOf(resultCell.value) }}</button>
                    <div class="text-xs text-gray-400 truncate" [title]="resultCell.value">{{ curieOrIriOf(resultCell.value) }}</div>
                  </div>
                  <!-- another IRI -->
                  <div *ngIf="resultCell.valueKind === 'IRI' && resultCell.displayName === null" class="font-mono text-xs text-gray-700 truncate" [title]="resultCell.value">
                    {{ curieOrIriOf(resultCell.value) }}
                  </div>
                  <!-- a literal -->
                  <div *ngIf="resultCell.valueKind === 'LITERAL'" class="text-gray-900 whitespace-pre-wrap break-words">
                    {{ resultCell.value }}
                    <span *ngIf="literalTagOf(resultCell) as literalTag" class="ml-1 text-[10px] px-1 rounded bg-gray-100 text-gray-500 whitespace-nowrap">{{ literalTag }}</span>
                  </div>
                  <div *ngIf="resultCell.valueKind === 'OTHER'" class="font-mono text-xs text-gray-500">_:{{ resultCell.value }}</div>
                </ng-container>
                <ng-template #unboundCell><span class="text-gray-300">—</span></ng-template>
              </td>
            </tr>
          </tbody>
        </table>
        <p *ngIf="selectResult.rows.length === 0" class="p-6 text-center text-sm text-gray-500">No results.</p>
        <p *ngIf="selectResult.rows.length > 0 && filteredRows.length === 0" class="p-6 text-center text-sm text-gray-500">No row matches the filter.</p>
        <p *ngIf="filteredRows.length > displayedRows.length" class="p-2 text-center text-xs text-gray-500">
          {{ displayedRows.length }} of {{ filteredRows.length }} rows shown —
          <button type="button" class="underline" (click)="showMoreRows()">show {{ moreRowCount }} more</button>
        </p>
      </div>

      <div *ngIf="activeResultView === 'json'" class="flex-1 overflow-auto border rounded-lg bg-gray-50 border-gray-200">
        <pre class="p-3 text-xs font-mono text-gray-800 whitespace-pre-wrap break-all">{{ sparqlResultsJsonText }}</pre>
      </div>
    </div>
  `
})
export class SparqlResultTableComponent implements OnChanges {
  @Input({ required: true }) selectResult!: SparqlSelectResult;
  @Input() prefixDeclarations: PrefixDeclaration[] = [];
  /** The start of the exported file's name (the saved query's name), without extension. */
  @Input() exportFileBaseName = 'sparql-results';

  readonly resultViewTabs: { id: ResultView; label: string }[] = [{ id: 'table', label: 'Table' }, { id: 'json', label: 'JSON' }];
  activeResultView: ResultView = 'table';
  rowFilterText = '';
  sortedColumnName: string | null = null;
  sortDirection: SortDirection = 'ascending';
  filteredRows: SparqlSelectResultRow[] = [];
  displayedRows: SparqlSelectResultRow[] = [];
  shownRowCount = ROWS_SHOWN_AT_FIRST;
  readonly moreRowCount = ROWS_SHOWN_AT_FIRST;

  constructor(private entityEditorDialogService: EntityEditorDialogService,
              private fileSaveService: FileSaveService,
              private snackBar: MatSnackBar) {}

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['selectResult']) {
      this.sortedColumnName = null;
      this.shownRowCount = ROWS_SHOWN_AT_FIRST;
      this.recomputeDisplayedRows();
    }
  }

  get sparqlResultsJsonText(): string {
    return sparqlResultsJsonOfSparqlSelectResult(this.selectResult);
  }

  curieOrIriOf(iri: string): string {
    return curieOrIriOf(iri, this.prefixDeclarations);
  }

  /** The grey tag of a literal: its language, else its datatype as a CURIE. */
  literalTagOf(resultCell: SparqlResultCell): string | null {
    if (resultCell.language) return '@' + resultCell.language;
    if (resultCell.datatypeIri) return this.curieOrIriOf(resultCell.datatypeIri);
    return null;
  }

  sortByColumn(columnName: string): void {
    if (this.sortedColumnName === columnName) {
      this.sortDirection = this.sortDirection === 'ascending' ? 'descending' : 'ascending';
    } else {
      this.sortedColumnName = columnName;
      this.sortDirection = 'ascending';
    }
    this.recomputeDisplayedRows();
  }

  showMoreRows(): void {
    this.shownRowCount += ROWS_SHOWN_AT_FIRST;
    this.displayedRows = this.filteredRows.slice(0, this.shownRowCount);
  }

  recomputeDisplayedRows(): void {
    const filterWords = this.rowFilterText.toLowerCase().split(/\s+/).filter(filterWord => filterWord);
    let rows = this.selectResult.rows;
    if (filterWords.length) {
      rows = rows.filter(resultRow => {
        const searchedText = Object.values(resultRow).map(resultCell => `${resultCell.value} ${resultCell.displayName ?? ''}`).join(' ').toLowerCase();
        return filterWords.every(filterWord => searchedText.includes(filterWord));
      });
    }
    const sortedColumnName = this.sortedColumnName;
    if (sortedColumnName) {
      const directionFactor = this.sortDirection === 'ascending' ? 1 : -1;
      rows = [...rows].sort((rowA, rowB) => directionFactor * this.compareCells(rowA[sortedColumnName], rowB[sortedColumnName]));
    }
    this.filteredRows = rows;
    this.displayedRows = rows.slice(0, this.shownRowCount);
  }

  openEntityEditor(entityIri: string): void {
    this.entityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor(entityIri).subscribe({
      error: error => this.snackBar.open(backendErrorMessageOf(error, 'Cannot open the entity.'), 'Close', { duration: 8000, panelClass: ['snackbar-error'] })
    });
  }

  async exportRows(exportFormat: ExportFormat): Promise<void> {
    const exportedResult = { columnNames: this.selectResult.columnNames, rows: this.filteredRows };
    const dateStamp = new Date().toISOString().substring(0, 10);
    const fileBaseName = `${(this.exportFileBaseName || 'sparql-results').replace(/[\\/:*?"<>|]+/g, '_').trim()}-${dateStamp}`;
    if (this.selectResult.isTruncated) {
      this.snackBar.open('The export holds only the rows received, the result was cut.', 'Close', { duration: 6000, panelClass: ['snackbar-info'] });
    }
    if (exportFormat === 'CSV') {
      await this.fileSaveService.saveTextFile(csvOfSparqlSelectResult(exportedResult), fileBaseName + '.csv', { name: 'CSV', extensions: ['csv'] }, 'text/csv');
    } else if (exportFormat === 'TSV') {
      await this.fileSaveService.saveTextFile(tsvOfSparqlSelectResult(exportedResult), fileBaseName + '.tsv', { name: 'TSV', extensions: ['tsv'] }, 'text/tab-separated-values');
    } else {
      await this.fileSaveService.saveTextFile(sparqlResultsJsonOfSparqlSelectResult(exportedResult), fileBaseName + '.srj',
        { name: 'SPARQL results JSON', extensions: ['srj', 'json'] }, 'application/sparql-results+json');
    }
  }

  /** Unbound last; numbers as numbers; else by the shown text (entity name, else value). */
  private compareCells(cellA: SparqlResultCell | undefined, cellB: SparqlResultCell | undefined): number {
    if (!cellA || !cellB) return cellA ? -1 : cellB ? 1 : 0;
    if (this.isNumericCell(cellA) && this.isNumericCell(cellB)) return Number(cellA.value) - Number(cellB.value);
    return (cellA.displayName || cellA.value).localeCompare(cellB.displayName || cellB.value, undefined, { numeric: true, sensitivity: 'base' });
  }

  private isNumericCell(resultCell: SparqlResultCell): boolean {
    if (!resultCell.datatypeIri) return false;
    const datatypeLocalName = resultCell.datatypeIri.substring(resultCell.datatypeIri.lastIndexOf('#') + 1);
    return NUMERIC_DATATYPE_LOCAL_NAMES.includes(datatypeLocalName) && !isNaN(Number(resultCell.value));
  }
}
