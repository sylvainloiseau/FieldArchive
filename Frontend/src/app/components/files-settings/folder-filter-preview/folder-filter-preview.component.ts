import { Component, Input, OnChanges, OnDestroy } from '@angular/core';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { Subject, catchError, debounceTime, of, switchMap, takeUntil, tap } from 'rxjs';
import { DefinedFolderSettings, ExcludedItems, ExclusionReason, FolderFilterPreview } from '../../../models/defined-folder.model';
import { DefinedFolderHttpService } from '../../../services/defined-folder-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { countText } from '../../../shared/utils/file-texts';

const TEXT_BY_EXCLUSION_REASON: Record<ExclusionReason, string> = {
  HIDDEN_FILE: 'hidden', SYSTEM_FILE: 'system files', SIDECAR_FILE: 'sidecar files of lameta', EXCLUDED_PATTERN: 'left out by', NOT_AN_INCLUDED_PATTERN: 'no included pattern matches',
  NOT_AN_INCLUDED_MEDIA_KIND: 'another kind of file', SUBFOLDER: 'in a subfolder', SYMBOLIC_LINK: 'links to another place'
};

/** What the settings of a defined folder keep and leave out, with the rule that left each file out; nothing is saved. */
@Component({
  selector: 'app-folder-filter-preview',
  standalone: true,
  imports: [MatProgressBarModule],
  template: `
    <h3 class="section-label mb-1">Preview</h3>
    @if (isLoading) { <mat-progress-bar mode="indeterminate"></mat-progress-bar> }
    @if (errorMessage) { <p class="text-red-700">{{ errorMessage }}</p> }
    @if (preview; as preview) {
      <p><strong>{{ countText(preview.includedFileCount, 'file') }} included</strong>, {{ preview.leftOutFileCount }} left out@if (preview.leftOutFolderCount) {, {{ countText(preview.leftOutFolderCount, 'folder') }} not entered}.
        @if (preview.isTruncated) { <span class="text-amber-700">⚠ Too many files: only the first ones are read.</span> }</p>
      <div class="grid grid-cols-2 gap-4 mt-1 text-xs">
        <div>
          <div class="text-gray-500">Included, for example</div>
          <ul>@for (relativePath of preview.includedFileExamples; track relativePath) { <li class="break-all">{{ relativePath }}</li> } @empty { <li class="text-amber-700">nothing</li> }</ul>
        </div>
        <div>
          <div class="text-gray-500">Left out</div>
          <ul>@for (excludedItems of preview.excludedItems; track excludedItems.reason + excludedItems.pattern) {
            <li class="break-all"><span class="text-gray-900">{{ ruleTextOf(excludedItems) }}</span>: {{ countTextOf(excludedItems) }} <span class="text-gray-500">({{ excludedItems.examples.join(', ') }})</span></li>
          } @empty { <li class="text-gray-500">nothing</li> }</ul>
        </div>
      </div>
      @for (problem of preview.problems; track problem) { <p class="text-xs text-amber-700 break-all">⚠ {{ problem }}</p> }
    }
  `
})
export class FolderFilterPreviewComponent implements OnChanges, OnDestroy {
  @Input({ required: true }) rootPath: string | null = null;
  @Input({ required: true }) settings!: DefinedFolderSettings;
  /** Another value reads the folder again: the settings are edited in place. */
  @Input() settingsJson = '';

  preview: FolderFilterPreview | null = null;
  isLoading = false;
  errorMessage: string | null = null;
  readonly countText = countText;
  private readonly previewRequested$ = new Subject<void>();
  private readonly destroy$ = new Subject<void>();

  constructor(private definedFolderHttpService: DefinedFolderHttpService) {
    this.previewRequested$.pipe(
      debounceTime(500),
      tap(() => {
        this.isLoading = true;
        this.errorMessage = null;
      }),
      switchMap(() => !this.rootPath ? of(null) : this.definedFolderHttpService.previewFilter(this.rootPath, this.settings).pipe(catchError(httpError => {
        this.errorMessage = backendErrorMessageOf(httpError, 'The folder could not be read.');
        return of(null);
      }))),
      takeUntil(this.destroy$)
    ).subscribe(preview => {
      this.preview = preview;
      this.isLoading = false;
    });
  }

  ngOnChanges(): void {
    this.previewRequested$.next();
  }

  ngOnDestroy(): void {
    this.destroy$.next();
    this.destroy$.complete();
  }

  ruleTextOf(excludedItems: ExcludedItems): string {
    return excludedItems.pattern ? `${TEXT_BY_EXCLUSION_REASON[excludedItems.reason]} "${excludedItems.pattern}"` : TEXT_BY_EXCLUSION_REASON[excludedItems.reason];
  }

  countTextOf(excludedItems: ExcludedItems): string {
    return [excludedItems.fileCount ? countText(excludedItems.fileCount, 'file') : '', excludedItems.folderCount ? countText(excludedItems.folderCount, 'folder') : ''].filter(text => text).join(', ');
  }
}
