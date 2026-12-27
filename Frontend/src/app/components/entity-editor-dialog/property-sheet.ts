// The property sheet of an entity in the entity editor: per ontology tab, its name field, its main property rows and
// its other properties. Pure functions over an entity and the ontology catalog, used for the displayed entity and for
// each relation entity of a relation sub-form.
import { ValueKind } from '../../models/entity.model';
import { OntologyCatalog, PropertyDefinition, PropertyKind } from '../../models/ontology-catalog.model';
import { compactIri } from '../../shared/utils/curies';
import { isIriInNamespace, localNameOfIri, namespaceWithSeparatorOf } from '../../shared/utils/iri-names';
import { ontologyNamespaceOfProperty } from '../../shared/utils/ontology-catalog';
import {
  RDFS_LITERAL_IRI, RDF_LANG_STRING_IRI, datatypeIriOfChoice, isLiteralDatatypeChoiceId, isUntypedDatatypeIri
} from '../../shared/utils/literal-datatypes';

export const RICO_NAME_PROPERTY_IRI = 'https://www.ica.org/standards/RiC/ontology#name';

/**
 * The bookkeeping dates (InternalDataBookkeeping): written by the backend, which ignores them in the requests of the
 * editor; their rows are read-only.
 */
export const BOOKKEEPING_PREDICATE_IRIS: ReadonlySet<string> = new Set([
  'http://purl.org/dc/terms/created',
  'http://purl.org/dc/terms/modified'
]);

/** The kind of a row's property, from its definition (the entity's own types first); null outside the defined ontologies. */
export function propertyKindOfRow(property: any): PropertyKind | null {
  return property?.propertyKind ?? property?.propertyDefinition?.kind ?? null;
}

/** A row of a *text or link property*: each value is a literal or a link, a new value starts as a literal. */
export function isTextOrLinkRow(property: any): boolean {
  return propertyKindOfRow(property) === 'TEXT_OR_LINK_PROPERTY';
}

/**
 * The kind of the new values of a row, which decides what the row offers to add (a link chosen among the range
 * candidates, or a literal): IRI for an object property, LITERAL for a data property or a text or link property, else
 * the kind of its first value (a property of no defined ontology).
 */
export function valueKindOfNewValuesOf(property: any): ValueKind | null {
  const propertyKind = propertyKindOfRow(property);
  if (propertyKind === 'OBJECT_PROPERTY') return 'IRI';
  if (propertyKind === 'DATA_PROPERTY' || propertyKind === 'TEXT_OR_LINK_PROPERTY') return 'LITERAL';
  return property?.valueKind ?? null;
}

/**
 * The key of the unknown-ontologies tab among the ontology namespaces (it cannot be one): the properties of no defined
 * ontology, outgoing and incoming (incoming-statements-section.md §5.4).
 */
export const UNKNOWN_ONTOLOGIES_TAB_KEY = 'urn:fieldarchive:unknown-ontologies';

/** The label of a property of no defined ontology: its CURIE when its namespace has a standard prefix, else its local name. */
export function unknownOntologyPropertyLabelOf(predicateIri: string): string {
  const curieOrIri = compactIri(predicateIri, {});
  return curieOrIri !== predicateIri ? curieOrIri : localNameOfIri(predicateIri);
}

/** The namespace shown under the label of a property of no defined ontology. */
export function unknownOntologyNamespaceOf(predicateIri: string): string {
  return namespaceWithSeparatorOf(predicateIri);
}

/**
 * One property row of a sheet: an entity property (or an empty placeholder of a main property) with what the
 * ontology says of it. Rows are the entity's own property objects, so that editing a row edits the entity.
 */
export type SheetProperty = any;

/** What one ontology tab shows for one entity. */
export interface PropertySheet {
  /** rico:name, shown in the name field (RiC-O tab only), or null. */
  nameProperty: SheetProperty | null;
  /** The main property rows, keyed by the local name of the configured type. */
  mainPropertyRowsByType: Record<string, SheetProperty[]>;
  /** The entity's other properties in this ontology. */
  otherProperties: SheetProperty[];
}

/** How to build the sheets of an entity. */
export interface PropertySheetOptions {
  /**
   * When given, the whole "Main properties" block (full property IRIs, under this key): the main properties of a
   * relation entity (`mainRelations`) replace those of its types.
   */
  mainPropertyIrisOverride?: { typeKey: string; propertyIris: string[] } | null;
  /** Properties never shown (they stay in the entity and are saved unchanged). */
  hiddenPredicateIris?: ReadonlySet<string>;
  /** False for a relation entity: no name field. Default true. */
  hasNameField?: boolean;
  /** The short name of the internal data source, given to the empty name value. */
  internalDataSourceShortName?: string | null;
  /** Labels replacing those of the ontology in the main property rows ("target" for rico:relationHasTarget). */
  rowLabelByPredicateIri?: Record<string, string>;
  /**
   * The displayed entity only: its properties of no defined ontology go to a sheet under UNKNOWN_ONTOLOGIES_TAB_KEY
   * (in otherProperties), bookkeeping dates included. Without it they are in no sheet.
   */
  hasUnknownOntologiesSheet?: boolean;
}

export function emptyPropertySheet(): PropertySheet {
  return { nameProperty: null, mainPropertyRowsByType: {}, otherProperties: [] };
}

export function isBlankValue(value: any): boolean {
  return value == null || String(value).trim() === '';
}

/** The types and all their superclasses, from the hierarchies of the ontology catalog. */
export function typeIrisWithAllSuperclasses(typeIris: Iterable<string>, ontologyCatalog: OntologyCatalog | Record<string, any>): Set<string> {
  const directSuperclassesByTypeIri: Record<string, string[]> = {};
  for (const ontologyCatalogEntry of Object.values<any>(ontologyCatalog ?? {})) {
    const ontologyHierarchy = ontologyCatalogEntry?.superclassIrisByClassIri;
    if (ontologyHierarchy && typeof ontologyHierarchy === 'object') Object.assign(directSuperclassesByTypeIri, ontologyHierarchy);
  }
  const typeIrisAndSuperclasses = new Set<string>(typeIris);
  const typeIrisToVisit: string[] = [...typeIrisAndSuperclasses];
  while (typeIrisToVisit.length) {
    for (const superclassIri of directSuperclassesByTypeIri[typeIrisToVisit.pop()!] ?? []) {
      if (!typeIrisAndSuperclasses.has(superclassIri)) {
        typeIrisAndSuperclasses.add(superclassIri);
        typeIrisToVisit.push(superclassIri);
      }
    }
  }
  return typeIrisAndSuperclasses;
}

/**
 * The definition of a property for an entity: among the (property, domain) definitions, the one whose domain is one
 * of the entity's types, else one of their superclasses, else the first. A relation class narrows the range of
 * rico:relationHasTarget this way (PerformanceRelation → Agent).
 */
export function propertyDefinitionForEntity(
  propertyDefinitionsOfOntology: PropertyDefinition[], propertyIriOrLocalName: string,
  entityTypeIris: ReadonlySet<string>, entityTypeIrisWithSuperclasses: ReadonlySet<string>
): PropertyDefinition | undefined {
  const matchingDefinitions = propertyDefinitionsOfOntology.filter(definition =>
    definition.iri === propertyIriOrLocalName || localNameOfIri(definition.iri) === propertyIriOrLocalName);
  return matchingDefinitions.find(definition => !!definition.domainIri && entityTypeIris.has(definition.domainIri))
    ?? matchingDefinitions.find(definition => !!definition.domainIri && entityTypeIrisWithSuperclasses.has(definition.domainIri))
    ?? matchingDefinitions[0];
}

/** Whether a borrowed property is read-only on an entity: only on those of its domain (the backend has the same rule). */
function isReadOnlyForEntity(propertyDefinition: PropertyDefinition | undefined, entityTypeIrisWithSuperclasses: ReadonlySet<string>): boolean {
  return !!propertyDefinition?.isReadOnly && !!propertyDefinition.domainIri && entityTypeIrisWithSuperclasses.has(propertyDefinition.domainIri);
}

/** The range of a definition as the rows keep it: one IRI / local name, or the lists of an owl:unionOf. */
function rangeOfDefinition(propertyDefinition: any): { rangeIriOrIris: any; rangeLocalNameOrNames: any } {
  if (propertyDefinition?.rangeTypes?.length === 1) {
    return { rangeIriOrIris: propertyDefinition.rangeTypes[0].iri, rangeLocalNameOrNames: propertyDefinition.rangeTypes[0].localName };
  }
  if (propertyDefinition?.rangeTypes?.length > 1) {
    return {
      rangeIriOrIris: propertyDefinition.rangeTypes.map((rangeType: any) => rangeType.iri),
      rangeLocalNameOrNames: propertyDefinition.rangeTypes.map((rangeType: any) => rangeType.localName)
    };
  }
  return { rangeIriOrIris: null, rangeLocalNameOrNames: null };
}

/** The schema a main property row keeps in `propertyDefinition`. */
function mainPropertyRowSchemaOf(predicateIri: string, propertyDefinition: any): any {
  return {
    iri: predicateIri,
    label: propertyDefinition.label,
    kind: propertyDefinition.kind,
    cardinality: propertyDefinition.cardinality,
    ...rangeOfDefinition(propertyDefinition),
    domainIri: propertyDefinition.domainIri,
    domainLocalName: propertyDefinition.domainLocalName,
    datatypeCategory: propertyDefinition.datatypeCategory,
    datatypeIri: propertyDefinition.datatypeIri,
    isSymmetric: propertyDefinition.isSymmetric,
  };
}

/**
 * Builds the sheets of an entity, one per ontology of the catalog:
 * 1. each property goes to the "other properties" of its ontology (hidden ones are left out), which for a borrowed
 *    property may depend on the entity's types;
 * 2. each gets its ontology definition (label, range, domain, datatype, cardinality);
 * 3. the configured main properties of the entity's types (and superclasses) move out of the other properties into
 *    the main property rows, an empty placeholder standing for one the entity does not have;
 * 4. rico:name moves to the name field; an entity without one gets an empty name value, added to its properties.
 * The entity's property objects are annotated in place (the rows are them).
 */
export function buildPropertySheets(entity: any, entityTypeIris: string[], ontologyCatalog: Record<string, any>,
                                    options: PropertySheetOptions = {}): Record<string, PropertySheet> {
  const propertySheetByNamespace: Record<string, PropertySheet> = {};
  for (const ontologyNamespace of Object.keys(ontologyCatalog)) propertySheetByNamespace[ontologyNamespace] = emptyPropertySheet();

  const entityProperties: any[] = entity?.properties ?? [];
  const hiddenPredicateIris = options.hiddenPredicateIris ?? new Set<string>();
  const entityTypeIriSet = new Set(entityTypeIris);
  const entityTypeIrisWithSuperclasses = typeIrisWithAllSuperclasses(entityTypeIris, ontologyCatalog);

  // 1. distribute
  const unknownOntologiesSheet = emptyPropertySheet();
  for (const entityProperty of entityProperties) {
    if (hiddenPredicateIris.has(entityProperty.predicateIri)) continue;
    if (!entityProperty.predicateIri) continue;
    const ontologyNamespace = ontologyNamespaceOfProperty(entityProperty.predicateIri, ontologyCatalog, entityTypeIrisWithSuperclasses);
    entityProperty.predicateLocalName = localNameOfIri(entityProperty.predicateIri);
    (ontologyNamespace ? propertySheetByNamespace[ontologyNamespace] : unknownOntologiesSheet).otherProperties.push(entityProperty);
  }
  if (options.hasUnknownOntologiesSheet && unknownOntologiesSheet.otherProperties.length) {
    unknownOntologiesSheet.otherProperties.sort((firstProperty, secondProperty) =>
      unknownOntologyPropertyLabelOf(firstProperty.predicateIri).localeCompare(unknownOntologyPropertyLabelOf(secondProperty.predicateIri)));
    propertySheetByNamespace[UNKNOWN_ONTOLOGIES_TAB_KEY] = unknownOntologiesSheet;
  }

  // 2. attach the definitions
  for (const entityProperty of entityProperties) {
    for (const ontologyCatalogEntry of Object.values<any>(ontologyCatalog)) {
      const definitionsOfThisProperty = (ontologyCatalogEntry.propertyDefinitions ?? [])
        .filter((definition: PropertyDefinition) => definition.iri === entityProperty.predicateIri);
      const propertyDefinition = propertyDefinitionForEntity(definitionsOfThisProperty, entityProperty.predicateIri,
        entityTypeIriSet, entityTypeIrisWithSuperclasses);
      if (!propertyDefinition) continue;
      const { rangeIriOrIris, rangeLocalNameOrNames } = rangeOfDefinition(propertyDefinition);
      entityProperty.propertyKind = propertyDefinition.kind;
      entityProperty.predicateLabel = propertyDefinition.label;
      entityProperty.cardinality = propertyDefinition.cardinality;
      entityProperty.rangeIriOrIris = rangeIriOrIris === null ? null : [rangeIriOrIris].flat();
      entityProperty.rangeLocalNameOrNames = rangeLocalNameOrNames === null ? null : [rangeLocalNameOrNames].flat();
      entityProperty.domainIri = propertyDefinition.domainIri;
      entityProperty.domainLocalName = propertyDefinition.domainLocalName;
      entityProperty.datatypeCategory = propertyDefinition.datatypeCategory;
      entityProperty.datatypeIri = propertyDefinition.datatypeIri;
      entityProperty.isSymmetric = propertyDefinition.isSymmetric;
      entityProperty.isReadOnlyRow = isReadOnlyForEntity(propertyDefinition, entityTypeIrisWithSuperclasses);
    }
  }

  // 3. main property rows
  for (const [ontologyNamespace, ontologyCatalogEntry] of Object.entries<any>(ontologyCatalog)) {
    buildMainPropertyRows(propertySheetByNamespace[ontologyNamespace], ontologyNamespace, ontologyCatalogEntry,
      entityTypeIriSet, entityTypeIrisWithSuperclasses, options);
  }

  // 4. name field
  if (options.hasNameField !== false) {
    for (const [ontologyNamespace, ontologyCatalogEntry] of Object.entries<any>(ontologyCatalog)) {
      moveRicoNamePropertyToNameField(entity, propertySheetByNamespace[ontologyNamespace], ontologyNamespace, ontologyCatalogEntry, ontologyCatalog, options);
    }
  }
  return propertySheetByNamespace;
}

function isRicoNameProperty(predicateIriOrLocalName: string, ontologyNamespace: string): boolean {
  return predicateIriOrLocalName === RICO_NAME_PROPERTY_IRI
    || (predicateIriOrLocalName === 'name' && isIriInNamespace(RICO_NAME_PROPERTY_IRI, ontologyNamespace));
}

/**
 * The "Main properties" block of one tab: for each configured type that the entity has (directly or through a
 * superclass), its configured properties, each the entity's own property (moved out of the other properties) or an
 * empty placeholder. The configuration is only read.
 */
function buildMainPropertyRows(propertySheet: PropertySheet, ontologyNamespace: string, ontologyCatalogEntry: any,
                               entityTypeIris: ReadonlySet<string>, entityTypeIrisWithSuperclasses: ReadonlySet<string>,
                               options: PropertySheetOptions): void {
  const propertyDefinitionsOfOntology: any[] = ontologyCatalogEntry?.propertyDefinitions || [];
  const otherProperties = propertySheet.otherProperties;
  propertySheet.mainPropertyRowsByType = {};

  let configuredMainPropertiesByType: Record<string, any[]>;
  if (options.mainPropertyIrisOverride) {
    // a relation entity: its configured list, only the properties of this ontology
    const propertyIrisOfOntology = options.mainPropertyIrisOverride.propertyIris.filter(propertyIri => isIriInNamespace(propertyIri, ontologyNamespace));
    configuredMainPropertiesByType = propertyIrisOfOntology.length ? { [options.mainPropertyIrisOverride.typeKey]: propertyIrisOfOntology } : {};
  } else {
    configuredMainPropertiesByType = ontologyCatalogEntry?.mainPropertiesByTypeLocalName;
    if (!configuredMainPropertiesByType || typeof configuredMainPropertiesByType !== 'object') return;
  }

  const applicableTypeLocalNames = new Set<string>();
  for (const typeIri of entityTypeIrisWithSuperclasses) {
    if (isIriInNamespace(typeIri, ontologyNamespace)) applicableTypeLocalNames.add(localNameOfIri(typeIri));
  }
  const hiddenPredicateIris = options.hiddenPredicateIris ?? new Set<string>();
  // a property configured for both a type and its superclass is shown once
  const predicateIrisAlreadyPlaced = new Set<string>();

  for (const [configuredTypeKey, configuredPropertyIdentifiers] of Object.entries<any>(configuredMainPropertiesByType)) {
    if (!Array.isArray(configuredPropertyIdentifiers)) continue;
    const configuredTypeLocalName = localNameOfIri(configuredTypeKey);
    if (!options.mainPropertyIrisOverride && !applicableTypeLocalNames.has(configuredTypeLocalName)) continue;

    const mainPropertyRowsOfThisType: any[] = [];
    for (const configuredPropertyIdentifier of configuredPropertyIdentifiers) {
      // a predicate IRI or local name, whether the configuration gave a string or an object
      const configuredPredicateIriOrLocalName = (typeof configuredPropertyIdentifier === 'object' && configuredPropertyIdentifier !== null)
        ? (configuredPropertyIdentifier.predicate || configuredPropertyIdentifier.uri)
        : configuredPropertyIdentifier;
      if (!configuredPredicateIriOrLocalName || isRicoNameProperty(configuredPredicateIriOrLocalName, ontologyNamespace)) continue;

      const propertyDefinition: any = propertyDefinitionForEntity(propertyDefinitionsOfOntology, configuredPredicateIriOrLocalName,
        entityTypeIris, entityTypeIrisWithSuperclasses) || {};
      const predicateIri = propertyDefinition.iri || configuredPredicateIriOrLocalName;
      if (predicateIrisAlreadyPlaced.has(predicateIri) || hiddenPredicateIris.has(predicateIri)) continue;
      predicateIrisAlreadyPlaced.add(predicateIri);

      const existingPropertyIndex = otherProperties.findIndex(candidateProperty =>
        candidateProperty.predicateIri === configuredPredicateIriOrLocalName || localNameOfIri(candidateProperty.predicateIri) === configuredPredicateIriOrLocalName);
      const existingPropertyOfEntity = existingPropertyIndex !== -1 ? otherProperties.splice(existingPropertyIndex, 1)[0] : null;

      const mainPropertyRowSchema = mainPropertyRowSchemaOf(predicateIri, propertyDefinition);
      mainPropertyRowSchema.label = options.rowLabelByPredicateIri?.[predicateIri] ?? mainPropertyRowSchema.label;
      if (existingPropertyOfEntity) {
        existingPropertyOfEntity.propertyDefinition = mainPropertyRowSchema;
        mainPropertyRowsOfThisType.push(existingPropertyOfEntity);
      } else {
        // no value yet: a placeholder with a real predicate, so that it is tracked from the start
        mainPropertyRowsOfThisType.push({
          predicateIri: predicateIri,
          valueKind: propertyDefinition.kind === 'OBJECT_PROPERTY' ? 'IRI' : 'LITERAL',
          propertyKind: propertyDefinition.kind,
          isReadOnlyRow: isReadOnlyForEntity(propertyDefinition, entityTypeIrisWithSuperclasses),
          values: [],
          propertyDefinition: mainPropertyRowSchema,
        });
      }
    }
    if (mainPropertyRowsOfThisType.length) {
      propertySheet.mainPropertyRowsByType[configuredTypeLocalName] = [
        ...(propertySheet.mainPropertyRowsByType[configuredTypeLocalName] || []),
        ...mainPropertyRowsOfThisType
      ];
    }
  }
}

/**
 * Pulls rico:name out of the rows into the name field (RiC-O tab only). The entity's own rico:name is the one shown,
 * never a second, empty one next to it (on save, the empty one would overwrite the name); an entity without one
 * gets an empty, editable value, added to its properties so that it is saved.
 */
function moveRicoNamePropertyToNameField(entity: any, propertySheet: PropertySheet, ontologyNamespace: string, ontologyCatalogEntry: any,
                                        ontologyCatalog: Record<string, any>, options: PropertySheetOptions): void {
  const otherProperties = propertySheet.otherProperties;
  const propertyDefinitionsOfOntology: any[] = ontologyCatalogEntry?.propertyDefinitions || [];
  let ricoNameProperty: any = null;

  const ricoNameIndexInOtherProperties = otherProperties.findIndex(otherProperty => otherProperty?.predicateIri === RICO_NAME_PROPERTY_IRI);
  if (ricoNameIndexInOtherProperties !== -1) ricoNameProperty = otherProperties.splice(ricoNameIndexInOtherProperties, 1)[0];

  for (const mainPropertyRowsOfOneType of Object.values<any[]>(propertySheet.mainPropertyRowsByType)) {
    for (let index = mainPropertyRowsOfOneType.length - 1; index >= 0; index--) {
      if (mainPropertyRowsOfOneType[index]?.predicateIri === RICO_NAME_PROPERTY_IRI) {
        const [ricoNameRemovedFromMainPropertyRows] = mainPropertyRowsOfOneType.splice(index, 1);
        ricoNameProperty = ricoNameProperty || ricoNameRemovedFromMainPropertyRows;
      }
    }
  }

  if (!ricoNameProperty && isIriInNamespace(RICO_NAME_PROPERTY_IRI, ontologyNamespace)) {
    ricoNameProperty = (entity?.properties || []).find((entityProperty: any) => entityProperty?.predicateIri === RICO_NAME_PROPERTY_IRI) || null;
  }

  if (!ricoNameProperty && isIriInNamespace(RICO_NAME_PROPERTY_IRI, ontologyNamespace)) {
    const ricoNamePropertyDefinition = propertyDefinitionsOfOntology.find((definition: any) => definition.iri === RICO_NAME_PROPERTY_IRI) || {};
    ricoNameProperty = {
      predicateIri: RICO_NAME_PROPERTY_IRI,
      valueKind: 'LITERAL',
      predicateLocalName: localNameOfIri(RICO_NAME_PROPERTY_IRI),
      values: [{
        value: null, // not saved until a name is typed (saving drops null values)
        datatype: datatypeOfNewLiteralValue({ predicateIri: RICO_NAME_PROPERTY_IRI, values: [] }, ontologyCatalog, ricoNamePropertyDefinition),
        languageTag: null,
        linkedEntityName: '',
        dataSourceKind: 'INTERNAL',
        isBeingEdited: true,
        dataSourceShortName: options.internalDataSourceShortName ?? null
      }],
      propertyDefinition: {
        ...mainPropertyRowSchemaOf(RICO_NAME_PROPERTY_IRI, ricoNamePropertyDefinition),
        rangeLocalNameOrNames: ricoNamePropertyDefinition.rangeTypes?.length === 1 ? ricoNamePropertyDefinition.rangeTypes[0].localName : null,
        rangeIriOrIris: ricoNamePropertyDefinition.rangeTypes?.length === 1 ? ricoNamePropertyDefinition.rangeTypes[0].iri : null,
      },
    };
    if (entity?.properties) entity.properties.push(ricoNameProperty);
  }
  propertySheet.nameProperty = ricoNameProperty;
}

// ── Literal datatypes of new values ───────────────────────────────────────────

/**
 * The datatype that the property's range requires, or null when the range leaves it free (rdfs:Literal, or no
 * datatype known). xsd:string and rdf:langString are fixed too: plain text, a language string.
 */
export function fixedDatatypeIriOf(property: any, propertyDefinition?: any): string | null {
  const rangeDatatypeIri = (propertyDefinition ?? property?.propertyDefinition)?.datatypeIri ?? property?.datatypeIri ?? null;
  return !rangeDatatypeIri || rangeDatatypeIri === RDFS_LITERAL_IRI ? null : rangeDatatypeIri;
}

/** The datatype hint of configuration.json for a property (by its namespace and local name), if any. */
function hintedDatatypeChoiceIdOf(predicateIri: string | null | undefined, ontologyCatalog: Record<string, any>) {
  if (!predicateIri) return null;
  const ontologyNamespace = ontologyNamespaceOfProperty(predicateIri, ontologyCatalog);
  const hintedChoice = ontologyNamespace ? ontologyCatalog?.[ontologyNamespace]?.datatypeChoiceByPropertyLocalName?.[localNameOfIri(predicateIri)] : null;
  return isLiteralDatatypeChoiceId(hintedChoice) ? hintedChoice : null;
}

/**
 * The datatype of a new literal value of a property: the one the ontology requires; else the datatype of the
 * property's other values; else the datatype hint of configuration.json (e.g. a date); else none.
 */
export function datatypeOfNewLiteralValue(property: any, ontologyCatalog: Record<string, any>, propertyDefinition?: any): string | null {
  const fixedDatatypeIri = fixedDatatypeIriOf(property, propertyDefinition);
  if (fixedDatatypeIri) return isUntypedDatatypeIri(fixedDatatypeIri) || fixedDatatypeIri === RDF_LANG_STRING_IRI ? null : fixedDatatypeIri;
  const siblingDatatypeIri = (property?.values ?? [])
    .map((value: any) => value?.datatype)
    .find((datatypeIri: string | null) => !isUntypedDatatypeIri(datatypeIri) && datatypeIri !== RDF_LANG_STRING_IRI);
  if (siblingDatatypeIri) return siblingDatatypeIri;
  const hintedDatatypeChoiceId = hintedDatatypeChoiceIdOf(property?.predicateIri, ontologyCatalog);
  return hintedDatatypeChoiceId ? datatypeIriOfChoice(hintedDatatypeChoiceId, '') : null;
}

/** Whether a sheet has main property rows (the "Main properties" heading is shown). */
export function hasMainPropertyRows(mainPropertyRowsByType: Record<string, any[]> | null | undefined): boolean {
  return !!mainPropertyRowsByType && Object.keys(mainPropertyRowsByType).length > 0;
}

/** Every row of a sheet: the name field, the main property rows and the other properties. */
export function allRowsOfPropertySheet(propertySheet: PropertySheet | null | undefined): SheetProperty[] {
  if (!propertySheet) return [];
  const rows: SheetProperty[] = [];
  if (propertySheet.nameProperty) rows.push(propertySheet.nameProperty);
  for (const mainPropertyRowsOfOneType of Object.values(propertySheet.mainPropertyRowsByType)) rows.push(...mainPropertyRowsOfOneType);
  rows.push(...propertySheet.otherProperties);
  return rows;
}

/**
 * The properties "+ Add property" offers for an entity in one ontology: those whose domain is one of its types or
 * superclasses (and, in an ontology whose properties apply to any type, those declared without a domain), minus those
 * already shown and those never shown (the relation-valued properties) or read-only (the borrowed ones). One definition per property.
 */
export function addablePropertyDefinitionsOf(ontologyCatalogEntry: any, typeIrisWithSuperclasses: ReadonlySet<string>,
                                             predicateIrisAlreadyShown: ReadonlySet<string>, hiddenPredicateIris: ReadonlySet<string>): PropertyDefinition[] {
  const arePropertiesApplicableToAnyType = !!ontologyCatalogEntry?.arePropertiesApplicableToAnyType;
  const addablePropertyDefinitionByIri = new Map<string, PropertyDefinition>();
  for (const propertyDefinition of (ontologyCatalogEntry?.propertyDefinitions ?? []) as PropertyDefinition[]) {
    const isApplicable = propertyDefinition.domainIri !== null
      ? typeIrisWithSuperclasses.has(propertyDefinition.domainIri)
      : arePropertiesApplicableToAnyType;
    if (!isApplicable || propertyDefinition.isReadOnly || predicateIrisAlreadyShown.has(propertyDefinition.iri) || hiddenPredicateIris.has(propertyDefinition.iri)) continue;
    if (!addablePropertyDefinitionByIri.has(propertyDefinition.iri)) addablePropertyDefinitionByIri.set(propertyDefinition.iri, propertyDefinition);
  }
  return [...addablePropertyDefinitionByIri.values()];
}

/** The predicates a list of rows shows (for "+ Add property", which does not offer them again). */
export function predicateIrisOfRows(rows: SheetProperty[]): Set<string> {
  return new Set(rows.map(row => row?.predicateIri || row?.propertyDefinition?.iri).filter((predicateIri: string) => !!predicateIri));
}
