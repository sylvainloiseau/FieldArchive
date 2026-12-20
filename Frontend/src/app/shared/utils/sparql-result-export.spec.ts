import { SparqlSelectResult } from '../../models/sparql.model';
import { csvOfSparqlSelectResult, sparqlResultsJsonOfSparqlSelectResult, tsvOfSparqlSelectResult } from './sparql-result-export';

describe('sparql-result-export', () => {
  const selectResult: SparqlSelectResult = {
    columnNames: ['person', 'name', 'count'],
    rows: [
      {
        person: { valueKind: 'IRI', value: 'http://x/p1', datatypeIri: null, language: null, displayName: 'Ana' },
        name: { valueKind: 'LITERAL', value: 'Ana, "A"', datatypeIri: null, language: 'fr', displayName: null },
        count: { valueKind: 'LITERAL', value: '3', datatypeIri: 'http://www.w3.org/2001/XMLSchema#integer', language: null, displayName: null }
      },
      { person: { valueKind: 'OTHER', value: 'b0', datatypeIri: null, language: null, displayName: null } }
    ],
    isTruncated: false,
    durationInMilliseconds: 3
  };

  it('writes RFC 4180 CSV', () => {
    expect(csvOfSparqlSelectResult(selectResult)).toBe('person,name,count\r\nhttp://x/p1,"Ana, ""A""",3\r\nb0,,\r\n');
  });

  it('writes TSV', () => {
    expect(tsvOfSparqlSelectResult(selectResult)).toBe('person\tname\tcount\nhttp://x/p1\tAna, "A"\t3\nb0\t\t\n');
  });

  it('writes the SPARQL 1.1 Query Results JSON format', () => {
    const sparqlResultsJson = JSON.parse(sparqlResultsJsonOfSparqlSelectResult(selectResult));
    expect(sparqlResultsJson.head.vars).toEqual(['person', 'name', 'count']);
    expect(sparqlResultsJson.results.bindings[0]).toEqual({
      person: { type: 'uri', value: 'http://x/p1' },
      name: { type: 'literal', value: 'Ana, "A"', 'xml:lang': 'fr' },
      count: { type: 'literal', value: '3', datatype: 'http://www.w3.org/2001/XMLSchema#integer' }
    });
    expect(sparqlResultsJson.results.bindings[1]).toEqual({ person: { type: 'bnode', value: 'b0' } });
  });
});
