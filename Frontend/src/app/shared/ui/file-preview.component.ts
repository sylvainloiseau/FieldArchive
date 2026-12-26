import { Component, Input, OnChanges } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { extensionOf, fileUrlOf } from '../utils/file-paths';

type PreviewableFileKind = 'image' | 'video' | 'audio' | 'pdf';

/** The extensions (lower case, without the dot) that Chromium shows, by kind of file. */
export const PREVIEWABLE_EXTENSIONS_BY_FILE_KIND: Record<PreviewableFileKind, string[]> = {
  image: ['png', 'jpg', 'jpeg', 'gif', 'webp', 'bmp', 'svg'],
  video: ['mp4', 'm4v', 'webm', 'ogv', 'mov'],
  audio: ['mp3', 'wav', 'ogg', 'oga', 'opus', 'flac', 'm4a', 'aac'],
  pdf: ['pdf']
};

export function previewableFileKindOf(filePath: string): PreviewableFileKind | null {
  const extension = extensionOf(filePath);
  const fileKinds = Object.keys(PREVIEWABLE_EXTENSIONS_BY_FILE_KIND) as PreviewableFileKind[];
  return fileKinds.find(fileKind => PREVIEWABLE_EXTENSIONS_BY_FILE_KIND[fileKind].includes(extension)) ?? null;
}

/** Shows a local image, video, audio or PDF file; a sentence for the other kinds. Local files only show inside Electron. */
@Component({
  selector: 'app-file-preview',
  standalone: true,
  template: `
    @if (fileKind && !isUnreadable) {
      @switch (fileKind) {
        @case ('image') { <img [src]="fileUrl" (error)="isUnreadable = true" alt="" class="max-w-full object-contain" [style.max-height]="maximumHeight"> }
        @case ('video') { <video [src]="trustedFileUrl" (error)="isUnreadable = true" controls preload="metadata" class="max-w-full" [style.max-height]="maximumHeight"></video> }
        @case ('audio') { <audio [src]="trustedFileUrl" (error)="isUnreadable = true" controls preload="metadata" class="w-full"></audio> }
        @case ('pdf') { <iframe [src]="trustedFileUrl" title="Preview of the document" class="w-full" [style.height]="maximumHeight"></iframe> }
      }
    } @else {
      <p class="text-xs text-gray-500 italic">{{ messageWithoutPreview }}</p>
    }
  `,
  host: { class: 'flex w-full justify-center items-center' }
})
export class FilePreviewComponent implements OnChanges {
  /** The absolute path of the file; null: nothing to show. */
  @Input({ required: true }) actualPath: string | null = null;
  @Input() maximumHeight = '400px';

  fileKind: PreviewableFileKind | null = null;
  fileUrl = '';
  trustedFileUrl: SafeResourceUrl | null = null;
  isUnreadable = false;

  constructor(private domSanitizer: DomSanitizer) {}

  ngOnChanges(): void {
    this.isUnreadable = false;
    this.fileKind = this.actualPath ? previewableFileKindOf(this.actualPath) : null;
    this.fileUrl = this.actualPath ? fileUrlOf(this.actualPath) : '';
    // a file URL built above, never a text of the data: Angular refuses it in a media element otherwise
    this.trustedFileUrl = this.fileKind ? this.domSanitizer.bypassSecurityTrustResourceUrl(this.fileUrl) : null;
  }

  get messageWithoutPreview(): string {
    if (!this.actualPath) return 'No file selected.';
    if (!this.isUnreadable) return 'This type of file cannot be previewed.';
    return window.electronAPI ? 'This file cannot be played here.' : 'The preview needs the desktop application.';
  }
}
