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
  dataSourceShortName: string;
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
