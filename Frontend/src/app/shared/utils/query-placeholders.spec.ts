import {
  inferredPlaceholderKindOf, placeholderNamesIn, placeholdersOfSparqlText, placeholdersWithoutValue, sparqlStringLiteralOf,
  sparqlTextWithPlaceholderValues
} from './query-placeholders';

describe('query-placeholders', () => {
  const sparqlText = 'SELECT * WHERE { GRAPH {{source}} { {{entity}} {{property}} ?o . {{entity}} ?p {{name}} } }';

  it('finds the placeholder names once each, in order', () => {
    expect(placeholderNamesIn(sparqlText)).toEqual(['source', 'entity', 'property', 'name']);
    expect(placeholderNamesIn('SELECT * WHERE { ?s ?p "{{ not one }}" }')).toEqual([]);
  });

  it('infers the kind of an undeclared placeholder from its name', () => {
    expect(inferredPlaceholderKindOf('entity')).toBe('ENTITY');
    expect(inferredPlaceholderKindOf('person')).toBe('ENTITY');
    expect(inferredPlaceholderKindOf('property')).toBe('PROPERTY');
    expect(inferredPlaceholderKindOf('type')).toBe('TYPE');
    expect(inferredPlaceholderKindOf('dataSource')).toBe('DATA_SOURCE');
    expect(inferredPlaceholderKindOf('name')).toBe('TEXT');
  });

  it('keeps the declarations of the placeholders of the text and infers the others', () => {
    const placeholders = placeholdersOfSparqlText(sparqlText, [
      { name: 'entity', kind: 'ENTITY', label: 'Person', typeIri: 'http://x/Person' },
      { name: 'removed', kind: 'TEXT' }
    ]);
    expect(placeholders.map(placeholder => [placeholder.name, placeholder.kind, placeholder.isDeclared]))
      .toEqual([['source', 'DATA_SOURCE', false], ['entity', 'ENTITY', true], ['property', 'PROPERTY', false], ['name', 'TEXT', false]]);
  });

  it('replaces every occurrence by the SPARQL term of its value, and tells the missing values', () => {
    const placeholders = placeholdersOfSparqlText(sparqlText, []);
    const valueByPlaceholderName = {
      source: { value: 'urn:datasource:a' },
      entity: { value: '<http://x/e1>' },
      property: { value: 'http://x/p' }
    };
    expect(placeholdersWithoutValue(placeholders, valueByPlaceholderName)).toEqual(['name']);
    expect(sparqlTextWithPlaceholderValues(sparqlText, placeholders, { ...valueByPlaceholderName, name: { value: 'Ana "A"' } }))
      .toBe('SELECT * WHERE { GRAPH <urn:datasource:a> { <http://x/e1> <http://x/p> ?o . <http://x/e1> ?p "Ana \\"A\\"" } }');
  });

  it('escapes a string literal', () => {
    expect(sparqlStringLiteralOf('a\\b\n')).toBe('"a\\\\b\\n"');
  });
});
