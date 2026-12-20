import { AfterViewInit, Component, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { Router, RouterModule } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatDialog } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatSort, MatSortModule } from '@angular/material/sort';
import { MatTableDataSource, MatTableModule } from '@angular/material/table';
import { MatTooltipModule } from '@angular/material/tooltip';
import { SavedQuery } from '../../models/sparql.model';
import { SavedQueryHttpService } from '../../services/saved-query-http.service';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';
import { ConfirmDialogComponent, ConfirmDialogData } from '../../shared/ui/confirm-dialog.component';
import { SavedQueryLoadMode } from '../sparql-editor/sparql-editor.component';

/** The part of a saved query's SPARQL around the first match of the search, for the line under its name. */
interface SparqlExcerpt {
  before: string;
  match: string;
  after: string;
}

/**
 * The saved queries page: the saved queries of the open project in a table sortable by every column and searchable
 * (name, description and SPARQL text); each can be run, edited, duplicated (on the SPARQL page) or deleted.
 */
@Component({
  selector: 'app-saved-queries-page',
  standalone: true,
  imports: [CommonModule, FormsModule, RouterModule, MatButtonModule, MatFormFieldModule, MatInputModule, MatProgressBarModule, MatSortModule,
    MatTableModule, MatTooltipModule],
  templateUrl: './saved-queries-page.component.html'
})
export class SavedQueriesPageComponent implements OnInit, AfterViewInit {
  @ViewChild(MatSort) savedQuerySort!: MatSort;

  readonly displayedColumnNames = ['name', 'description', 'operation', 'runCount', 'firstRunAt', 'lastRunAt', 'modifiedAt', 'actions'];
  readonly savedQueryTableDataSource = new MatTableDataSource<SavedQuery>([]);
  searchText = '';
  expandedSavedQueryId: string | null = null;
  isLoading = false;

  constructor(private savedQueryHttpService: SavedQueryHttpService,
              private router: Router,
              private matDialog: MatDialog,
              private snackBar: MatSnackBar) {
    this.savedQueryTableDataSource.filterPredicate = (savedQuery, filterText) => this.matchesSearch(savedQuery, filterText);
    this.savedQueryTableDataSource.sortingDataAccessor = (savedQuery, columnName) => {
      switch (columnName) {
        case 'name': return savedQuery.name.toLowerCase();
        case 'description': return (savedQuery.description ?? '').toLowerCase();
        case 'operation': return savedQuery.operation;
        case 'runCount': return savedQuery.runCount;
        case 'firstRunAt': return savedQuery.firstRunAt ?? '';
        case 'lastRunAt': return savedQuery.lastRunAt ?? '';
        case 'modifiedAt': return savedQuery.modifiedAt ?? '';
        default: return '';
      }
    };
  }

  ngOnInit(): void {
    this.reloadSavedQueries();
  }

  ngAfterViewInit(): void {
    this.savedQueryTableDataSource.sort = this.savedQuerySort;
  }

  reloadSavedQueries(): void {
    this.isLoading = true;
    this.savedQueryHttpService.getSavedQueries().subscribe({
      next: savedQueries => {
        this.isLoading = false;
        this.savedQueryTableDataSource.data = savedQueries;
      },
      error: error => {
        this.isLoading = false;
        this.snackBar.open(backendErrorMessageOf(error, 'Cannot read the saved queries.'), 'Close', { duration: 8000, panelClass: ['snackbar-error'] });
      }
    });
  }

  onSearchTextChanged(): void {
    this.savedQueryTableDataSource.filter = this.searchText.trim().toLowerCase();
  }

  toggleSavedQuerySparql(savedQuery: SavedQuery): void {
    this.expandedSavedQueryId = this.expandedSavedQueryId === savedQuery.id ? null : savedQuery.id;
  }

  /** Run, edit or duplicate: on the SPARQL page. */
  openSavedQueryOnSparqlPage(savedQuery: SavedQuery, savedQueryLoadMode: SavedQueryLoadMode): void {
    this.router.navigate(['/sparql'], { queryParams: { savedQueryId: savedQuery.id, mode: savedQueryLoadMode } });
  }

  deleteSavedQuery(savedQuery: SavedQuery): void {
    const confirmDialogData: ConfirmDialogData = {
      title: 'Delete the saved query?',
      details: [
        { label: 'Name', value: savedQuery.name },
        { label: 'Runs', value: String(savedQuery.runCount) },
        { label: 'SPARQL', value: savedQuery.sparql, isMonospace: true }
      ],
      confirmLabel: 'Delete',
      isDestructive: true
    };
    this.matDialog.open<ConfirmDialogComponent, ConfirmDialogData, boolean>(ConfirmDialogComponent, { width: '36rem', data: confirmDialogData })
      .afterClosed().subscribe(isConfirmed => {
        if (!isConfirmed) return;
        this.savedQueryHttpService.deleteSavedQuery(savedQuery.id).subscribe({
          next: () => {
            this.snackBar.open(`"${savedQuery.name}" deleted.`, 'Close', { duration: 3000, panelClass: ['snackbar-success'] });
            this.reloadSavedQueries();
          },
          error: error => this.snackBar.open(backendErrorMessageOf(error, 'The saved query could not be deleted.'), 'Close', { duration: 8000, panelClass: ['snackbar-error'] })
        });
      });
  }

  /** The SPARQL around the search's first word, when the match is in the text only (not in the name nor the description). */
  sparqlExcerptOf(savedQuery: SavedQuery): SparqlExcerpt | null {
    const searchWords = this.searchWordsOf(this.searchText.toLowerCase());
    if (!searchWords.length) return null;
    const nameAndDescription = `${savedQuery.name} ${savedQuery.description ?? ''}`.toLowerCase();
    const wordInTextOnly = searchWords.find(searchWord => !nameAndDescription.includes(searchWord) && savedQuery.sparql.toLowerCase().includes(searchWord));
    if (!wordInTextOnly) return null;
    const sparqlOnOneLine = savedQuery.sparql.replace(/\s+/g, ' ');
    const matchIndex = sparqlOnOneLine.toLowerCase().indexOf(wordInTextOnly);
    if (matchIndex < 0) return null;
    const excerptStart = Math.max(0, matchIndex - 40);
    return {
      before: (excerptStart > 0 ? '…' : '') + sparqlOnOneLine.substring(excerptStart, matchIndex),
      match: sparqlOnOneLine.substring(matchIndex, matchIndex + wordInTextOnly.length),
      after: sparqlOnOneLine.substring(matchIndex + wordInTextOnly.length, matchIndex + wordInTextOnly.length + 60) + '…'
    };
  }

  private matchesSearch(savedQuery: SavedQuery, filterText: string): boolean {
    const searchedText = `${savedQuery.name} ${savedQuery.description ?? ''} ${savedQuery.sparql}`.toLowerCase();
    return this.searchWordsOf(filterText).every(searchWord => searchedText.includes(searchWord));
  }

  private searchWordsOf(searchText: string): string[] {
    return searchText.split(/\s+/).filter(searchWord => searchWord);
  }
}
