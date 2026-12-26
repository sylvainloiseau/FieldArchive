import { Component, OnInit, inject } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { DefinedFolder } from '../../../models/defined-folder.model';
import { RelinkCandidate, RelinkRequest, RelinkResult } from '../../../models/file-association.model';
import { FolderItem } from '../../../models/folder-item.model';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { LABEL_BY_RELINK_REASON, countText, sizeText } from '../../../shared/utils/file-texts';

export interface RelinkDialogData {
  item: FolderItem;
  definedFolders: DefinedFolder[];
}

/** Gives its new path to a missing file or folder; a folder brings everything that was in it. Closes with true when written. */
@Component({
  selector: 'app-relink-dialog',
  standalone: true,
  imports: [DatePipe, FormsModule, MatButtonModule, MatDialogModule, MatProgressBarModule],
  template: `
    <h2 mat-dialog-title>Where is {{ dialogData.item.name }}?</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <p class="text-gray-600 break-all">{{ dialogData.item.relativePath }} is no longer there.
        @if (dialogData.item.itemKind === 'FOLDER') { Its new path is given to everything that was in it. }</p>
      @if (isLoading) { <p class="text-xs text-gray-500">Looking for it in the scanned folders…</p><mat-progress-bar mode="indeterminate"></mat-progress-bar> }
      <ul class="divide-y divide-gray-100">
        @for (candidate of relinkCandidates; track candidate.definedFolderIri + candidate.relativePath) {
          <li>
            <label class="flex items-start gap-2 py-1.5 cursor-pointer">
              <input type="radio" name="relink-candidate" class="mt-1" [checked]="candidate.definedFolderIri === newDefinedFolderIri && candidate.relativePath === newRelativePath" (change)="useCandidate(candidate)">
              <span class="min-w-0">
                <span class="break-all">{{ nameOfDefinedFolder(candidate.definedFolderIri) }}/{{ candidate.relativePath }}</span>
                <span class="block text-xs text-gray-500"><span class="text-emerald-700">{{ labelByRelinkReason[candidate.reason] }}</span>
                  @if (candidate.sizeInBytes !== null) { · {{ sizeText(candidate.sizeInBytes) }} } · {{ candidate.modifiedAt | date:'mediumDate' }}
                  @if (candidate.isAlreadyAssociated) { <span class="text-amber-700"> · already associated</span> }</span>
              </span>
            </label>
          </li>
        } @empty { @if (!isLoading) { <li class="text-gray-500">Nothing with this name or this content was found.</li> } }
      </ul>
      <div class="space-y-1">
        <div class="section-label">New path</div>
        <div class="flex gap-2">
          <select [(ngModel)]="newDefinedFolderIri" (ngModelChange)="dryRunResult = null" aria-label="Defined folder" class="px-2 py-1 border rounded border-gray-200 bg-white">
            @for (definedFolder of availableDefinedFolders; track definedFolder.iri) { <option [value]="definedFolder.iri">{{ definedFolder.name }}</option> }
          </select>
          <input type="text" [(ngModel)]="newRelativePath" (ngModelChange)="dryRunResult = null" aria-label="Relative path" placeholder="Sessions/S03/S3.wav" class="flex-1 px-2 py-1 border rounded border-gray-200">
        </div>
      </div>
      @if (dryRunResult; as dryRunResult) {
        <p [class]="dryRunResult.foundFileCount === dryRunResult.pathCount ? 'text-emerald-700' : 'text-amber-700'">
          {{ dryRunResult.foundFileCount }} of {{ countText(dryRunResult.pathCount, 'path') }} found there.
          @if (dryRunResult.missingPathExamples.length) { Not found: {{ dryRunResult.missingPathExamples.join(', ') }}. }
        </p>
        @for (warning of dryRunResult.warnings; track warning) { <p class="text-amber-700">⚠ {{ warning }}</p> }
      }
      @if (errorMessage) { <p class="p-2 rounded bg-red-50 border border-red-200 text-red-800">{{ errorMessage }}</p> }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      <button mat-button mat-dialog-close>Cancel</button>
      @if (!dryRunResult) {
        <button mat-flat-button color="primary" [disabled]="!newRelativePath.trim() || isSaving" (click)="check()">Check</button>
      } @else {
        <button mat-flat-button color="primary" [disabled]="isSaving" (click)="relink()">Relink</button>
      }
    </mat-dialog-actions>
  `
})
export class RelinkDialogComponent implements OnInit {
  readonly dialogData = inject<RelinkDialogData>(MAT_DIALOG_DATA);
  readonly dialogRef = inject<MatDialogRef<RelinkDialogComponent, boolean>>(MatDialogRef);
  private readonly fileHttpService = inject(FileHttpService);
  private readonly fileAssociationActionsService = inject(FileAssociationActionsService);

  readonly availableDefinedFolders = this.dialogData.definedFolders.filter(definedFolder => definedFolder.availability === 'AVAILABLE');
  readonly labelByRelinkReason = LABEL_BY_RELINK_REASON;
  readonly sizeText = sizeText;
  readonly countText = countText;
  relinkCandidates: RelinkCandidate[] = [];
  newDefinedFolderIri = this.dialogData.item.definedFolderIri;
  newRelativePath = '';
  dryRunResult: RelinkResult | null = null;
  isLoading = true;
  isSaving = false;
  errorMessage: string | null = null;

  ngOnInit(): void {
    this.fileHttpService.findRelinkCandidates(this.dialogData.item.definedFolderIri, this.dialogData.item.relativePath).subscribe({
      next: relinkCandidates => {
        this.relinkCandidates = relinkCandidates;
        this.isLoading = false;
        const bestCandidate = relinkCandidates[0];
        if (bestCandidate && bestCandidate.reason !== 'SAME_NAME' && !bestCandidate.isAlreadyAssociated && !this.newRelativePath) this.useCandidate(bestCandidate);
      },
      error: httpError => {
        this.isLoading = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The other folders could not be searched.');
      }
    });
  }

  nameOfDefinedFolder(definedFolderIri: string): string {
    return this.dialogData.definedFolders.find(definedFolder => definedFolder.iri === definedFolderIri)?.name ?? '';
  }

  useCandidate(relinkCandidate: RelinkCandidate): void {
    this.newDefinedFolderIri = relinkCandidate.definedFolderIri;
    this.newRelativePath = relinkCandidate.relativePath;
    this.check();
  }

  private get relinkRequest(): RelinkRequest {
    return {
      definedFolderIri: this.dialogData.item.definedFolderIri, relativePath: this.dialogData.item.relativePath,
      newDefinedFolderIri: this.newDefinedFolderIri, newRelativePath: this.newRelativePath.trim()
    };
  }

  check(): void {
    this.isSaving = true;
    this.errorMessage = null;
    this.dryRunResult = null;
    this.fileHttpService.relink(this.relinkRequest, true).subscribe({
      next: dryRunResult => {
        this.dryRunResult = dryRunResult;
        this.isSaving = false;
      },
      error: httpError => {
        this.isSaving = false;
        this.errorMessage = backendErrorMessageOf(httpError, 'The path could not be checked.');
      }
    });
  }

  relink(): void {
    this.isSaving = true;
    this.fileAssociationActionsService.relink(this.relinkRequest).subscribe({ next: () => this.dialogRef.close(true), complete: () => this.isSaving = false });
  }
}
