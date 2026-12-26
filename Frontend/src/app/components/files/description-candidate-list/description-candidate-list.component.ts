import { Component, ElementRef, EventEmitter, Input, OnChanges, OnDestroy, Output, SimpleChanges, ViewChild } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { Subject, catchError, debounceTime, merge, of, switchMap, takeUntil, tap } from 'rxjs';
import { DescriptionCandidate } from '../../../models/file-association.model';
import { DescribedEntity, DescriptionLevel } from '../../../models/folder-item.model';
import { FileHttpService } from '../../../services/file-http.service';
import { SourceBadgeComponent } from '../../../shared/ui/source-badge.component';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { GLYPH_BY_LEVEL, countText, reasonText, typeLabelOfEntity } from '../../../shared/utils/file-texts';

type DateSpan = 'SAME_DAY' | 'ONE_WEEK' | 'ONE_MONTH' | 'ANY';

const DAY_COUNT_BY_DATE_SPAN: Record<Exclude<DateSpan, 'ANY'>, number> = { SAME_DAY: 0, ONE_WEEK: 7, ONE_MONTH: 31 };

/**
 * The entities proposed for a file or folder, best first, each with its reasons. Without text nor dates they are the
 * suggestions of the backend; a text or dates make it a search. Every row has a button (`actionLabelOf`), or a radio
 * button when the list is a choice (`isChoice`).
 */
@Component({
  selector: 'app-description-candidate-list',
  standalone: true,
  imports: [FormsModule, MatButtonModule, MatProgressBarModule, SourceBadgeComponent],
  template: `
    <div class="space-y-2">
      <div class="flex flex-wrap items-center gap-1.5 text-xs">
        <input #searchInput type="search" [(ngModel)]="searchText" (ngModelChange)="searchChanged$.next()" (keydown)="$event.stopPropagation()" [attr.aria-label]="searchPlaceholder"
               [placeholder]="searchPlaceholder" class="flex-1 min-w-32 px-2 py-1 text-sm border rounded border-gray-200">
        @if (areDatesShown) {
          <input type="date" [(ngModel)]="fromDate" (ngModelChange)="searchChanged$.next()" (keydown)="$event.stopPropagation()" aria-label="From" class="px-1 py-1 border rounded border-gray-200">
          <span class="text-gray-400">to</span>
          <input type="date" [(ngModel)]="toDate" (ngModelChange)="searchChanged$.next()" (keydown)="$event.stopPropagation()" aria-label="To" class="px-1 py-1 border rounded border-gray-200">
          @if (estimatedDate) {
            <select [ngModel]="dateSpan" (ngModelChange)="useDateSpan($event)" (keydown)="$event.stopPropagation()" aria-label="Dates around the date of the file" class="px-1 py-1 border rounded border-gray-200 bg-white">
              <option value="ANY">any date</option>
              <option value="SAME_DAY">same day</option>
              <option value="ONE_WEEK">± 1 week</option>
              <option value="ONE_MONTH">± 1 month</option>
            </select>
          }
        }
      </div>
      @if (isLoading) { <mat-progress-bar mode="indeterminate"></mat-progress-bar> }
      @if (errorMessage) { <p class="text-xs text-red-700">{{ errorMessage }}</p> }

      <ul class="divide-y divide-gray-100">
        @for (candidate of candidates; track candidate.entity.iri) {
          <li class="py-1.5 text-sm" [class.bg-blue-50]="isChoice && candidate.entity.iri === chosenEntityIri">
            <div class="flex items-start gap-1.5">
              @if (isChoice) {
                <input type="radio" class="mt-1" [checked]="candidate.entity.iri === chosenEntityIri" (change)="candidateChosen.emit(candidate)" [attr.aria-label]="candidate.entity.name">
              }
              <div class="min-w-0 flex-1" [class.cursor-pointer]="isChoice" (click)="isChoice && candidateChosen.emit(candidate)">
                <div class="flex items-center gap-1.5 min-w-0">
                  <span class="text-gray-400 shrink-0" aria-hidden="true">{{ glyphByLevel[candidate.entity.level] }}</span>
                  <button type="button" class="font-medium truncate hover:underline text-left cursor-pointer" [title]="'Open ' + candidate.entity.name"
                          (click)="$event.stopPropagation(); entityOpenRequested.emit(candidate.entity)">{{ candidate.entity.name }}</button>
                  <app-source-badge class="shrink-0" [dataSourceKind]="candidate.entity.dataSourceKind" [dataSourceShortName]="candidate.entity.dataSourceShortName"></app-source-badge>
                </div>
                <div class="text-xs text-gray-500">
                  {{ typeLabelOfEntity(candidate.entity) }}@if (candidate.entity.date) { · {{ candidate.entity.date }} }@if (candidate.fileCount) { · {{ countText(candidate.fileCount, 'file') }} }
                  @if (chainTextOf(candidate); as chainText) { <span class="text-gray-400"> › {{ chainText }}</span> }
                </div>
                @if (candidate.reasons.length) { <div class="text-xs text-emerald-700">{{ reasonsTextOf(candidate) }}</div> }
              </div>
            </div>
            @if (!isChoice) {
              <button mat-stroked-button type="button" class="mt-1 text-xs!" [disabled]="isDisabled" (click)="candidateChosen.emit(candidate)">{{ actionLabelOf(candidate) }}</button>
            }
          </li>
        } @empty {
          @if (!isLoading && !errorMessage) { <li class="py-2 text-xs text-gray-500">{{ isSearch ? 'Nothing found.' : 'No suggestion: search by name.' }}</li> }
        }
      </ul>
    </div>
  `
})
export class DescriptionCandidateListComponent implements OnChanges, OnDestroy {
  @Input({ required: true }) definedFolderIri!: string;
  /** null: a search that does not concern an item. */
  @Input() relativePath: string | null = null;
  /** null: every level. */
  @Input() level: DescriptionLevel | null = null;
  /** YYYY-MM-DD: the span of dates is centred on it. */
  @Input() estimatedDate: string | null = null;
  @Input() isChoice = false;
  @Input() chosenEntityIri: string | null = null;
  @Input() isDisabled = false;
  @Input() actionLabelOf: (candidate: DescriptionCandidate) => string = () => 'Associate';
  /** Another value reloads the list: an association changed. */
  @Input() reloadCount = 0;
  @Output() candidateChosen = new EventEmitter<DescriptionCandidate>();
  @Output() entityOpenRequested = new EventEmitter<DescribedEntity>();
  @ViewChild('searchInput') searchInput?: ElementRef<HTMLInputElement>;

  searchText = '';
  fromDate = '';
  toDate = '';
  dateSpan: DateSpan = 'ANY';
  candidates: DescriptionCandidate[] = [];
  isLoading = false;
  errorMessage: string | null = null;
  readonly glyphByLevel = GLYPH_BY_LEVEL;
  readonly typeLabelOfEntity = typeLabelOfEntity;
  readonly countText = countText;
  readonly searchChanged$ = new Subject<void>();
  private readonly reloadRequested$ = new Subject<void>();
  private readonly destroy$ = new Subject<void>();

  constructor(private fileHttpService: FileHttpService) {
    merge(this.reloadRequested$, this.searchChanged$.pipe(debounceTime(300))).pipe(
      tap(() => {
        this.isLoading = true;
        this.errorMessage = null;
      }),
      switchMap(() => this.fileHttpService.findCandidates({
        definedFolderIri: this.definedFolderIri, relativePath: this.relativePath, level: this.level, searchText: this.searchText.trim(),
        from: this.fromDate || null, to: this.toDate || null
      }).pipe(catchError(httpError => {
        this.errorMessage = backendErrorMessageOf(httpError, 'The entities could not be read.');
        return of([]);
      }))),
      takeUntil(this.destroy$)
    ).subscribe(candidates => {
      this.candidates = candidates;
      this.isLoading = false;
    });
  }

  ngOnChanges(changes: SimpleChanges): void {
    if (changes['relativePath'] || changes['definedFolderIri']) {
      this.searchText = '';
      this.fromDate = '';
      this.toDate = '';
      this.dateSpan = 'ANY';
      this.candidates = [];
    }
    if (changes['relativePath'] || changes['definedFolderIri'] || changes['level'] || changes['reloadCount']) this.reloadRequested$.next();
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  get isSearch(): boolean {
    return !!(this.searchText.trim() || this.fromDate || this.toDate);
  }

  get areDatesShown(): boolean {
    return this.level === null || this.level === 'EVENT';
  }

  get searchPlaceholder(): string {
    return this.level === null ? 'Search an entity…' : 'Filter by name…';
  }

  focusSearch(): void {
    this.searchInput?.nativeElement.focus();
  }

  useDateSpan(dateSpan: DateSpan): void {
    this.dateSpan = dateSpan;
    const shiftedDate = (dayCount: number): string => {
      const date = new Date(`${this.estimatedDate}T12:00:00Z`);
      date.setUTCDate(date.getUTCDate() + dayCount);
      return date.toISOString().substring(0, 10);
    };
    const dayCount = dateSpan === 'ANY' ? null : DAY_COUNT_BY_DATE_SPAN[dateSpan];
    this.fromDate = dayCount === null ? '' : shiftedDate(-dayCount);
    this.toDate = dayCount === null ? '' : shiftedDate(dayCount);
    this.reloadRequested$.next();
  }

  chainTextOf(candidate: DescriptionCandidate): string {
    return [...candidate.recordResources, ...candidate.events].map(entity => entity.date ? `${entity.name} · ${entity.date}` : entity.name).join(' › ');
  }

  reasonsTextOf(candidate: DescriptionCandidate): string {
    return candidate.reasons.map(reasonText).join(', ');
  }
}
