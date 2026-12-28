// What the Files page shows, kept in its URL so that it can be reloaded and come back to (pure functions).
import { Params } from '@angular/router';
import { MediaKind } from '../../../models/defined-folder.model';
import { AssociationState, FolderItemKind, FolderItemQuery, FolderItemSortKey, FolderItemView } from '../../../models/folder-item.model';

export type FilesPageTab = 'toAssociate' | 'associated' | 'missing' | 'withoutFile' | 'all';

const ASSOCIATION_STATE_BY_TAB: Record<FilesPageTab, AssociationState | null> = {
  toAssociate: 'NOT_ASSOCIATED', associated: 'ASSOCIATED', missing: 'MISSING', withoutFile: null, all: null
};

export type DateFilterField = 'created' | 'modified';

export interface FilesPageState {
  definedFolderIri: string | null;
  tab: FilesPageTab;
  view: FolderItemView;
  itemKind: FolderItemKind | null;
  mediaKind: MediaKind | null;
  extension: string | null;
  dateField: DateFilterField;
  /** YYYY-MM-DD */
  dateFrom: string | null;
  dateTo: string | null;
  nameText: string;
  sortBy: FolderItemSortKey;
  isDescending: boolean;
}

export const DEFAULT_FILES_PAGE_STATE: FilesPageState = {
  definedFolderIri: null, tab: 'toAssociate', view: 'TREE', itemKind: null, mediaKind: null, extension: null, dateField: 'modified', dateFrom: null, dateTo: null, nameText: '', sortBy: 'NAME',
  isDescending: false
};

/** The names of the state in the URL. */
const QUERY_PARAMETER_BY_FIELD: Record<keyof FilesPageState, string> = {
  definedFolderIri: 'folder', tab: 'tab', view: 'view', itemKind: 'show', mediaKind: 'kind', extension: 'extension', dateField: 'date', dateFrom: 'from', dateTo: 'to', nameText: 'name', sortBy: 'sort',
  isDescending: 'descending'
};

/** Only what differs from the default is in the URL. */
export function queryParametersOf(state: FilesPageState): Params {
  const queryParameters: Params = {};
  for (const field of Object.keys(QUERY_PARAMETER_BY_FIELD) as (keyof FilesPageState)[]) {
    const isDefault = state[field] === DEFAULT_FILES_PAGE_STATE[field] || state[field] === '';
    queryParameters[QUERY_PARAMETER_BY_FIELD[field]] = isDefault ? null : String(state[field]);
  }
  return queryParameters;
}

export function stateOfQueryParameters(queryParameters: Params): FilesPageState {
  const text = (field: keyof FilesPageState): string | null => queryParameters[QUERY_PARAMETER_BY_FIELD[field]] || null;
  const oneOf = <Value extends string, Default>(field: keyof FilesPageState, values: readonly Value[], defaultValue: Default): Value | Default => values.find(value => value === text(field)) ?? defaultValue;
  const dateOf = (field: keyof FilesPageState) => /^\d{4}-\d{2}-\d{2}$/.test(text(field) ?? '') ? text(field) : null;
  return {
    definedFolderIri: text('definedFolderIri'),
    tab: oneOf('tab', ['toAssociate', 'associated', 'missing', 'withoutFile', 'all'] as const, DEFAULT_FILES_PAGE_STATE.tab),
    view: oneOf('view', ['TREE', 'LIST'] as const, DEFAULT_FILES_PAGE_STATE.view),
    itemKind: oneOf('itemKind', ['FILE', 'FOLDER'] as const, null),
    mediaKind: oneOf('mediaKind', ['AUDIO', 'VIDEO', 'STILL_IMAGE', 'DOCUMENT', 'ANNOTATION', 'OTHER'] as const, null),
    extension: text('extension'),
    dateField: oneOf('dateField', ['created', 'modified'] as const, DEFAULT_FILES_PAGE_STATE.dateField),
    dateFrom: dateOf('dateFrom'), dateTo: dateOf('dateTo'),
    nameText: text('nameText') ?? '',
    sortBy: oneOf('sortBy', ['NAME', 'DESCRIBED_BY', 'KIND', 'SIZE', 'CREATED', 'MODIFIED'] as const, DEFAULT_FILES_PAGE_STATE.sortBy),
    isDescending: text('isDescending') === 'true'
  };
}

export function hasFilter(state: FilesPageState): boolean {
  return !!(state.itemKind || state.mediaKind || state.extension || state.dateFrom || state.dateTo || state.nameText.trim());
}

/** null while no defined folder is chosen. */
export function folderItemQueryOf(state: FilesPageState): FolderItemQuery | null {
  if (!state.definedFolderIri) return null;
  const isCreation = state.dateField === 'created';
  return {
    definedFolderIri: state.definedFolderIri, view: state.view, associationState: ASSOCIATION_STATE_BY_TAB[state.tab], itemKind: state.itemKind,
    mediaKind: state.mediaKind ? [state.mediaKind] : [], extension: state.extension ? [state.extension] : [],
    createdFrom: isCreation ? state.dateFrom : null, createdTo: isCreation ? state.dateTo : null, modifiedFrom: isCreation ? null : state.dateFrom, modifiedTo: isCreation ? null : state.dateTo,
    nameText: state.nameText.trim(), sortBy: state.sortBy, isDescending: state.isDescending
  };
}
