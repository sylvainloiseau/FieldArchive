// The types and properties of the ontology catalog, as terms that the SPARQL page offers (pickers, placeholders, completion).
import { OntologyCatalog } from '../../models/ontology-catalog.model';
import { PrefixDeclaration } from '../../models/sparql.model';
import { localNameOfIri } from './iri-names';

export type SparqlTermKind = 'TYPE' | 'PROPERTY';

/** A type or a property of the ontology catalog. */
export interface SparqlTerm {
  iri: string;
  kind: SparqlTermKind;
  /** Its label, else its local name. */
  label: string;
  /** The name of its ontology in the catalog. */
  ontologyName: string;
}

/** The types (main, used, other defined) and the properties of the catalog, once each, sorted by label. */
export function sparqlTermsOfOntologyCatalog(ontologyCatalog: OntologyCatalog, termKind: SparqlTermKind): SparqlTerm[] {
  const termByIri = new Map<string, SparqlTerm>();
  for (const ontologyCatalogEntry of Object.values(ontologyCatalog)) {
    const ontologyName = ontologyCatalogEntry.name;
    if (termKind === 'TYPE') {
      const typeIris = [...(ontologyCatalogEntry.mainTypeIris ?? []), ...(ontologyCatalogEntry.usedTypeIris ?? []), ...(ontologyCatalogEntry.mainTerminologyIris ?? [])];
      for (const typeIri of typeIris) {
        if (!termByIri.has(typeIri)) termByIri.set(typeIri, { iri: typeIri, kind: 'TYPE', label: localNameOfIri(typeIri), ontologyName });
      }
      for (const definedType of ontologyCatalogEntry.otherDefinedTypes ?? []) {
        if (!termByIri.has(definedType.iri)) termByIri.set(definedType.iri, { iri: definedType.iri, kind: 'TYPE', label: definedType.label || definedType.localName, ontologyName });
      }
    } else {
      for (const propertyDefinition of ontologyCatalogEntry.propertyDefinitions ?? []) {
        if (!termByIri.has(propertyDefinition.iri)) {
          termByIri.set(propertyDefinition.iri, { iri: propertyDefinition.iri, kind: 'PROPERTY', label: propertyDefinition.label || propertyDefinition.localName, ontologyName });
        }
      }
    }
  }
  return [...termByIri.values()].sort((termA, termB) => termA.label.localeCompare(termB.label));
}

/** The terms whose label, CURIE or IRI contains every word of the search text (case ignored), at most maxTermCount. */
export function sparqlTermsMatching(sparqlTerms: SparqlTerm[], searchText: string, prefixDeclarations: PrefixDeclaration[], maxTermCount = 50): SparqlTerm[] {
  const searchWords = searchText.toLowerCase().split(/\s+/).filter(searchWord => searchWord);
  const matchingTerms: SparqlTerm[] = [];
  for (const sparqlTerm of sparqlTerms) {
    const searchedText = `${sparqlTerm.label} ${curieOrBracketedIriOf(sparqlTerm.iri, prefixDeclarations)} ${sparqlTerm.iri}`.toLowerCase();
    if (searchWords.every(searchWord => searchedText.includes(searchWord))) matchingTerms.push(sparqlTerm);
    if (matchingTerms.length >= maxTermCount) break;
  }
  return matchingTerms;
}

/** The prefix declaration whose namespace the IRI is in (the longest), else undefined. */
export function prefixDeclarationOfIri(iri: string, prefixDeclarations: PrefixDeclaration[]): PrefixDeclaration | undefined {
  let longestPrefixDeclaration: PrefixDeclaration | undefined;
  for (const prefixDeclaration of prefixDeclarations) {
    if (!iri.startsWith(prefixDeclaration.namespaceIri)) continue;
    const localName = iri.substring(prefixDeclaration.namespaceIri.length);
    if (!/^[A-Za-z_][\w-]*$/.test(localName)) continue;
    if (!longestPrefixDeclaration || prefixDeclaration.namespaceIri.length > longestPrefixDeclaration.namespaceIri.length) longestPrefixDeclaration = prefixDeclaration;
  }
  return longestPrefixDeclaration;
}

/** `prefix:localName` when a declaration fits, else `<iri>`. */
export function curieOrBracketedIriOf(iri: string, prefixDeclarations: PrefixDeclaration[]): string {
  const prefixDeclaration = prefixDeclarationOfIri(iri, prefixDeclarations);
  return prefixDeclaration ? `${prefixDeclaration.prefix}:${iri.substring(prefixDeclaration.namespaceIri.length)}` : `<${iri}>`;
}

/** `prefix:localName` when a declaration fits, else the IRI itself (for display). */
export function curieOrIriOf(iri: string, prefixDeclarations: PrefixDeclaration[]): string {
  const prefixDeclaration = prefixDeclarationOfIri(iri, prefixDeclarations);
  return prefixDeclaration ? `${prefixDeclaration.prefix}:${iri.substring(prefixDeclaration.namespaceIri.length)}` : iri;
}
