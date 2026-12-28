// The incoming statements section of the entity editor (incoming-statements-section.md §5): the triples of the data
// sources whose object is the displayed entity, one row per predicate, in the tab of the predicate's ontology, or in
// the unknown-ontologies tab. Pure functions over the GET /entities/by-iri/incoming-statements answer and the catalog.
import { IncomingProperty, IncomingStatement, IncomingStatements } from '../../models/entity.model';
import { localNameOfIri } from '../../shared/utils/iri-names';
import { ontologyNamespaceOfProperty } from '../../shared/utils/ontology-catalog';
import { propertyLabelOf } from '../../shared/utils/relation-classes';
import { UNKNOWN_ONTOLOGIES_TAB_KEY, unknownOntologyPropertyLabelOf } from './property-sheet';

/** The statements shown at first, and added by each "Show more", per predicate. */
export const INCOMING_STATEMENT_PAGE_SIZE = 20;

/** One predicate of the incoming statements section, labelled in the direction of the displayed entity. */
export interface IncomingPropertyRow {
  predicateIri: string;
  /** The inverse property's label ("performs or performed"); else the predicate's, after ← ("← has creator"). */
  label: string;
  /** The stored predicate, under an inverse label ("← is or was performed by"); null when the label is already it. */
  storedPredicateLabel: string | null;
  /** The label of the inverse property, for the ↔ tooltip; null when none. */
  inversePropertyLabel: string | null;
  /** The statements loaded so far. */
  statements: IncomingStatement[];
  /** Every statement of the predicate, loaded or not. */
  statementCount: number;
  internalStatementCount: number;
  externalDataSourceShortNames: string[];
}

/**
 * The tab of a predicate: the ontology of the catalog that borrows it or whose namespace holds it, else the
 * unknown-ontologies tab. A row gathers subjects of any type: a predicate borrowed for its domains only (rdf:value) is
 * not taken as borrowed.
 */
export function tabKeyOfPredicate(predicateIri: string, ontologyCatalog: Record<string, any>): string {
  return ontologyNamespaceOfProperty(predicateIri, ontologyCatalog) ?? UNKNOWN_ONTOLOGIES_TAB_KEY;
}

/** The label of a predicate: its definition's, else the catalog's, else its CURIE or local name. */
function predicateLabelOf(incomingProperty: IncomingProperty, ontologyCatalog: Record<string, any>): string {
  return incomingProperty.propertyDefinition?.label
    ?? propertyLabelOf(incomingProperty.predicateIri, ontologyCatalog)
    ?? unknownOntologyPropertyLabelOf(incomingProperty.predicateIri);
}

/**
 * One row: the inverse property's label when the ontology has one (the row reads from the displayed entity, as the
 * property card does), with the stored predicate under it; a symmetric predicate reads the same both ways; any other
 * gets ← before its own label.
 */
export function buildIncomingPropertyRow(incomingProperty: IncomingProperty, ontologyCatalog: Record<string, any>): IncomingPropertyRow {
  const predicateLabel = predicateLabelOf(incomingProperty, ontologyCatalog);
  const inversePropertyLabel = incomingProperty.inversePropertyIri
    ? propertyLabelOf(incomingProperty.inversePropertyIri, ontologyCatalog) ?? localNameOfIri(incomingProperty.inversePropertyIri)
    : incomingProperty.propertyDefinition?.inverseLabel ?? null;
  const isSymmetric = !!incomingProperty.propertyDefinition?.isSymmetric;
  return {
    predicateIri: incomingProperty.predicateIri,
    label: inversePropertyLabel ?? (isSymmetric ? predicateLabel : `← ${predicateLabel}`),
    storedPredicateLabel: inversePropertyLabel ? `← ${predicateLabel}` : null,
    inversePropertyLabel,
    statements: [...(incomingProperty.statements ?? [])],
    statementCount: incomingProperty.statementCount,
    internalStatementCount: incomingProperty.internalStatementCount ?? 0,
    externalDataSourceShortNames: incomingProperty.externalDataSourceShortNames ?? []
  };
}

/** The rows of every tab (an ontology namespace, or UNKNOWN_ONTOLOGIES_TAB_KEY), each sorted by label. */
export function buildIncomingPropertyRowsByTab(incomingStatements: IncomingStatements | null,
                                               ontologyCatalog: Record<string, any>): Record<string, IncomingPropertyRow[]> {
  const incomingPropertyRowsByTab: Record<string, IncomingPropertyRow[]> = {};
  for (const incomingProperty of incomingStatements?.incomingProperties ?? []) {
    const tabKey = tabKeyOfPredicate(incomingProperty.predicateIri, ontologyCatalog);
    (incomingPropertyRowsByTab[tabKey] ??= []).push(buildIncomingPropertyRow(incomingProperty, ontologyCatalog));
  }
  for (const incomingPropertyRows of Object.values(incomingPropertyRowsByTab)) {
    incomingPropertyRows.sort((firstRow, secondRow) => firstRow.label.replace('← ', '').localeCompare(secondRow.label.replace('← ', '')));
  }
  return incomingPropertyRowsByTab;
}

/** A row with the next page of its statements appended (statements already shown are not repeated). */
export function withNextIncomingStatementPage(incomingPropertyRow: IncomingPropertyRow, nextPage: IncomingProperty): IncomingPropertyRow {
  const keyOf = (incomingStatement: IncomingStatement) => `${incomingStatement.subjectIri}|${incomingStatement.dataSourceKind}`;
  const shownKeys = new Set(incomingPropertyRow.statements.map(keyOf));
  return {
    ...incomingPropertyRow,
    statements: [...incomingPropertyRow.statements, ...(nextPage.statements ?? []).filter(incomingStatement => !shownKeys.has(keyOf(incomingStatement)))],
    statementCount: nextPage.statementCount
  };
}

/** What deleting the displayed entity does to the statements pointing to it, for the confirmation. */
export interface IncomingStatementsOfDeletedEntity {
  internalStatementCount: number;
  externalStatementCount: number;
  externalDataSourceShortNames: string[];
  /** The names of the subjects of the internal statements loaded so far. */
  internalSubjectNames: string[];
}

export function incomingStatementsOfDeletedEntity(incomingPropertyRowsByTab: Record<string, IncomingPropertyRow[]>): IncomingStatementsOfDeletedEntity {
  const allRows = Object.values(incomingPropertyRowsByTab).flat();
  const internalStatementCount = allRows.reduce((count, row) => count + row.internalStatementCount, 0);
  const externalStatementCount = allRows.reduce((count, row) => count + row.statementCount - row.internalStatementCount, 0);
  const externalDataSourceShortNames = [...new Set(allRows.flatMap(row => row.externalDataSourceShortNames))].sort();
  const internalSubjectNames = [...new Set(allRows.flatMap(row => row.statements)
    .filter(incomingStatement => incomingStatement.dataSourceKind === 'INTERNAL')
    .map(incomingStatement => incomingStatement.subjectDisplayName ?? 'anonymous node'))];
  return { internalStatementCount, externalStatementCount, externalDataSourceShortNames, internalSubjectNames };
}
