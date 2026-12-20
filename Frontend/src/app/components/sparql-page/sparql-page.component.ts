import { Component, OnDestroy, OnInit, ViewChild } from '@angular/core';
import { CommonModule } from '@angular/common';
import { ActivatedRoute, Router, RouterModule } from '@angular/router';
import { MatButtonModule } from '@angular/material/button';
import { MatMenuModule } from '@angular/material/menu';
import { MatSnackBar } from '@angular/material/snack-bar';
import { MatTooltipModule } from '@angular/material/tooltip';
import { Subscription, forkJoin, of, catchError } from 'rxjs';
import { DemoQuery, SavedQuery } from '../../models/sparql.model';
import { SparqlHttpService } from '../../services/sparql-http.service';
import { SavedQueryHttpService } from '../../services/saved-query-http.service';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';
import { SavedQueryLoadMode, SparqlEditorComponent } from '../sparql-editor/sparql-editor.component';

const IS_ASIDE_COLLAPSED_STORAGE_KEY = 'fieldarchive.sparql.isAsideCollapsed';
const RECENT_SAVED_QUERY_COUNT = 5;

/**
 * The SPARQL page: the demo queries and the recently run saved queries in a collapsible aside, the SPARQL editor in
 * the card. A saved query or a demo query is loaded from the query parameters (?savedQueryId=&mode=run|edit|duplicate,
 * ?demoQueryId=), which are then removed.
 */
@Component({
  selector: 'app-sparql-page',
  standalone: true,
  imports: [CommonModule, RouterModule, MatButtonModule, MatMenuModule, MatTooltipModule, SparqlEditorComponent],
  templateUrl: './sparql-page.component.html'
})
export class SparqlPageComponent implements OnInit, OnDestroy {
  @ViewChild(SparqlEditorComponent, { static: true }) sparqlEditor!: SparqlEditorComponent;

  demoQueries: DemoQuery[] = [];
  savedQueries: SavedQuery[] = [];
  isAsideCollapsed = localStorage.getItem(IS_ASIDE_COLLAPSED_STORAGE_KEY) === 'true';
  private queryParamSubscription?: Subscription;

  constructor(private sparqlHttpService: SparqlHttpService,
              private savedQueryHttpService: SavedQueryHttpService,
              private activatedRoute: ActivatedRoute,
              private router: Router,
              private snackBar: MatSnackBar) {}

  ngOnInit(): void {
    forkJoin({
      demoQueries: this.sparqlHttpService.getDemoQueries().pipe(catchError(() => of([] as DemoQuery[]))),
      savedQueries: this.savedQueryHttpService.getSavedQueries().pipe(catchError(() => of([] as SavedQuery[])))
    }).subscribe(({ demoQueries, savedQueries }) => {
      this.demoQueries = demoQueries;
      this.savedQueries = savedQueries;
      this.queryParamSubscription = this.activatedRoute.queryParamMap.subscribe(queryParamMap => {
        const savedQueryId = queryParamMap.get('savedQueryId');
        const demoQueryId = queryParamMap.get('demoQueryId');
        if (savedQueryId) this.loadSavedQueryOfQueryParameters(savedQueryId, (queryParamMap.get('mode') ?? 'edit') as SavedQueryLoadMode);
        else if (demoQueryId) this.loadDemoQueryOfQueryParameters(demoQueryId);
      });
    });
  }

  ngOnDestroy(): void {
    this.queryParamSubscription?.unsubscribe();
  }

  get recentlyRunSavedQueries(): SavedQuery[] {
    return [...this.savedQueries]
      .sort((savedQueryA, savedQueryB) => (savedQueryB.lastRunAt ?? savedQueryB.modifiedAt).localeCompare(savedQueryA.lastRunAt ?? savedQueryA.modifiedAt))
      .slice(0, RECENT_SAVED_QUERY_COUNT);
  }

  toggleAside(): void {
    this.isAsideCollapsed = !this.isAsideCollapsed;
    localStorage.setItem(IS_ASIDE_COLLAPSED_STORAGE_KEY, String(this.isAsideCollapsed));
  }

  loadDemoQuery(demoQuery: DemoQuery): void {
    this.sparqlEditor.loadDemoQuery(demoQuery);
  }

  editSavedQuery(savedQuery: SavedQuery): void {
    this.sparqlEditor.loadSavedQuery(savedQuery, 'edit');
  }

  reloadSavedQueries(): void {
    this.savedQueryHttpService.getSavedQueries().subscribe({
      next: savedQueries => this.savedQueries = savedQueries,
      error: () => {}
    });
  }

  private loadSavedQueryOfQueryParameters(savedQueryId: string, savedQueryLoadMode: SavedQueryLoadMode): void {
    this.removeQueryParameters();
    this.savedQueryHttpService.getSavedQueries().subscribe({
      next: savedQueries => {
        this.savedQueries = savedQueries;
        const savedQuery = savedQueries.find(candidate => candidate.id === savedQueryId);
        if (!savedQuery) {
          this.snackBar.open('This saved query no longer exists.', 'Close', { duration: 6000, panelClass: ['snackbar-error'] });
          return;
        }
        this.sparqlEditor.loadSavedQuery(savedQuery, ['run', 'edit', 'duplicate'].includes(savedQueryLoadMode) ? savedQueryLoadMode : 'edit');
      },
      error: error => this.snackBar.open(backendErrorMessageOf(error, 'Cannot read the saved queries.'), 'Close', { duration: 8000, panelClass: ['snackbar-error'] })
    });
  }

  private loadDemoQueryOfQueryParameters(demoQueryId: string): void {
    this.removeQueryParameters();
    const demoQuery = this.demoQueries.find(candidate => candidate.id === demoQueryId);
    if (demoQuery) this.sparqlEditor.loadDemoQuery(demoQuery);
  }

  /** So that a reload of the page does not run the query again. */
  private removeQueryParameters(): void {
    this.router.navigate([], { queryParams: { savedQueryId: null, mode: null, demoQueryId: null }, queryParamsHandling: 'merge', replaceUrl: true });
  }
}
