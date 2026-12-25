import { Component, OnInit } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';
import { MatButtonModule } from '@angular/material/button';
import { MatDialogModule, MatDialogRef } from '@angular/material/dialog';
import { MatFormFieldModule } from '@angular/material/form-field';
import { MatInputModule } from '@angular/material/input';
import { MatSnackBar } from '@angular/material/snack-bar';
import { ApplicationPreferencesHttpService } from '../../services/application-preferences-http.service';
import { backendErrorMessageOf } from '../../shared/utils/backend-error-message';

/** The largest maximum drop-down size (the same as the backend's). */
const LARGEST_MAXIMUM_DROP_DOWN_SIZE = 10000;

/** Edits the application preferences (opened from the header); closes once they are saved. */
@Component({
  selector: 'app-preferences-dialog',
  standalone: true,
  imports: [CommonModule, FormsModule, MatButtonModule, MatDialogModule, MatFormFieldModule, MatInputModule],
  templateUrl: './preferences-dialog.component.html'
})
export class PreferencesDialogComponent implements OnInit {

  readonly largestMaximumDropDownSize = LARGEST_MAXIMUM_DROP_DOWN_SIZE;

  maximumDropDownSize: number | null = null;
  isSaving = false;

  constructor(public dialogRef: MatDialogRef<PreferencesDialogComponent>,
              private applicationPreferencesHttpService: ApplicationPreferencesHttpService,
              private snackBar: MatSnackBar) {}

  ngOnInit(): void {
    this.maximumDropDownSize = this.applicationPreferencesHttpService.currentApplicationPreferences.maximumDropDownSize;
    this.applicationPreferencesHttpService.reloadApplicationPreferences().subscribe({
      next: (applicationPreferences) => this.maximumDropDownSize = applicationPreferences.maximumDropDownSize,
      error: () => {}
    });
  }

  get isMaximumDropDownSizeValid(): boolean {
    return this.maximumDropDownSize != null && Number.isInteger(this.maximumDropDownSize)
      && this.maximumDropDownSize >= 1 && this.maximumDropDownSize <= LARGEST_MAXIMUM_DROP_DOWN_SIZE;
  }

  saveApplicationPreferences(): void {
    if (!this.isMaximumDropDownSizeValid || this.isSaving) return;
    this.isSaving = true;
    this.applicationPreferencesHttpService.updateApplicationPreferences({ maximumDropDownSize: this.maximumDropDownSize! }).subscribe({
      next: () => {
        this.isSaving = false;
        this.snackBar.open('Preferences saved.', 'Close', { duration: 3000, panelClass: ['snackbar-success'] });
        this.dialogRef.close(true);
      },
      error: (error) => {
        this.isSaving = false;
        this.snackBar.open(backendErrorMessageOf(error, 'Could not save the preferences.'), 'Close', { duration: 6000, panelClass: ['snackbar-error'] });
      }
    });
  }
}
