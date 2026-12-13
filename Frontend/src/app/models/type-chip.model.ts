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
  /** The namespace of the ontology catalog entry the type belongs to, or null (see ontologyNamespaceOfType in shared/utils/ontology-catalog.ts). */
  ontologyNamespace: string | null;
}
