// The ontology catalog (GET /ontologies/catalog): per ontology namespace, the configured main lists,
// the types used in the project and the property definitions (backend OntologyCatalogEntryDto, OntologyPropertyDto…).

/** Whether a property's values are entities (IRIs) or literals; UNKNOWN when nothing tells. */
export type PropertyKind = 'OBJECT_PROPERTY' | 'DATA_PROPERTY' | 'UNKNOWN';

/** The kind of literal a data property takes, read from its range datatype. */
export type DatatypeCategory = 'STRING' | 'BOOLEAN' | 'INTEGER' | 'DECIMAL' | 'FLOAT' | 'DATETIME' | 'BINARY' | 'URI' | 'LITERAL';

/** One type of the range of an object property. */
export interface RangeType {
  iri: string;
  localName: string;
}

/** How many values a property may have for one domain; null means 0 (min) / unbounded (max). */
export interface Cardinality {
  min: number | null;
  max: number | null;
}

/** The definition of a property for one of its domains (one per (property, domain) pair). */
export interface PropertyDefinition {
  iri: string;
  localName: string;
  label: string | null;
  kind: PropertyKind;
  domainIri: string | null;
  domainLocalName: string | null;
  /** Object properties: the range types (several with owl:unionOf). */
  rangeTypes: RangeType[] | null;
  /** Data properties. */
  datatypeCategory: DatatypeCategory | null;
  datatypeIri: string | null;
  /** "*" for rdf:langString. */
  language: string | null;
  cardinality: Cardinality | null;
}

/** A type defined by an ontology file. */
export interface OntologyType {
  iri: string;
  localName: string;
  label: string | null;
}

/** One ontology of the catalog. A configuration section absent from configuration.json is null. */
export interface OntologyCatalogEntry {
  name: string;
  url: string | null;
  description: string | null;
  mainTypeIris: string[] | null;
  mainTerminologyIris: string[] | null;
  mainPropertiesByTypeLocalName: Record<string, string[]> | null;
  usedTypeIris: string[];
  otherDefinedTypes: OntologyType[];
  propertyDefinitions: PropertyDefinition[];
  superclassIrisByClassIri: Record<string, string[]>;
  hiddenPropertyLocalNames: string[] | null;
  /**
   * The datatype hints of configuration.json (`datatypeHints`): property local name → the datatype choice
   * offered first for its new values (a LiteralDatatypeChoiceId: "date", "edtfDate"…).
   */
  datatypeChoiceByPropertyLocalName: Record<string, string> | null;
}

/** The ontology catalog, keyed by the ontology's namespace. */
export type OntologyCatalog = Record<string, OntologyCatalogEntry>;
