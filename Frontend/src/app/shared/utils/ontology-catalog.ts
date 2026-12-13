// Helpers over the ontology catalog (GET /ontologies/catalog), keyed by namespace.
import { KeyValue } from '@angular/common';
import { OntologyCatalog, OntologyCatalogEntry } from '../../models/ontology-catalog.model';
import { RICO_NORMALIZED_NAMESPACE, withoutTrailingSeparator } from './iri-names';

/**
 * The namespace (key of the ontology catalog) that a type IRI starts with, or null when the
 * type belongs to none of the catalog's ontologies.
 */
export function ontologyNamespaceOfType(
  typeIri: string,
  ontologyCatalog: OntologyCatalog | null | undefined
): string | null {
  return Object.keys(ontologyCatalog ?? {}).find(ontologyNamespace => typeIri.startsWith(ontologyNamespace)) ?? null;
}

/** Orders the ontologies of the ontology catalog (for the keyvalue pipe): RiC-O first, then by name. */
export function ricoFirstThenByOntologyName(
  firstOntologyCatalogEntry: KeyValue<string, OntologyCatalogEntry>,
  secondOntologyCatalogEntry: KeyValue<string, OntologyCatalogEntry>
): number {
  if (withoutTrailingSeparator(firstOntologyCatalogEntry.key) === RICO_NORMALIZED_NAMESPACE) return -1;
  if (withoutTrailingSeparator(secondOntologyCatalogEntry.key) === RICO_NORMALIZED_NAMESPACE) return 1;
  return (firstOntologyCatalogEntry.value?.name ?? '').localeCompare(secondOntologyCatalogEntry.value?.name ?? '');
}
