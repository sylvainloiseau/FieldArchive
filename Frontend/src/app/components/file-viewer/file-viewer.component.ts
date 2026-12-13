import { Component, OnInit, inject } from '@angular/core';
import { CommonModule } from '@angular/common';
import { FormsModule } from '@angular/forms';

import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { ChosenFileType } from '../../../types/electron';

type PreviewableFileKind = 'image' | 'video' | 'audio' | 'pdf' | 'unknown';

/** The extensions (lower case, without the dot) the viewer previews, by kind of file. */
const PREVIEWABLE_EXTENSIONS_BY_FILE_KIND: Record<Exclude<PreviewableFileKind, 'unknown'>, string[]> = {
  image: ['png', 'jpg', 'jpeg', 'gif', 'webp'],
  video: ['mp4', 'webm', 'ogv'],
  audio: ['mp3', 'wav', 'ogg', 'oga'],
  pdf: ['pdf']
};

/** The file types the chooser offers: the previewable files first, then every file. */
const CHOSEN_FILE_TYPES: ChosenFileType[] = [
  { name: 'Previewable files', extensions: Object.values(PREVIEWABLE_EXTENSIONS_BY_FILE_KIND).flat() },
  { name: 'All files', extensions: ['*'] }
];

import {MAT_DIALOG_DATA, MatDialogModule, MatDialogRef} from '@angular/material/dialog';
import {MatButtonModule} from '@angular/material/button';

/** The data of the file viewer opened as a dialog: `{ path, readOnly }`, or a bare path. */
export type FileViewerDialogData = { path: string; readOnly?: boolean } | string;

/** Previews a local file: the /files page, and a dialog of the entity editor. */
@Component({
  selector: 'app-file-viewer',
  imports: [CommonModule, FormsModule, MatDialogModule, MatButtonModule],
  templateUrl: './file-viewer.component.html'
})
export class FileViewerComponent implements OnInit {

  shownFilePath: string = '';

  public fileViewerDialogData: FileViewerDialogData | null = inject(MAT_DIALOG_DATA, { optional: true });
  private dialogRef: MatDialogRef<FileViewerComponent> | null = inject(MatDialogRef, { optional: true });
  public isOpenedAsDialog: boolean = false;
  /** Opened on a value the user cannot change (external source): no "Use this file". */
  public isReadOnlyFileLink: boolean = false;
  /** Picking a file needs the Electron bridge (desktop application). */
  public canChooseFileWithElectron: boolean = !!window.electronAPI?.chooseFilePath;

  shownFileUrl: string = '';
  trustedShownFileUrl: SafeResourceUrl | null = null; // important to avoid security errors from Angular when using the URL in an iframe or video/audio tag

  shownFileKind: PreviewableFileKind = 'unknown';

  constructor(private domSanitizer: DomSanitizer) {}

  ngOnInit() {
    this.isOpenedAsDialog = this.dialogRef?.componentInstance === this;

    if (this.isOpenedAsDialog) {
      // the editor passes { path, readOnly }; a plain path is still accepted
      const filePath = typeof this.fileViewerDialogData === 'string' ? this.fileViewerDialogData : (this.fileViewerDialogData?.path ?? '');
      this.isReadOnlyFileLink = typeof this.fileViewerDialogData === 'object' && !!this.fileViewerDialogData?.readOnly;
      this.showFileOrChooseOne(filePath);
    }
  }

  previewableFileKindOf(filePath: string): PreviewableFileKind {
    const extension = filePath.split('.').pop()?.toLowerCase();

    if (!extension) return 'unknown';

    const previewableFileKind = (Object.keys(PREVIEWABLE_EXTENSIONS_BY_FILE_KIND) as Exclude<PreviewableFileKind, 'unknown'>[])
      .find(fileKind => PREVIEWABLE_EXTENSIONS_BY_FILE_KIND[fileKind].includes(extension));
    return previewableFileKind ?? 'unknown';
  }

  async showFileOrChooseOne(filePathOrEmptyToChoose: string) {

    if (filePathOrEmptyToChoose === '' && !this.canChooseFileWithElectron) return;
    let filePath = filePathOrEmptyToChoose !== '' ? filePathOrEmptyToChoose : await window.electronAPI?.chooseFilePath(CHOSEN_FILE_TYPES);

    if (filePath) {
      this.shownFilePath = filePath;

      this.shownFileUrl = `file://${encodeURI(filePath.replace(/\\/g, '/'))}`;
      //sanitize for iframe/video/audio usage
      this.trustedShownFileUrl = this.domSanitizer.bypassSecurityTrustResourceUrl(this.shownFileUrl);

      this.shownFileKind = this.previewableFileKindOf(filePath);

    }
  }

  closeWithShownFilePath() {
    console.log('closeWithShownFilePath CALLED, dialogRef:', this.dialogRef, 'shownFilePath:', this.shownFilePath);
    if (this.dialogRef) {
      this.dialogRef.close(this.shownFilePath);
    }
  }


}
