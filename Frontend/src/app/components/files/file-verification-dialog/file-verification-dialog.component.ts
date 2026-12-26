import { Component, DestroyRef, OnInit, inject } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { MatButtonModule } from '@angular/material/button';
import { MAT_DIALOG_DATA, MatDialogModule } from '@angular/material/dialog';
import { MatProgressBarModule } from '@angular/material/progress-bar';
import { EMPTY, Observable, expand, switchMap, timer } from 'rxjs';
import { FileVerification } from '../../../models/file-association.model';
import { FileAssociationActionsService } from '../../../services/file-association-actions.service';
import { FileHttpService } from '../../../services/file-http.service';
import { backendErrorMessageOf } from '../../../shared/utils/backend-error-message';
import { countText, sizeText } from '../../../shared/utils/file-texts';

export interface FileVerificationDialogData {
  definedFolderIri: string;
  definedFolderName: string;
}

const POLLING_INTERVAL_IN_MILLISECONDS = 700;

/** "Verify the files…": compares the associated files with their recorded size and checksum; it goes on when the dialog is closed. */
@Component({
  selector: 'app-file-verification-dialog',
  standalone: true,
  imports: [MatButtonModule, MatDialogModule, MatProgressBarModule],
  template: `
    <h2 mat-dialog-title>Verify the files of {{ dialogData.definedFolderName }}</h2>
    <mat-dialog-content class="text-sm space-y-3">
      <p class="text-gray-600">Every associated file is compared with the size and the checksum recorded when it was associated. With checksums, the files are read entirely.</p>
      @if (errorMessage) { <p class="p-2 rounded bg-red-50 border border-red-200 text-red-800">{{ errorMessage }}</p> }
      @if (verification; as verification) {
        @if (verification.state === 'RUNNING') {
          <mat-progress-bar mode="determinate" [value]="progressPercent"></mat-progress-bar>
          <p class="text-gray-500">{{ verification.checkedFileCount }} of {{ countText(verification.fileCount, 'file') }} · {{ sizeText(verification.readSizeInBytes) }} of {{ sizeText(verification.totalSizeInBytes) }} read</p>
        } @else {
          @if (verification.state === 'FAILED') { <p class="text-red-700">{{ verification.errorMessage }}</p> }
          @if (verification.state === 'CANCELLED') { <p class="text-amber-700">Cancelled after {{ countText(verification.checkedFileCount, 'file') }}.</p> }
          @if (!verification.alteredRelativePaths.length && !verification.missingRelativePaths.length) {
            <p class="text-emerald-700">✓ {{ countText(verification.checkedFileCount, 'file') }} checked, none altered nor missing.</p>
          }
          @if (verification.withoutChecksumFileCount) {
            <p class="text-gray-500">{{ countText(verification.withoutChecksumFileCount, 'file') }} compared by size only: no checksum was recorded (see the files settings).</p>
          }
        }
        @if (verification.alteredRelativePaths.length) {
          <section>
            <h3 class="font-semibold text-amber-700">⚠ {{ countText(verification.alteredRelativePaths.length, 'altered file') }}</h3>
            <ul class="max-h-48 overflow-y-auto text-xs">@for (relativePath of verification.alteredRelativePaths; track relativePath) { <li class="break-all">{{ relativePath }}</li> }</ul>
            <button mat-stroked-button class="mt-1" (click)="updateTechnicalProperties(verification.alteredRelativePaths)">These changes are intended: update their technical properties</button>
          </section>
        }
        @if (verification.missingRelativePaths.length) {
          <section>
            <h3 class="font-semibold text-red-700">{{ countText(verification.missingRelativePaths.length, 'missing file') }}</h3>
            <ul class="max-h-48 overflow-y-auto text-xs">@for (relativePath of verification.missingRelativePaths; track relativePath) { <li class="break-all">{{ relativePath }}</li> }</ul>
          </section>
        }
      }
    </mat-dialog-content>
    <mat-dialog-actions align="end">
      @if (verification?.state === 'RUNNING') { <button mat-stroked-button (click)="cancel()">Cancel the verification</button> }
      @if (verification?.state !== 'RUNNING') { <button mat-stroked-button (click)="start()">{{ verification ? 'Verify again' : 'Verify' }}</button> }
      <button mat-flat-button color="primary" mat-dialog-close>Close</button>
    </mat-dialog-actions>
  `
})
export class FileVerificationDialogComponent implements OnInit {
  readonly dialogData = inject<FileVerificationDialogData>(MAT_DIALOG_DATA);
  private readonly fileHttpService = inject(FileHttpService);
  private readonly fileAssociationActionsService = inject(FileAssociationActionsService);
  private readonly destroyRef = inject(DestroyRef);

  verification: FileVerification | null = null;
  errorMessage: string | null = null;
  readonly countText = countText;
  readonly sizeText = sizeText;

  ngOnInit(): void {
    this.start();
  }

  /** A verification that runs already goes on. */
  start(): void {
    this.errorMessage = null;
    this.followingUntilTheEnd(this.fileHttpService.startVerification(this.dialogData.definedFolderIri)).pipe(takeUntilDestroyed(this.destroyRef)).subscribe({
      next: verification => this.verification = verification,
      error: httpError => this.errorMessage = backendErrorMessageOf(httpError, 'The files could not be verified.')
    });
  }

  private followingUntilTheEnd(startRequest: Observable<FileVerification>): Observable<FileVerification> {
    return startRequest.pipe(expand(verification => verification.state !== 'RUNNING' ? EMPTY
      : timer(POLLING_INTERVAL_IN_MILLISECONDS).pipe(switchMap(() => this.fileHttpService.getVerification(this.dialogData.definedFolderIri)))));
  }

  cancel(): void {
    this.fileHttpService.cancelVerification(this.dialogData.definedFolderIri).subscribe({ error: () => {} });
  }

  updateTechnicalProperties(relativePaths: string[]): void {
    this.fileAssociationActionsService.updateTechnicalProperties(this.dialogData.definedFolderIri, relativePaths).subscribe(() => {
      if (this.verification) this.verification = { ...this.verification, alteredRelativePaths: [] };
    });
  }

  get progressPercent(): number {
    if (!this.verification) return 0;
    if (this.verification.totalSizeInBytes) return 100 * this.verification.readSizeInBytes / this.verification.totalSizeInBytes;
    return this.verification.fileCount ? 100 * this.verification.checkedFileCount / this.verification.fileCount : 100;
  }
}
