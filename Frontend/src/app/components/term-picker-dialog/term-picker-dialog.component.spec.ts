import { typedIriOf } from './term-picker-dialog.component';

describe('typedIriOf', () => {
  it('reads an absolute IRI or a CURIE of a standard or declared prefix', () => {
    expect(typedIriOf(' https://creativecommons.org/licenses/by/4.0/ ', [])).toBe('https://creativecommons.org/licenses/by/4.0/');
    expect(typedIriOf('urn:isbn:0451450523', [])).toBe('urn:isbn:0451450523');
    expect(typedIriOf('dcmitype:Sound', [])).toBe('http://purl.org/dc/dcmitype/Sound');
    expect(typedIriOf('wd:Q90', [{ prefix: 'wd', namespaceIri: 'http://www.wikidata.org/entity/', isUsedInProject: false }]))
      .toBe('http://www.wikidata.org/entity/Q90');
  });

  it('reads no IRI in a name, an unknown prefix or a bare scheme', () => {
    expect(typedIriOf('Jean Dupont', [])).toBeNull();
    expect(typedIriOf('unknown:Thing', [])).toBeNull();
    expect(typedIriOf('http://', [])).toBeNull();
    expect(typedIriOf('', [])).toBeNull();
  });
});
