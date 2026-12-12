// The parts of an entity as GET /entities/by-iri answers it (backend EntityTypeDto, EntityPropertyDto, EntityPropertyValueDto)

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
  propertyDefinition?: any;
}
