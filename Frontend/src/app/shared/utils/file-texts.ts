// The texts and glyphs of the Files pages: media kinds, sizes, dates, reasons.
import { FileNameDateFormat, MediaKind, TechnicalPropertyKind } from '../../models/defined-folder.model';
import { CandidateReason, RelinkReason } from '../../models/file-association.model';
import { DescribedEntity, DescriptionLevel, FileDateOrigin, FolderItem, ItemAssociation } from '../../models/folder-item.model';
import { localNameOfIri } from './iri-names';

export const MEDIA_KINDS: { mediaKind: MediaKind; label: string; glyph: string }[] = [
  { mediaKind: 'AUDIO', label: 'audio', glyph: '♪' },
  { mediaKind: 'VIDEO', label: 'video', glyph: '▶' },
  { mediaKind: 'STILL_IMAGE', label: 'image', glyph: '▣' },
  { mediaKind: 'DOCUMENT', label: 'document', glyph: '▤' },
  { mediaKind: 'ANNOTATION', label: 'annotation', glyph: '✎' },
  { mediaKind: 'OTHER', label: 'other', glyph: '◻' }
];

export function labelOfMediaKind(mediaKind: MediaKind | null): string {
  return MEDIA_KINDS.find(knownMediaKind => knownMediaKind.mediaKind === mediaKind)?.label ?? '';
}

export function glyphOfItem(item: Pick<FolderItem, 'itemKind' | 'mediaKind'>): string {
  if (item.itemKind === 'FOLDER') return '📁';
  return MEDIA_KINDS.find(knownMediaKind => knownMediaKind.mediaKind === item.mediaKind)?.glyph ?? '◻';
}

export const GLYPH_BY_LEVEL: Record<DescriptionLevel, string> = { INSTANTIATION: '●', RECORD_RESOURCE: '▤', EVENT: '◷' };

/** "48 MB", as the file managers write it: in powers of 1000. */
export function sizeText(sizeInBytes: number | null | undefined): string {
  if (sizeInBytes === null || sizeInBytes === undefined) return '';
  if (sizeInBytes < 1000) return `${sizeInBytes} B`;
  const units = ['kB', 'MB', 'GB', 'TB'];
  let size = sizeInBytes / 1000;
  let unitIndex = 0;
  while (size >= 999.5 && unitIndex < units.length - 1) {
    size /= 1000;
    unitIndex++;
  }
  return `${size < 9.95 ? Math.round(size * 10) / 10 : Math.round(size)} ${units[unitIndex]}`;
}

/** "1 file", "3 files". */
export function countText(count: number, singular: string, plural = singular + 's'): string {
  return `${count} ${count === 1 ? singular : plural}`;
}

export const LABEL_BY_DATE_ORIGIN: Record<FileDateOrigin, string> = {
  FILE_NAME: 'from the file name',
  INSIDE_FILE: 'recorded in the file',
  FOLDER_NAME: 'from the folder name',
  CREATED: 'creation date on the disk',
  MODIFIED: 'modification date on the disk'
};

export const LABEL_BY_TECHNICAL_PROPERTY: Record<TechnicalPropertyKind, string> = {
  ORIGINAL_NAME: 'original name',
  SIZE: 'size',
  FORMAT: 'format',
  CHECKSUM: 'checksum (SHA-256; reads the whole file)',
  RECORDING_DATE: 'recording date, on the instantiation',
  REPRESENTATION_TYPE: 'representation type, on the instantiation (sound, moving image…)'
};

export const LABEL_BY_FILE_NAME_DATE_FORMAT: Record<FileNameDateFormat, string> = {
  YYMMDD: 'year month day (131109 = 9 November 2013)',
  DDMMYY: 'day month year (131109 = 13 November 2009)',
  MMDDYY: 'month day year (110913 = 9 November 2013)'
};

export function reasonText(candidateReason: CandidateReason): string {
  const detail = candidateReason.detail;
  const withDetail = (textWithoutDetail: string, textBeforeDetail: string) => detail ? `${textBeforeDetail} ${detail}` : textWithoutDetail;
  switch (candidateReason.reason) {
    case 'SAME_PATH': return 'same path';
    case 'SAME_CONTENT': return withDetail('same content', 'same content as');
    case 'SAME_LOCATION': return withDetail('stored in this folder', 'stored in the folder');
    case 'NAMED_IN_FILE': return withDetail('named in the file', 'the file names');
    case 'TRANSCRIPTION_OF_SAME_BASE_NAME': return withDetail('transcription with the same base name', 'transcription, same base name as');
    case 'NEXT_PART': return withDetail('next part of the same recording', 'next part of the same recording as');
    case 'SAME_FILE_NAME': return 'same file name';
    case 'SAME_BASE_NAME': return withDetail('same base name', 'same base name as');
    case 'SAME_FOLDER': return withDetail('same folder', 'folder');
    case 'ONLY_RECORDING_OF_FOLDER': return withDetail('only recording of the folder', 'only recording of the folder:');
    case 'CLOSE_DATE': return withDetail('close date', 'date close to');
    case 'SIMILAR_NAME': return 'similar name';
  }
}

export const LABEL_BY_RELINK_REASON: Record<RelinkReason, string> = {
  SAME_CONTENT: 'same content',
  SAME_NAME_AND_SIZE: 'same name and size',
  SAME_NAME: 'same name',
  SAME_FOLDER_CONTENT: 'has its files'
};

/** "Record", "Record set", "Activity". */
export function typeLabelOfEntity(entity: Pick<DescribedEntity, 'typeIri'>): string {
  const typeName = localNameOfIri(entity.typeIri).replace(/([a-z])([A-Z])/g, '$1 $2').toLowerCase();
  return typeName.charAt(0).toUpperCase() + typeName.slice(1);
}

/** The place of the item in its instantiation: "file 3 of 48", "48 files, 2 not included", "1 of 2 files missing". */
export function placeTextOfAssociation(association: ItemAssociation): string {
  const texts: string[] = [];
  if (association.folderRole === null && association.fileCount > 1) texts.push(`file ${association.fileRank} of ${association.fileCount}`);
  if (association.folderRole === 'INSTANTIATION') texts.push(countText(association.fileCount, 'file'));
  if (association.notIncludedFileCount > 0) texts.push(`${association.notIncludedFileCount} not included`);
  if (association.missingFileCount > 0) texts.push(`${association.missingFileCount} of ${countText(association.fileCount, 'file')} missing`);
  return texts.join(', ');
}
