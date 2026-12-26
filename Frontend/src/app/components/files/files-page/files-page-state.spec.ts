import { DEFAULT_FILES_PAGE_STATE, FilesPageState, folderItemQueryOf, hasFilter, queryParametersOf, stateOfQueryParameters } from './files-page-state';

describe('files page state', () => {
  const state: FilesPageState = {
    ...DEFAULT_FILES_PAGE_STATE, definedFolderIri: 'http://example.org/folder/1', tab: 'associated', view: 'LIST', mediaKind: 'AUDIO', extension: 'wav', dateField: 'created', dateFrom: '2026-03-01',
    nameText: 'S3', sortBy: 'SIZE', isDescending: true
  };

  it('is kept by the URL, without its default values', () => {
    expect(stateOfQueryParameters(queryParametersOf(state))).toEqual(state);
    expect(stateOfQueryParameters({})).toEqual(DEFAULT_FILES_PAGE_STATE);
    expect(Object.values(queryParametersOf(DEFAULT_FILES_PAGE_STATE)).every(value => value === null)).toBeTrue();
  });

  it('ignores the values of the URL that mean nothing', () => {
    expect(stateOfQueryParameters({ tab: 'other', kind: 'AUDIOS', from: 'yesterday', sort: 'x' })).toEqual(DEFAULT_FILES_PAGE_STATE);
  });

  it('gives the query of the items', () => {
    expect(folderItemQueryOf(DEFAULT_FILES_PAGE_STATE)).toBeNull();
    const query = folderItemQueryOf(state)!;
    expect(query.associationState).toBe('ASSOCIATED');
    expect(query.mediaKind).toEqual(['AUDIO']);
    expect(query.createdFrom).toBe('2026-03-01');
    expect(query.modifiedFrom).toBeNull();
    expect(hasFilter(state)).toBeTrue();
    expect(hasFilter({ ...DEFAULT_FILES_PAGE_STATE, tab: 'missing' })).toBeFalse();
  });
});
