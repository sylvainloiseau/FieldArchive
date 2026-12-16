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
  /** The relation entities linking this entity; read one level deep (empty on a relation entity read this way). */
  relations: RelationOfEntity[];
}

/** The side of an entity in a relation entity that links it. */
export type RelationSide = 'SOURCE' | 'TARGET' | 'CONNECTED';

/** A relation entity linking an entity (backend RelationOfEntityDto). */
export interface RelationOfEntity {
  sideOfEntity: RelationSide;
  /** The most specific relation class of the relation entity. */
  relationClassIri: string;
  relationEntity: Entity;
}

/** Body of POST /entities/relations: sourceIri and targetIri for a DIRECTED class, connectedIris for a CONNECTING one. */
export interface CreateRelationRequest {
  relationClassIri: string;
  sourceIri: string | null;
  targetIri: string | null;
  connectedIris: string[] | null;
}

/** Body of POST /entities/relations/from-direct-link: the internal direct link to turn into a relation. */
export interface DirectLinkToRelationRequest {
  subjectIri: string;
  propertyIri: string;
  objectIri: string;
}

/** A direct link between two entities, with their names. */
export interface DirectLink {
  subjectIri: string;
  subjectName: string;
  propertyIri: string;
  propertyLabel: string;
  objectIri: string;
  objectName: string;
  /** The store already has it: it is not written twice. */
  isAlreadyPresent: boolean;
}

/** A statement of a relation that turning it into direct links deletes. */
export interface LostValue {
  propertyIri: string;
  propertyLabel: string;
  /** The literal, or the IRI of the linked entity (the subject when isRelationTheObject). */
  value: string;
  linkedEntityName: string | null;
  isRelationTheObject: boolean;
}

/** Answer of POST /entities/relations/to-direct-links: the direct links (written unless already present) and the values lost. */
export interface RelationToDirectLinksResult {
  directLinks: DirectLink[];
  valuesToLose: LostValue[];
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
