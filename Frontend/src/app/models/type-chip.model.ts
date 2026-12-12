import { DataSourceKind } from './entity.model';
/**
 * One type of an entity, shown as a chip: in the header of the entity editor
 * (EntityEditorDialogComponent) and in the type selector dialog (TypeSelectorDialogComponent),
 * which receives the editor's chips and gives them back, edited.
 */
export interface TypeChip {
  /**
   * `<ontology name>:<type local name>`, or the bare local name for a type outside the
   * ontology catalog. The type selector reads the `<ontology name>:` prefix to allow at most
   * one type per ontology.
   */
  label: string;
  iri: string;
  /** Only the INTERNAL chips are saved as the entity's types. */
  dataSourceKind: DataSourceKind;
  /** The short name of the type's data source; null when unknown. */
  dataSourceShortName: string | null;
  /** The namespace of the ontology catalog entry the type belongs to, or null (see ontologyNamespaceOfType). */
  ontologyNamespace: string | null;
}

/**
 * The namespace (key of the ontology catalog) that a type IRI starts with, or null when the
 * type belongs to none of the catalog's ontologies.
 */
export function ontologyNamespaceOfType(
  typeIri: string,
  ontologyCatalog: Record<string, any> | null | undefined
): string | null {
  return Object.keys(ontologyCatalog ?? {}).find(ontologyNamespace => typeIri.startsWith(ontologyNamespace)) ?? null;
}

/** The RiC-O namespace, without its trailing '#'. */
export const RICO_NAMESPACE = 'https://www.ica.org/standards/RiC/ontology';

/** A namespace without its trailing '#' or '/', as the backend's OntologyService.normalizeNamespace. */
export function normalizedNamespace(namespace: string): string {
  return namespace.replace(/[#/]$/, '');
}

/** Orders the ontologies of the ontology catalog (for the keyvalue pipe): RiC-O first, then by name. */
export function ricoFirstThenByName(
  firstOntology: { key: string; value: any },
  secondOntology: { key: string; value: any }
): number {
  if (normalizedNamespace(firstOntology.key) === RICO_NAMESPACE) return -1;
  if (normalizedNamespace(secondOntology.key) === RICO_NAMESPACE) return 1;
  return (firstOntology.value?.name ?? '').localeCompare(secondOntology.value?.name ?? '');
}

/** The part of an IRI after its last '#', else after its last '/'; "" for null. */
export function localNameOfIri(iri: string | null | undefined): string {
  if (!iri) return '';
  if (iri.includes('#')) return iri.substring(iri.lastIndexOf('#') + 1);
  if (iri.includes('/')) return iri.substring(iri.lastIndexOf('/') + 1);
  return iri;
}
