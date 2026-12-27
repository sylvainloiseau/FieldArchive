// The ontology catalog (GET /ontologies/catalog): per ontology namespace, the configured main lists,
// the types used in the project and the property definitions (backend OntologyCatalogEntryDto, OntologyPropertyDto…).

/**
 * Whether a property's values are entities (IRIs), literals, or either: a *text or link property*, declared without a
 * range and neither owl:ObjectProperty nor owl:DatatypeProperty. UNKNOWN is never in a property definition.
 */
export type PropertyKind = 'OBJECT_PROPERTY' | 'DATA_PROPERTY' | 'TEXT_OR_LINK_PROPERTY' | 'UNKNOWN';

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
  /** Declared owl:SymmetricProperty: `A P B` means `B P A`. */
  isSymmetric: boolean;
  /** The owl:inverseOf of the property (declared either way), null when none. */
  inversePropertyIri?: string | null;
  /** The label of the inverse, when it has no definition of its own (a borrowed property: "is included in"). */
  inverseLabel?: string | null;
  /** A borrowed property shown on an entity of its domain without being editable: the backend ignores it when saving. */
  isReadOnly?: boolean;
  /**
   * A borrowed property with other uses (rdf:value): in the tab of the ontology that borrows it on the entities of its
   * domains only, else a property of an unknown ontology.
   */
  isShownForDomainsOnly?: boolean;
}

/** How a relation class links entities: a source and a target, or connected entities. */
export type RelationShape = 'DIRECTED' | 'CONNECTING';

/** A relation class of RiC-O (a subclass of rico:Relation), read from its class definition (backend RelationClassDto). */
export interface RelationClass {
  iri: string;
  localName: string;
  /** The label configured in mainRelations, else the class's rdfs:label. */
  label: string;
  shape: RelationShape;
  /** DIRECTED: the types of the source; else empty. */
  sourceTypeIris: string[];
  /** DIRECTED: the types of the target; else empty. */
  targetTypeIris: string[];
  /** CONNECTING: the types of the connected entities; else empty. */
  connectedTypeIris: string[];
  /** The equivalent direct property (source → target, or between connected entities); null when none. */
  equivalentPropertyIri: string | null;
  /** DIRECTED: the direct property from the target to the source; null when none. */
  inverseEquivalentPropertyIri: string | null;
  rolePropertyIri: string | null;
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
  /** The relation classes of the ontology (RiC-O only), with the configured labels. */
  relationClasses: RelationClass[];
  /** The main relations of configuration.json (`mainRelations`), in configuration order; null when absent. */
  mainRelationClassIris: string[] | null;
  /** The configured main properties of each main relation (full IRIs); null when absent. */
  mainPropertiesByRelationClassLocalName: Record<string, string[]> | null;
  /** The "Relation types" section of the TypeNavigator: the main relations, then the relation types used in the project. */
  relationTypeIris: string[];
  /** The properties the relation rows replace (role properties, properties whose range is a relation): never shown nor offered. */
  relationValuedPropertyIris: string[];
  /**
   * configuration.json `arePropertiesApplicableToAnyType` (Dublin Core): the properties declared without a domain apply
   * to any entity, and the ontology's tab offers them even to an entity with no type of the ontology.
   */
  arePropertiesApplicableToAnyType: boolean;
  /**
   * The *borrowed properties*: properties of other vocabularies used with this ontology and shown in its tab
   * ("includes" and rdf:value with PREMIS), on any entity or on those of their domains only (`isShownForDomainsOnly`);
   * their definitions are among `propertyDefinitions`.
   */
  borrowedPropertyIris?: string[];
}

/** The ontology catalog, keyed by the ontology's namespace. */
export type OntologyCatalog = Record<string, OntologyCatalogEntry>;
