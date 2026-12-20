import { Injectable } from '@angular/core';
import { MatSnackBar } from '@angular/material/snack-bar';
import { SavedFileType } from '../../types/electron';

/**
 * Saves a file made by the page (an export): through the save dialog of the Electron bridge, else as a download in a
 * plain browser; the outcome is told in the snackbar.
 */
@Injectable({
  providedIn: 'root'
})
export class FileSaveService {

  constructor(private snackBar: MatSnackBar) {}

  async saveTextFile(fileText: string, suggestedFileName: string, savedFileType: SavedFileType, mimeType: string): Promise<void> {
    const fileBlob = new Blob([fileText], { type: mimeType });
    if (window.electronAPI?.saveFile) {
      const fileBytes = new Uint8Array(await fileBlob.arrayBuffer());
      const saveFileResult = await window.electronAPI.saveFile(fileBytes, suggestedFileName, savedFileType);
      if (saveFileResult.wasSaved) {
        this.snackBar.open(`Saved to ${saveFileResult.filePath ?? suggestedFileName}.`, 'Close', { duration: 4000, panelClass: ['snackbar-success'] });
      } else if (!saveFileResult.wasCancelled) {
        this.snackBar.open('The file could not be saved: ' + (saveFileResult.errorMessage ?? 'unknown error'), 'Close', { duration: 8000, panelClass: ['snackbar-error'] });
      }
      return;
    }
    const objectUrl = URL.createObjectURL(fileBlob);
    const downloadLink = document.createElement('a');
    downloadLink.href = objectUrl;
    downloadLink.download = suggestedFileName;
    document.body.appendChild(downloadLink);
    downloadLink.click();
    document.body.removeChild(downloadLink);
    URL.revokeObjectURL(objectUrl);
  }
}
