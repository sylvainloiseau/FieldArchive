// One entity as GET /entities/by-iri answers it (backend EntityDto), and the bodies that write it.
import { PropertyDefinition } from './ontology-catalog.model';

/** Whether a data source, entity, type or value belongs to the internal data source (editable) or to an external one. */
export type DataSourceKind = 'INTERNAL' | 'EXTERNAL';

/** The kind of the values of an entity property. */
export type ValueKind = 'LITERAL' | 'IRI' | 'OTHER';

export interface EntityType {
  iri: string;
  dataSourceKind: DataSourceKind;
  dataSourceShortName: string | null;
}

export interface EntityPropertyValue {
  valueKind?: ValueKind | null;
  /** The literal, or the IRI of the linked entity. */
  value: string | null;
  /** IRI values only: the name of the linked entity. */
  linkedEntityName?: string | null;
  datatype?: string | null;
  languageTag?: string | null;
  dataSourceKind?: DataSourceKind;
  dataSourceShortName?: string | null;
}

export interface EntityProperty {
  predicateIri: string;
  valueKind: ValueKind;
  values: EntityPropertyValue[];
  propertyDefinition?: PropertyDefinition | null;
}

/** Another IRI denoting the same entity, from the same-as graph of the data matching. */
export interface SameAs {
  iri: string;
  displayName: string | null;
  dataSourceShortNames: string[];
}

/** One entity, its statements of every data source merged. */
export interface Entity {
  iri: string;
  types: EntityType[];
  /** INTERNAL when the entity has statements in the internal data source. */
  dataSourceKind: DataSourceKind;
  isEditable: boolean;
  properties: EntityProperty[];
  sameAs: SameAs[];
}

/** Body of POST /entities: the types (only their IRI is read) and the properties of the new entity. */
export interface CreateEntityRequest {
  types: Pick<EntityType, 'iri'>[];
  properties: EntityProperty[];
}

/** Body of PUT /entities/by-iri: the complete internal part of the entity (its internal types and properties). */
export interface ReplaceInternalPartOfEntityRequest {
  typeIris: string[];
  properties: EntityProperty[];
}
