// Exports of a SPARQL result table: CSV (RFC 4180), TSV, and the W3C SPARQL 1.1 Query Results JSON format.
import { SparqlResultCell, SparqlSelectResult } from '../../models/sparql.model';

const XSD_STRING_IRI = 'http://www.w3.org/2001/XMLSchema#string';

/** One CSV field: quoted when it holds a comma, a quote or a line break, quotes doubled. */
function csvFieldOf(text: string): string {
  return /[",\r\n]/.test(text) ? '"' + text.replace(/"/g, '""') + '"' : text;
}

/** One TSV field: tabs and line breaks turned into spaces (TSV has no quoting). */
function tsvFieldOf(text: string): string {
  return text.replace(/[\t\r\n]+/g, ' ');
}

/** CSV with a header line of the variable names; each cell its raw value (the IRI, the literal's text), empty when unbound. */
export function csvOfSparqlSelectResult(selectResult: Pick<SparqlSelectResult, 'columnNames' | 'rows'>): string {
  const lines = [selectResult.columnNames.map(csvFieldOf).join(',')];
  for (const row of selectResult.rows) lines.push(selectResult.columnNames.map(columnName => csvFieldOf(row[columnName]?.value ?? '')).join(','));
  return lines.join('\r\n') + '\r\n';
}

/** TSV with a header line of the variable names; each cell its raw value. */
export function tsvOfSparqlSelectResult(selectResult: Pick<SparqlSelectResult, 'columnNames' | 'rows'>): string {
  const lines = [selectResult.columnNames.map(tsvFieldOf).join('\t')];
  for (const row of selectResult.rows) lines.push(selectResult.columnNames.map(columnName => tsvFieldOf(row[columnName]?.value ?? '')).join('\t'));
  return lines.join('\n') + '\n';
}

/** One binding of the SPARQL 1.1 Query Results JSON format. */
function sparqlResultsJsonBindingOf(cell: SparqlResultCell): Record<string, string> {
  if (cell.valueKind === 'IRI') return { type: 'uri', value: cell.value };
  if (cell.valueKind === 'OTHER') return { type: 'bnode', value: cell.value };
  const literalBinding: Record<string, string> = { type: 'literal', value: cell.value };
  if (cell.language) literalBinding['xml:lang'] = cell.language;
  else if (cell.datatypeIri && cell.datatypeIri !== XSD_STRING_IRI) literalBinding['datatype'] = cell.datatypeIri;
  return literalBinding;
}

/** The result in the W3C SPARQL 1.1 Query Results JSON format (application/sparql-results+json). */
export function sparqlResultsJsonOfSparqlSelectResult(selectResult: Pick<SparqlSelectResult, 'columnNames' | 'rows'>): string {
  const bindings = selectResult.rows.map(row => {
    const binding: Record<string, Record<string, string>> = {};
    for (const columnName of selectResult.columnNames) {
      if (row[columnName]) binding[columnName] = sparqlResultsJsonBindingOf(row[columnName]);
    }
    return binding;
  });
  return JSON.stringify({ head: { vars: selectResult.columnNames }, results: { bindings } }, null, 2) + '\n';
}
