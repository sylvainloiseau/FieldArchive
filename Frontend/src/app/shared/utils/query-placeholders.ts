// Query placeholders ({{name}} in a SPARQL text): finding them, their kind, and the text with their values.
import { QueryPlaceholder, QueryPlaceholderKind } from '../../models/sparql.model';

/** A query placeholder in a SPARQL text, as the backend's DemoQueryService.QUERY_PLACEHOLDER_PATTERN. */
export const QUERY_PLACEHOLDER_PATTERN = /\{\{([A-Za-z][A-Za-z0-9_]*)\}\}/g;

/** The value given to a placeholder: an IRI (ENTITY, TYPE, PROPERTY, DATA_SOURCE: its graph) or a text (TEXT). */
export interface QueryPlaceholderValue {
  value: string;
  /** What the input shows for it (an entity's name, a CURIE); the value when absent. */
  displayedValue?: string;
}

/** A placeholder of the text, with whether its declaration comes from the query (a demo, a saved query) or was inferred. */
export interface PlaceholderOfText extends QueryPlaceholder {
  isDeclared: boolean;
}

/** The names of the placeholders of a SPARQL text, in order of first occurrence. */
export function placeholderNamesIn(sparqlText: string): string[] {
  const placeholderNames: string[] = [];
  for (const placeholderMatch of sparqlText.matchAll(QUERY_PLACEHOLDER_PATTERN)) {
    if (!placeholderNames.includes(placeholderMatch[1])) placeholderNames.push(placeholderMatch[1]);
  }
  return placeholderNames;
}

/** The kind of an undeclared placeholder, from its name: entity, person… → ENTITY; property → PROPERTY; type → TYPE; source → DATA_SOURCE; else TEXT. */
export function inferredPlaceholderKindOf(placeholderName: string): QueryPlaceholderKind {
  const lowerCaseName = placeholderName.toLowerCase();
  if (/(property|predicate)/.test(lowerCaseName)) return 'PROPERTY';
  if (/(type|class)$/.test(lowerCaseName) || lowerCaseName === 'type' || lowerCaseName === 'class') return 'TYPE';
  if (/(source|graph)/.test(lowerCaseName)) return 'DATA_SOURCE';
  if (/(entity|person|agent|activity|record|place|event|iri|subject|object|member)/.test(lowerCaseName)) return 'ENTITY';
  return 'TEXT';
}

/**
 * The placeholders of a SPARQL text, in order: the declared ones as declared, the others with an inferred kind.
 * Declarations of placeholders no longer in the text are dropped.
 */
export function placeholdersOfSparqlText(sparqlText: string, declaredPlaceholders: QueryPlaceholder[]): PlaceholderOfText[] {
  return placeholderNamesIn(sparqlText).map(placeholderName => {
    const declaredPlaceholder = declaredPlaceholders.find(placeholder => placeholder.name === placeholderName);
    return declaredPlaceholder
      ? { ...declaredPlaceholder, isDeclared: true }
      : { name: placeholderName, kind: inferredPlaceholderKindOf(placeholderName), isDeclared: false };
  });
}

/** The declarations to save with a query: those of the placeholders of its text (without the isDeclared mark). */
export function placeholderDeclarationsToSave(placeholdersOfText: PlaceholderOfText[]): QueryPlaceholder[] {
  return placeholdersOfText.map(({ isDeclared, ...placeholder }) => placeholder);
}

/** A SPARQL string literal: the text between double quotes, with its quotes, backslashes and line breaks escaped. */
export function sparqlStringLiteralOf(text: string): string {
  return '"' + text.replace(/\\/g, '\\\\').replace(/"/g, '\\"').replace(/\n/g, '\\n').replace(/\r/g, '\\r') + '"';
}

/** The SPARQL term of a placeholder's value: an IRI between angle brackets, or a string literal for TEXT. */
export function sparqlTermOfPlaceholderValue(placeholderKind: QueryPlaceholderKind, placeholderValue: string): string {
  if (placeholderKind === 'TEXT') return sparqlStringLiteralOf(placeholderValue);
  const iri = placeholderValue.trim().replace(/^<(.*)>$/, '$1');
  return `<${iri}>`;
}

/** The names of the placeholders without a value, in order. */
export function placeholdersWithoutValue(placeholdersOfText: QueryPlaceholder[], valueByPlaceholderName: Record<string, QueryPlaceholderValue | undefined>): string[] {
  return placeholdersOfText
    .filter(placeholder => !valueByPlaceholderName[placeholder.name]?.value?.trim())
    .map(placeholder => placeholder.name);
}

/** The text to run: every placeholder replaced by the SPARQL term of its value (a placeholder without value is left as is). */
export function sparqlTextWithPlaceholderValues(sparqlText: string, placeholdersOfText: QueryPlaceholder[],
                                                valueByPlaceholderName: Record<string, QueryPlaceholderValue | undefined>): string {
  return sparqlText.replace(QUERY_PLACEHOLDER_PATTERN, (placeholderText, placeholderName: string) => {
    const placeholder = placeholdersOfText.find(candidate => candidate.name === placeholderName);
    const placeholderValue = valueByPlaceholderName[placeholderName]?.value;
    if (!placeholder || !placeholderValue?.trim()) return placeholderText;
    return sparqlTermOfPlaceholderValue(placeholder.kind, placeholderValue);
  });
}
