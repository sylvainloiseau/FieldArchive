import { Component, EventEmitter, Input, Output } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { DefinedFolder, DefinedFolderSettings, FileNameDateFormat, MediaKind } from '../../../models/defined-folder.model';
import { TextListInputComponent } from '../../../shared/ui/text-list-input.component';
import { LABEL_BY_FILE_NAME_DATE_FORMAT, MEDIA_KINDS, countText } from '../../../shared/utils/file-texts';
import { FolderFilterPreviewComponent } from '../folder-filter-preview/folder-filter-preview.component';

/** The name and the settings of a defined folder being edited; its path when it is a new one. */
export interface DefinedFolderDraft {
  /** null: a folder to create. */
  definedFolder: DefinedFolder | null;
  name: string;
  rootPath: string | null;
  settings: DefinedFolderSettings;
}

/** The form of a defined folder. It edits the draft in place and says so; its page saves. */
@Component({
  selector: 'app-defined-folder-editor',
  standalone: true,
  imports: [FormsModule, MatButtonModule, FolderFilterPreviewComponent, TextListInputComponent],
  template: `
    <div class="space-y-4 text-sm">
      @if (definedFolder && definedFolder.availability !== 'AVAILABLE') {
        <div class="p-3 rounded bg-amber-50 border border-amber-200 text-amber-800 space-y-2">
          <p>⚠ @if (definedFolder.availability === 'NOT_LOCATED') { {{ countText(definedFolder.associatedFileCount, 'file') }} of the data are in this folder, which has no path on this computer yet. }
            @else { {{ definedFolder.availabilityMessage || 'The folder cannot be read.' }} }</p>
          @if (definedFolder.suggestedRootPath) { <p class="break-all">Path given by its data source: <code>{{ definedFolder.suggestedRootPath }}</code></p> }
          <button mat-stroked-button type="button" (click)="pathChangeRequested.emit()">{{ definedFolder.availability === 'NOT_LOCATED' ? 'Choose its path…' : 'Change its path…' }}</button>
        </div>
      }
      @for (warning of definedFolder?.warnings ?? []; track warning) { <p class="text-amber-700">⚠ {{ warning }}</p> }

      <div class="grid grid-cols-[11rem_1fr] gap-x-4 gap-y-3 items-start">
        <label for="defined-folder-name" class="pt-1">Name</label>
        <div>
          <input id="defined-folder-name" type="text" [(ngModel)]="draft.name" (ngModelChange)="draftEdited.emit()" [disabled]="!areSettingsEnabled || isNameReadOnly" class="w-full px-2 py-1 border rounded border-gray-200 disabled:bg-gray-50">
          <p class="text-xs text-gray-500 mt-0.5">{{ isNameReadOnly ? 'Written by ' + definedFolder?.dataSourceShortName + ': it is changed there.' : 'Written in the data, unlike the path: the folder keeps it on every computer.' }}</p>
        </div>

        <span class="pt-1">Path on this computer</span>
        <div class="flex items-start gap-2">
          <span class="flex-1 px-2 py-1 rounded bg-gray-50 text-gray-700 break-all">{{ draft.rootPath || '—' }}</span>
          @if (areSettingsEnabled) { <button mat-stroked-button type="button" (click)="pathChangeRequested.emit()">Change…</button> }
        </div>

        <span class="pt-0.5">Subfolders</span>
        <label class="flex items-center gap-2"><input type="checkbox" [(ngModel)]="draft.settings.isRecursive" (ngModelChange)="draftEdited.emit()" [disabled]="!areSettingsEnabled"> include the files of the subfolders</label>

        <span class="pt-0.5">Kinds of files</span>
        <div>
          <div class="flex flex-wrap gap-3">
            @for (mediaKindChoice of mediaKinds; track mediaKindChoice.mediaKind) {
              <label class="flex items-center gap-1.5"><input type="checkbox" [checked]="isMediaKindIncluded(mediaKindChoice.mediaKind)" (change)="toggleMediaKind(mediaKindChoice.mediaKind)" [disabled]="!areSettingsEnabled"> {{ mediaKindChoice.glyph }} {{ mediaKindChoice.label }}</label>
            }
          </div>
          @if (!draft.settings.includedMediaKinds.length) { <p class="text-xs text-gray-500 mt-0.5">None ticked: every kind.</p> }
        </div>

        <span class="pt-1">Only these files</span>
        <div>
          <app-text-list-input [texts]="draft.settings.includedPatterns" (textsChange)="draft.settings.includedPatterns = $event; draftEdited.emit()" placeholder="*.wav" label="Included patterns" [isDisabled]="!areSettingsEnabled"></app-text-list-input>
          <p class="text-xs text-gray-500 mt-0.5">Empty: every file. <code>*.wav</code> in any folder, <code>Sessions/</code> a folder and its content, <code>**/raw/*.mp4</code> a path; the case is ignored.</p>
        </div>

        <span class="pt-1">Leave out</span>
        <app-text-list-input [texts]="draft.settings.excludedPatterns" (textsChange)="draft.settings.excludedPatterns = $event; draftEdited.emit()" placeholder="tmp/" label="Excluded patterns" [isDisabled]="!areSettingsEnabled"></app-text-list-input>

        <span class="pt-0.5">Also show</span>
        <div class="space-y-1">
          <label class="flex items-center gap-2"><input type="checkbox" [(ngModel)]="draft.settings.areHiddenFilesIncluded" (ngModelChange)="draftEdited.emit()" [disabled]="!areSettingsEnabled"> hidden files</label>
          <label class="flex items-center gap-2"><input type="checkbox" [(ngModel)]="draft.settings.areSidecarFilesIncluded" (ngModelChange)="draftEdited.emit()" [disabled]="!areSettingsEnabled"> the metadata files of lameta (.meta, .session, .person, .sprj)</label>
        </div>

        <label for="file-name-date-format" class="pt-1">Six-digit dates in names</label>
        <select id="file-name-date-format" [(ngModel)]="draft.settings.fileNameDateFormat" (ngModelChange)="draftEdited.emit()" [disabled]="!areSettingsEnabled" class="px-2 py-1 border rounded border-gray-200 bg-white">
          <option [ngValue]="null">not read: their order is ambiguous</option>
          @for (dateFormat of dateFormats; track dateFormat) { <option [ngValue]="dateFormat">{{ labelByDateFormat[dateFormat] }}</option> }
        </select>
      </div>

      @if (areSettingsEnabled && draft.rootPath) {
        <div class="p-3 rounded-lg border border-gray-200 bg-gray-50"><app-folder-filter-preview [rootPath]="draft.rootPath" [settings]="draft.settings" [settingsJson]="settingsJson"></app-folder-filter-preview></div>
      }
    </div>
  `
})
export class DefinedFolderEditorComponent {
  @Input({ required: true }) draft!: DefinedFolderDraft;
  @Output() draftEdited = new EventEmitter<void>();
  @Output() pathChangeRequested = new EventEmitter<void>();

  readonly mediaKinds = MEDIA_KINDS;
  readonly labelByDateFormat = LABEL_BY_FILE_NAME_DATE_FORMAT;
  readonly dateFormats = Object.keys(LABEL_BY_FILE_NAME_DATE_FORMAT) as FileNameDateFormat[];
  readonly countText = countText;

  get definedFolder(): DefinedFolder | null {
    return this.draft.definedFolder;
  }

  /** A folder that is not on this computer can only be located or deleted. */
  get areSettingsEnabled(): boolean {
    return !this.definedFolder || this.definedFolder.availability === 'AVAILABLE';
  }

  get isNameReadOnly(): boolean {
    return this.definedFolder?.dataSourceKind === 'EXTERNAL';
  }

  get settingsJson(): string {
    return JSON.stringify(this.draft.settings);
  }

  isMediaKindIncluded(mediaKind: MediaKind): boolean {
    return this.draft.settings.includedMediaKinds.includes(mediaKind);
  }

  toggleMediaKind(mediaKind: MediaKind): void {
    const includedMediaKinds = this.draft.settings.includedMediaKinds;
    this.draft.settings.includedMediaKinds = this.isMediaKindIncluded(mediaKind) ? includedMediaKinds.filter(includedMediaKind => includedMediaKind !== mediaKind) : [...includedMediaKinds, mediaKind];
    this.draftEdited.emit();
  }
}
