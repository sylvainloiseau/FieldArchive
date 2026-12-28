import { Component, inject } from '@angular/core';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { SureSuggestion, SureSuggestionKind } from '../../../models/file-association.model';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { fileNameOf, parentPathOf } from '../../../shared/utils/file-paths';
import { countText } from '../../../shared/utils/file-texts';

export interface SureSuggestionsDialogData {
  definedFolderIri: string;
  sureSuggestions: SureSuggestion[];
}

const SUGGESTION_GROUPS: { kind: SureSuggestionKind; title: string }[] = [
  { kind: 'SAME_PATH', title: 'The instantiation gives the path of the file' },
  { kind: 'SAME_LOCATION', title: 'In the folder of an instantiation that does not include them' },
  { kind: 'SPLIT_RECORDING', title: 'Parts of one recording' },
  { kind: 'TRANSCRIPTION', title: 'Transcriptions, with a record of their own linked to that of the recording' }
];

/** The sure suggestions of a folder, all ticked, before they are accepted in one change. Closes with true when written. */
@Component({
  selector: 'app-sure-suggestions-dialog',
  standalone: true,
  imports: [MatButtonModule, MatDialogModule],
  template: `
    <h2 mat-dialog-title>Sure suggestions</h2>
    <mat-dialog-content class="text-sm space-y-4">
      @for (group of groups; track group.kind) {
        <section>
          <label class="flex items-center gap-2 font-semibold border-b border-gray-200 pb-1">
            <input type="checkbox" [checked]="chosenCountOf(group.suggestions) === group.suggestions.length" [indeterminate]="chosenCountOf(group.suggestions) > 0 && chosenCountOf(group.suggestions) < group.suggestions.length"
                   (change)="setChosen(group.suggestions, chosenCountOf(group.suggestions) < group.suggestions.length)">
            {{ group.title }} <span class="text-xs text-gray-400">{{ group.suggestions.length }}</span>
          </label>
          <ul class="max-h-64 overflow-y-auto divide-y divide-gray-100">
            @for (suggestion of group.suggestions; track suggestion.suggestionId) {
              <li>
                <label class="flex items-start gap-2 py-1 cursor-pointer">
                  <input type="checkbox" class="mt-1" [checked]="chosenSuggestionIds.has(suggestion.suggestionId)" (change)="setChosen([suggestion], !chosenSuggestionIds.has(suggestion.suggestionId))">
                  <span class="min-w-0">
                    <span class="font-medium">{{ namesTextOf(suggestion) }}</span>
                    <span class="text-gray-400"> {{ parentPathOf(suggestion.relativePaths[0]) }}</span>
                    <span class="block text-xs text-gray-500">→ {{ suggestion.entity ? suggestion.entity.name : suggestion.kind === 'TRANSCRIPTION' ? 'its recording is described too' : 'one new instantiation' }}
                      · <span class="text-emerald-700">{{ suggestion.explanation }}</span></span>
                  </span>
                </label>
              </li>
            }
          </ul>
        </section>
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      <button mat-flat-button color="primary" [disabled]="!chosenSuggestionIds.size || isSaving" (click)="accept()">Accept {{ chosenSuggestionIds.size }}</button>
    </mat-dialog-actions>
  `
})
export class SureSuggestionsDialogComponent {
  readonly dialogData = inject<SureSuggestionsDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<SureSuggestionsDialogComponent, boolean>>(MatDialogRef);
  private readonly fileAssociationActionsService = inject(FileAssociationActionsService);

  readonly groups = SUGGESTION_GROUPS.map(group => ({ ...group, suggestions: this.dialogData.sureSuggestions.filter(suggestion => suggestion.kind === group.kind) }))
    .filter(group => group.suggestions.length > 0);
  readonly chosenSuggestionIds = new Set(this.dialogData.sureSuggestions.map(suggestion => suggestion.suggestionId));
  readonly parentPathOf = parentPathOf;
  isSaving = false;

  chosenCountOf(suggestions: SureSuggestion[]): number {
    return suggestions.filter(suggestion => this.chosenSuggestionIds.has(suggestion.suggestionId)).length;
  }

  setChosen(suggestions: SureSuggestion[], isChosen: boolean): void {
    for (const suggestion of suggestions) {
      if (isChosen) this.chosenSuggestionIds.add(suggestion.suggestionId);
      else this.chosenSuggestionIds.delete(suggestion.suggestionId);
    }
  }

  namesTextOf(suggestion: SureSuggestion): string {
    const fileNames = suggestion.relativePaths.map(fileNameOf);
    return fileNames.length <= 4 ? fileNames.join(', ') : `${fileNames.slice(0, 3).join(', ')} and ${countText(fileNames.length - 3, 'other file')}`;
  }

  accept(): void {
    this.isSaving = true;
    this.fileAssociationActionsService.acceptSureSuggestions(this.dialogData.definedFolderIri, [...this.chosenSuggestionIds])
      .subscribe({ next: () => this.dialogRef.close(true), complete: () => this.isSaving = false });
  }
}
