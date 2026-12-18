// The relation rows of the displayed entity in the entity editor (relation-entities.md §3): one row per relation class,
// one bullet per relation entity, and each bullet's sub-form. Pure functions over the entity and the ontology catalog.
import { RelationOfEntity, RelationSide } from '../../models/entity.model';
import { RelationClass } from '../../models/ontology-catalog.model';
import { ontologyNamespaceOfType } from '../../shared/utils/ontology-catalog';
import {
  RELATION_CONNECTS_IRI, RELATION_HAS_SOURCE_IRI, RELATION_HAS_TARGET_IRI, isEntirelyInternal, relationClassOfIri, relationClassesOfCatalog,
  relationClassesOfferedForTypes, relationDisplayNameOf, relationRowLabelOf, relationValuedPropertyIrisOfCatalog
} from '../../shared/utils/relation-classes';
import { EditableEntity } from './editable-entity';
import { PropertySheetOptions, SheetProperty, buildPropertySheets } from './property-sheet';

/** One relation entity of a relation row, with the rows of its sub-form. */
export interface RelationBullet {
  editableRelationEntity: EditableEntity;
  /** The target line ("target", or "connected with" for a connecting relation), first, then the main and other rows. */
  subFormRows: SheetProperty[];
  /** How many of subFormRows are main rows (the target line and the configured main properties, shown even empty). */
  subFormMainRowCount: number;
  /** Only an entirely internal relation can be deleted or turned into direct links. */
  isEntirelyInternal: boolean;
  /** "Session 3 → Abigael Kelele", for the messages. */
  displayName: string;
  /** "Performance Relation", for the messages. */
  relationClassLabel: string;
  /** On the target side: the names of the relation's sources, each with its IRI. */
  sources: { iri: string; name: string }[];
}

/** The row of one relation class on the displayed entity's page. */
export interface RelationRow {
  relationClass: RelationClass;
  sideOfDisplayedEntity: RelationSide;
  label: string;
  /** A configured main relation, shown even without relation entity. */
  isMainRelation: boolean;
  /** The target side: a read-only list. */
  isReadOnly: boolean;
  bullets: RelationBullet[];
  /** A bullet with only the target drop-down: choosing a target creates the relation. */
  isNewRelationBulletShown: boolean;
}

/** The relation rows of one ontology tab. */
export interface RelationRowsOfTab {
  /** Main relation rows shown right after the main property row of their equivalent property, by its IRI. */
  mainRelationRowsByEquivalentPropertyIri: Record<string, RelationRow[]>;
  /** The other main relation rows, after the main property rows. */
  unplacedMainRelationRows: RelationRow[];
  /** Relations that are not main relations, in "Other properties". */
  otherRelationRows: RelationRow[];
  /** The read-only rows of the relations of which the entity is the target, in the incoming statements section. */
  targetRelationRows: RelationRow[];
}

export function emptyRelationRowsOfTab(): RelationRowsOfTab {
  return { mainRelationRowsByEquivalentPropertyIri: {}, unplacedMainRelationRows: [], otherRelationRows: [], targetRelationRows: [] };
}

/** The predicate of the first line of a relation's sub-form: its target, or its connected entities. */
export function targetLinePredicateIriOf(relationClass: RelationClass): string {
  return relationClass.shape === 'DIRECTED' ? RELATION_HAS_TARGET_IRI : RELATION_CONNECTS_IRI;
}

/** The configured main properties of a relation class (`mainRelations`), full IRIs. */
export function mainPropertyIrisOfRelationClass(relationClass: RelationClass, ontologyCatalog: Record<string, any>): string[] {
  const ontologyNamespace = ontologyNamespaceOfType(relationClass.iri, ontologyCatalog);
  return ontologyNamespace ? ontologyCatalog[ontologyNamespace]?.mainPropertiesByRelationClassLocalName?.[relationClass.localName] ?? [] : [];
}

/**
 * The sheet options of a relation entity: its source and target (or connected entities) first, then the configured
 * main properties of its class, which replace those of its types; no name field.
 */
export function relationEntitySheetOptions(relationClass: RelationClass, ontologyCatalog: Record<string, any>,
                                           isSourceShown: boolean, internalDataSourceShortName: string | null): PropertySheetOptions {
  const linePredicateIris = relationClass.shape === 'DIRECTED'
    ? (isSourceShown ? [RELATION_HAS_SOURCE_IRI, RELATION_HAS_TARGET_IRI] : [RELATION_HAS_TARGET_IRI])
    : [RELATION_CONNECTS_IRI];
  const hiddenPredicateIris = relationValuedPropertyIrisOfCatalog(ontologyCatalog);
  if (!isSourceShown && relationClass.shape === 'DIRECTED') hiddenPredicateIris.add(RELATION_HAS_SOURCE_IRI);
  return {
    mainPropertyIrisOverride: { typeKey: relationClass.localName, propertyIris: [...linePredicateIris, ...mainPropertyIrisOfRelationClass(relationClass, ontologyCatalog)] },
    hasNameField: false,
    hiddenPredicateIris,
    internalDataSourceShortName,
    rowLabelByPredicateIri: { [RELATION_HAS_SOURCE_IRI]: 'source', [RELATION_HAS_TARGET_IRI]: 'target', [RELATION_CONNECTS_IRI]: 'connected with' }
  };
}

/** A relation entity as a bullet of the displayed entity's relation row (its source hidden: it is the displayed entity). */
export function buildRelationBullet(relationEntity: any, relationClass: RelationClass, ontologyCatalog: Record<string, any>,
                                    internalDataSourceShortName: string | null): RelationBullet {
  const relationEntityTypeIris = (relationEntity.types ?? []).map((entityType: any) => entityType.iri);
  const propertySheets = buildPropertySheets(relationEntity, relationEntityTypeIris, ontologyCatalog,
    relationEntitySheetOptions(relationClass, ontologyCatalog, false, internalDataSourceShortName));
  const mainRows = Object.values(propertySheets).flatMap(propertySheet => Object.values(propertySheet.mainPropertyRowsByType).flat());
  const otherRows = Object.values(propertySheets).flatMap(propertySheet => propertySheet.otherProperties);
  const sourceProperty = (relationEntity.properties ?? []).find((entityProperty: any) => entityProperty.predicateIri === RELATION_HAS_SOURCE_IRI);
  return {
    editableRelationEntity: new EditableEntity(relationEntity),
    subFormRows: [...mainRows, ...otherRows],
    subFormMainRowCount: mainRows.length,
    isEntirelyInternal: isEntirelyInternal(relationEntity),
    displayName: relationDisplayNameOf(relationEntity) ?? relationClass.label,
    relationClassLabel: relationClass.label,
    sources: (sourceProperty?.values ?? []).filter((value: any) => !!value?.value)
      .map((value: any) => ({ iri: value.value, name: value.linkedEntityName || value.value }))
  };
}

/**
 * The relation rows of the displayed entity, per ontology tab:
 * - main relations (`mainRelations`) whose source (or connected) types fit the entity: in "Main properties", after
 *   the row of their equivalent property when it is shown, with a new-relation bullet when they have no entity;
 * - the other relations of which the entity is the source or a connected entity, and those chosen in the property
 *   selector (`addedRelationClassIris`, with a new-relation bullet): in "Other properties";
 * - the relations of which it is the target: read-only rows, in the incoming statements section of the tab.
 */
export function buildRelationRows(displayedEntity: any, typeIrisWithSuperclasses: ReadonlySet<string>, ontologyCatalog: Record<string, any>,
                                  mainPropertyPredicateIrisByNamespace: Record<string, ReadonlySet<string>>,
                                  relationClassIrisWithNewBullet: ReadonlySet<string>,
                                  internalDataSourceShortName: string | null): Record<string, RelationRowsOfTab> {
  const relationRowsByNamespace: Record<string, RelationRowsOfTab> = {};
  for (const ontologyNamespace of Object.keys(ontologyCatalog)) relationRowsByNamespace[ontologyNamespace] = emptyRelationRowsOfTab();

  const relationsOfEntity: RelationOfEntity[] = displayedEntity?.relations ?? [];
  const rowByKey = new Map<string, RelationRow>();
  const rowOf = (relationClass: RelationClass, sideOfDisplayedEntity: RelationSide): RelationRow => {
    const rowKey = relationClass.iri + '|' + (sideOfDisplayedEntity === 'TARGET' ? 'TARGET' : 'EDITABLE');
    let relationRow = rowByKey.get(rowKey);
    if (!relationRow) {
      relationRow = {
        relationClass, sideOfDisplayedEntity, label: relationRowLabelOf(relationClass, sideOfDisplayedEntity, ontologyCatalog),
        isMainRelation: false, isReadOnly: sideOfDisplayedEntity === 'TARGET', bullets: [],
        isNewRelationBulletShown: sideOfDisplayedEntity !== 'TARGET' && relationClassIrisWithNewBullet.has(relationClass.iri)
      };
      rowByKey.set(rowKey, relationRow);
    }
    return relationRow;
  };

  // main relations first, in configuration order
  const relationClassesOfferedForEntity = new Set(relationClassesOfferedForTypes(typeIrisWithSuperclasses, relationClassesOfCatalog(ontologyCatalog)).map(relationClass => relationClass.iri));
  for (const ontologyCatalogEntry of Object.values<any>(ontologyCatalog)) {
    for (const mainRelationClassIri of ontologyCatalogEntry?.mainRelationClassIris ?? []) {
      const relationClass = relationClassOfIri(mainRelationClassIri, ontologyCatalog);
      if (!relationClass || !relationClassesOfferedForEntity.has(relationClass.iri)) continue;
      rowOf(relationClass, relationClass.shape === 'DIRECTED' ? 'SOURCE' : 'CONNECTED').isMainRelation = true;
    }
  }
  for (const relationOfEntity of relationsOfEntity) {
    const relationClass = relationClassOfIri(relationOfEntity.relationClassIri, ontologyCatalog);
    if (!relationClass) continue;
    rowOf(relationClass, relationOfEntity.sideOfEntity).bullets.push(
      buildRelationBullet(relationOfEntity.relationEntity, relationClass, ontologyCatalog, internalDataSourceShortName));
  }
  for (const relationClassIri of relationClassIrisWithNewBullet) {
    const relationClass = relationClassOfIri(relationClassIri, ontologyCatalog);
    if (relationClass) rowOf(relationClass, relationClass.shape === 'DIRECTED' ? 'SOURCE' : 'CONNECTED');
  }

  for (const relationRow of rowByKey.values()) {
    if (relationRow.isMainRelation && relationRow.bullets.length === 0) relationRow.isNewRelationBulletShown = true;
    const ontologyNamespace = ontologyNamespaceOfType(relationRow.relationClass.iri, ontologyCatalog);
    if (!ontologyNamespace) continue;
    const relationRowsOfTab = relationRowsByNamespace[ontologyNamespace];
    if (relationRow.isReadOnly) {
      relationRowsOfTab.targetRelationRows.push(relationRow);
      continue;
    }
    if (!relationRow.isMainRelation) {
      relationRowsOfTab.otherRelationRows.push(relationRow);
      continue;
    }
    const equivalentPropertyIri = relationRow.relationClass.equivalentPropertyIri;
    if (equivalentPropertyIri && mainPropertyPredicateIrisByNamespace[ontologyNamespace]?.has(equivalentPropertyIri)) {
      (relationRowsOfTab.mainRelationRowsByEquivalentPropertyIri[equivalentPropertyIri] ??= []).push(relationRow);
    } else {
      relationRowsOfTab.unplacedMainRelationRows.push(relationRow);
    }
  }
  for (const relationRowsOfTab of Object.values(relationRowsByNamespace)) {
    relationRowsOfTab.otherRelationRows.sort((firstRow, secondRow) => firstRow.label.localeCompare(secondRow.label));
    relationRowsOfTab.targetRelationRows.sort((firstRow, secondRow) => firstRow.label.localeCompare(secondRow.label));
  }
  return relationRowsByNamespace;
}

/** Every relation row of a tab. */
export function allRelationRowsOfTab(relationRowsOfTab: RelationRowsOfTab | null | undefined): RelationRow[] {
  if (!relationRowsOfTab) return [];
  return [...Object.values(relationRowsOfTab.mainRelationRowsByEquivalentPropertyIri).flat(), ...relationRowsOfTab.unplacedMainRelationRows,
    ...relationRowsOfTab.otherRelationRows, ...relationRowsOfTab.targetRelationRows];
}

