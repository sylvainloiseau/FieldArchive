// Helpers over the ontology catalog (GET /ontologies/catalog), keyed by namespace.
import { KeyValue } from '@angular/common';
import { OntologyCatalog, OntologyCatalogEntry } from '../../models/ontology-catalog.model';
import { RICO_NORMALIZED_NAMESPACE, isIriInNamespace, withoutTrailingSeparator } from './iri-names';

/**
 * The namespace (key of the ontology catalog) of a type IRI, or null when the type belongs to none
 * of the catalog's ontologies.
 */
export function ontologyNamespaceOfType(
  typeIri: string,
  ontologyCatalog: OntologyCatalog | null | undefined
): string | null {
  return Object.keys(ontologyCatalog ?? {}).find(ontologyNamespace => isIriInNamespace(typeIri, ontologyNamespace)) ?? null;
}

/**
 * The namespace (key of the ontology catalog) of the ontology in whose tab a property is shown: the ontology that
 * borrows it, else the one whose namespace holds it; null when none (an unknown ontology). A borrowed property may be
 * shown on the entities of its domains only (rdf:value): `subjectTypeIrisWithSuperclasses` are the types of the entity
 * that has the property; without them it is taken as not borrowed.
 */
export function ontologyNamespaceOfProperty(propertyIri: string, ontologyCatalog: Record<string, any> | null | undefined,
                                            subjectTypeIrisWithSuperclasses: ReadonlySet<string> = new Set()): string | null {
  const borrowingOntology = Object.entries(ontologyCatalog ?? {})
    .find(([, ontologyCatalogEntry]) => ontologyCatalogEntry?.borrowedPropertyIris?.includes(propertyIri)
      && isBorrowedPropertyShownFor(propertyIri, ontologyCatalogEntry, subjectTypeIrisWithSuperclasses));
  return borrowingOntology?.[0] ?? ontologyNamespaceOfType(propertyIri, ontologyCatalog as OntologyCatalog);
}

/** Whether a borrowed property goes in the tab of the ontology that borrows it, on an entity of these types. */
function isBorrowedPropertyShownFor(propertyIri: string, borrowingOntologyCatalogEntry: any, subjectTypeIrisWithSuperclasses: ReadonlySet<string>): boolean {
  const definitionsLimitedToTheirDomain: any[] = (borrowingOntologyCatalogEntry?.propertyDefinitions ?? [])
    .filter((propertyDefinition: any) => propertyDefinition.iri === propertyIri && propertyDefinition.isShownForDomainsOnly);
  return !definitionsLimitedToTheirDomain.length
    || definitionsLimitedToTheirDomain.some(propertyDefinition => subjectTypeIrisWithSuperclasses.has(propertyDefinition.domainIri));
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
