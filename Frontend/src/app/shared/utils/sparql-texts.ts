// Edits of a SPARQL text for the helpers of the SPARQL page: prefix declarations, LIMIT, compact IRIs, operation.
import { PrefixDeclaration, SparqlOperation } from '../../models/sparql.model';

const PREFIX_DECLARATION_PATTERN = /^\s*PREFIX\s+([A-Za-z][\w.-]*)?:\s*<[^>]*>/gim;

/** The prefixes declared by the text's PREFIX lines. */
export function declaredPrefixesIn(sparqlText: string): string[] {
  return [...sparqlText.matchAll(PREFIX_DECLARATION_PATTERN)].map(prefixMatch => prefixMatch[1] ?? '');
}

/** The text without its comments, strings and IRIs between angle brackets, so that `x:` in them is not taken for a prefix. */
function sparqlTextWithoutCommentsStringsAndIris(sparqlText: string): string {
  return sparqlText
    .replace(/"""[\s\S]*?"""|'''[\s\S]*?'''|"(?:[^"\\\n]|\\.)*"|'(?:[^'\\\n]|\\.)*'/g, '""')
    .replace(/<[^<>\s]*>/g, '<>')
    .replace(/#[^\n]*/g, '');
}

/** The prefixes the text uses in CURIEs (`rico:name`, `owl:`), declared or not. */
export function usedPrefixesIn(sparqlText: string): string[] {
  const usedPrefixes = new Set<string>();
  const cleanedText = sparqlTextWithoutCommentsStringsAndIris(sparqlText).replace(PREFIX_DECLARATION_PATTERN, '');
  for (const curieMatch of cleanedText.matchAll(/(?:^|[\s(){}.,;/|^!=<>*+])([A-Za-z][\w-]*)?:(?=[\w-]|\s|$|[).;,}])/g)) {
    usedPrefixes.add(curieMatch[1] ?? '');
  }
  return [...usedPrefixes].filter(prefix => prefix !== '' && prefix !== '_' && !/^https?$/i.test(prefix) && prefix.toLowerCase() !== 'urn');
}

/** The PREFIX line of a declaration. */
export function prefixDeclarationLineOf(prefixDeclaration: Pick<PrefixDeclaration, 'prefix' | 'namespaceIri'>): string {
  return `PREFIX ${prefixDeclaration.prefix}: <${prefixDeclaration.namespaceIri}>`;
}

/** The declarations to add for the prefixes used by the text and not declared, among the known ones. */
export function missingPrefixDeclarationsOf(sparqlText: string, knownPrefixDeclarations: PrefixDeclaration[]): PrefixDeclaration[] {
  const declaredPrefixes = new Set(declaredPrefixesIn(sparqlText));
  const usedPrefixes = usedPrefixesIn(sparqlText).filter(prefix => !declaredPrefixes.has(prefix));
  return usedPrefixes
    .map(prefix => knownPrefixDeclarations.find(prefixDeclaration => prefixDeclaration.prefix === prefix))
    .filter((prefixDeclaration): prefixDeclaration is PrefixDeclaration => !!prefixDeclaration);
}

/** The text with the given PREFIX lines added after its existing declarations (at the top when it has none); a declared prefix is not repeated. */
export function sparqlTextWithPrefixDeclarations(sparqlText: string, prefixDeclarationsToAdd: PrefixDeclaration[]): string {
  const declaredPrefixes = new Set(declaredPrefixesIn(sparqlText));
  const linesToAdd = prefixDeclarationsToAdd
    .filter(prefixDeclaration => !declaredPrefixes.has(prefixDeclaration.prefix))
    .map(prefixDeclarationLineOf);
  if (linesToAdd.length === 0) return sparqlText;
  const lines = sparqlText.split('\n');
  let insertionLineIndex = 0;
  lines.forEach((line, lineIndex) => {
    if (/^\s*(PREFIX|BASE)\b/i.test(line)) insertionLineIndex = lineIndex + 1;
  });
  lines.splice(insertionLineIndex, 0, ...linesToAdd);
  return lines.join('\n');
}

/** Whether the text ends with a LIMIT (outside comments and strings). */
export function hasLimitClause(sparqlText: string): boolean {
  return /\bLIMIT\s+\d+\s*(OFFSET\s+\d+\s*)?$/i.test(sparqlTextWithoutCommentsStringsAndIris(sparqlText).trim());
}

/** The text with `LIMIT n` appended, unless it already ends with a LIMIT. */
export function sparqlTextWithLimit(sparqlText: string, limit: number): string {
  if (hasLimitClause(sparqlText)) return sparqlText;
  return sparqlText.replace(/\s*$/, '') + `\nLIMIT ${limit}\n`;
}

/** The text with the IRIs between angle brackets of a known namespace written as CURIEs, and the PREFIX lines they need. */
export function sparqlTextWithCompactIris(sparqlText: string, knownPrefixDeclarations: PrefixDeclaration[]): string {
  const usedDeclarations: PrefixDeclaration[] = [];
  const declarationsLongestNamespaceFirst = [...knownPrefixDeclarations].sort((declarationA, declarationB) => declarationB.namespaceIri.length - declarationA.namespaceIri.length);
  const lines = sparqlText.split('\n').map(line => {
    if (/^\s*(PREFIX|BASE)\b/i.test(line)) return line;
    return line.replace(/<([^<>\s]+)>/g, (bracketedIri, iri: string) => {
      const prefixDeclaration = declarationsLongestNamespaceFirst.find(declaration => iri.startsWith(declaration.namespaceIri));
      if (!prefixDeclaration) return bracketedIri;
      const localName = iri.substring(prefixDeclaration.namespaceIri.length);
      if (!/^[A-Za-z_][\w-]*$/.test(localName)) return bracketedIri;
      if (!usedDeclarations.includes(prefixDeclaration)) usedDeclarations.push(prefixDeclaration);
      return `${prefixDeclaration.prefix}:${localName}`;
    });
  });
  return sparqlTextWithPrefixDeclarations(lines.join('\n'), usedDeclarations);
}

/** SELECT or UPDATE, from the first keyword after the prologue (PREFIX / BASE); null when the text says neither. */
export function detectedSparqlOperationOf(sparqlText: string): SparqlOperation | null {
  const textAfterPrologue = sparqlTextWithoutCommentsStringsAndIris(sparqlText)
    .replace(/^\s*(PREFIX\s+[\w.-]*:\s*<>|BASE\s*<>)\s*/gim, '')
    .trim();
  const firstKeywordMatch = /^([A-Za-z]+)/.exec(textAfterPrologue);
  if (!firstKeywordMatch) return null;
  const firstKeyword = firstKeywordMatch[1].toUpperCase();
  if (firstKeyword === 'SELECT') return 'SELECT';
  if (['INSERT', 'DELETE', 'WITH', 'LOAD', 'CLEAR', 'CREATE', 'DROP', 'COPY', 'MOVE', 'ADD'].includes(firstKeyword)) return 'UPDATE';
  return null;
}
