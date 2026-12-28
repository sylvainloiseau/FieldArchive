import { IncomingProperty, IncomingStatement } from '../../models/entity.model';
import {
  buildIncomingPropertyRowsByTab, incomingStatementsOfDeletedEntity, tabKeyOfPredicate, withNextIncomingStatementPage
} from './incoming-statement-rows';
import { UNKNOWN_ONTOLOGIES_TAB_KEY } from './property-sheet';

describe('incoming statement rows', () => {
  const RICO_NAMESPACE = 'https://www.ica.org/standards/RiC/ontology';
  const RICO = RICO_NAMESPACE + '#';
  const FOAF_NAMESPACE = 'http://xmlns.com/foaf/0.1/';

  const ontologyCatalog: any = {
    [RICO_NAMESPACE]: {
      name: 'RiC-O',
      propertyDefinitions: [
        { iri: RICO + 'isOrWasPerformedBy', localName: 'isOrWasPerformedBy', label: 'is or was performed by', isSymmetric: false },
        { iri: RICO + 'performsOrPerformed', localName: 'performsOrPerformed', label: 'performs or performed', isSymmetric: false },
        { iri: RICO + 'hasSibling', localName: 'hasSibling', label: 'has sibling', isSymmetric: true },
        { iri: RICO + 'hasOrHadSubject', localName: 'hasOrHadSubject', label: 'has or had subject', isSymmetric: false }
      ]
    },
    [FOAF_NAMESPACE]: { name: 'FOAF', propertyDefinitions: [] }
  };

  function statement(subjectName: string, dataSourceKind: 'INTERNAL' | 'EXTERNAL' = 'INTERNAL'): IncomingStatement {
    return {
      subjectIri: 'http://ex.org/' + subjectName, subjectDisplayName: subjectName, subjectTypeIris: [RICO + 'Activity'],
      dataSourceKind, dataSourceShortName: dataSourceKind === 'INTERNAL' ? 'alpha_internal' : 'corpusA', isAlsoStatedFromEntity: false
    };
  }

  function incomingProperty(predicateIri: string, statements: IncomingStatement[], extra: Partial<IncomingProperty> = {}): IncomingProperty {
    const definition = Object.values<any>(ontologyCatalog).flatMap(entry => entry.propertyDefinitions).find(propertyDefinition => propertyDefinition.iri === predicateIri) ?? null;
    return {
      predicateIri, propertyDefinition: definition, inversePropertyIri: null, statementCount: statements.length,
      internalStatementCount: statements.filter(incomingStatement => incomingStatement.dataSourceKind === 'INTERNAL').length,
      externalDataSourceShortNames: [...new Set(statements.filter(incomingStatement => incomingStatement.dataSourceKind === 'EXTERNAL')
        .map(incomingStatement => incomingStatement.dataSourceShortName!))],
      statements, ...extra
    };
  }

  it('puts a predicate in the tab of its ontology, else in the unknown-ontologies tab', () => {
    expect(tabKeyOfPredicate(RICO + 'isOrWasPerformedBy', ontologyCatalog)).toBe(RICO_NAMESPACE);
    expect(tabKeyOfPredicate(FOAF_NAMESPACE + 'knows', ontologyCatalog)).toBe(FOAF_NAMESPACE);
    expect(tabKeyOfPredicate('http://purl.org/dc/terms/subject', ontologyCatalog)).toBe(UNKNOWN_ONTOLOGIES_TAB_KEY);
  });

  it('puts a borrowed predicate in the tab of the ontology that borrows it, labelled with its inverse label', () => {
    const includesIri = 'http://id.loc.gov/vocabulary/preservation/relationshipSubType/inc';
    const premisNamespace = 'http://www.loc.gov/premis/rdf/v3/';
    const catalogWithPremis: any = { ...ontologyCatalog, [premisNamespace]: { name: 'premis', borrowedPropertyIris: [includesIri], propertyDefinitions: [] } };
    const includesDefinition: any = { iri: includesIri, localName: 'inc', label: 'includes', inverseLabel: 'is included in', isSymmetric: false };

    const rowsByTab = buildIncomingPropertyRowsByTab({ entityIri: 'http://ex.org/file1', incomingProperties: [
      incomingProperty(includesIri, [statement('S3 (4K)')], { propertyDefinition: includesDefinition })
    ] }, catalogWithPremis);

    expect(rowsByTab[premisNamespace].map(row => [row.label, row.storedPredicateLabel])).toEqual([['is included in', '← includes']]);
  });

  it('puts a predicate borrowed for its domains only (rdf:value) in the unknown-ontologies tab', () => {
    const rdfValueIri = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#value';
    const premisNamespace = 'http://www.loc.gov/premis/rdf/v3/';
    const catalogWithPremis: any = { ...ontologyCatalog, [premisNamespace]: {
      name: 'premis', borrowedPropertyIris: [rdfValueIri],
      propertyDefinitions: [{ iri: rdfValueIri, label: 'value', domainIri: premisNamespace + 'StorageLocation', isShownForDomainsOnly: true }]
    } };

    expect(tabKeyOfPredicate(rdfValueIri, catalogWithPremis)).toBe(UNKNOWN_ONTOLOGIES_TAB_KEY);
  });

  it('labels a row after the inverse property, with the stored predicate under it; else with ←; a symmetric one as it is', () => {
    const rowsByTab = buildIncomingPropertyRowsByTab({ entityIri: 'http://ex.org/ada', incomingProperties: [
      incomingProperty(RICO + 'isOrWasPerformedBy', [statement('Session 3')], { inversePropertyIri: RICO + 'performsOrPerformed' }),
      incomingProperty(RICO + 'hasOrHadSubject', [statement('Photo 001')]),
      incomingProperty(RICO + 'hasSibling', [statement('Cleo')]),
      incomingProperty('http://purl.org/dc/terms/subject', [statement('Notebook')])
    ] }, ontologyCatalog);

    expect(rowsByTab[RICO_NAMESPACE].map(row => [row.label, row.storedPredicateLabel])).toEqual([
      ['← has or had subject', null],
      ['has sibling', null],
      ['performs or performed', '← is or was performed by']
    ]);
    expect(rowsByTab[UNKNOWN_ONTOLOGIES_TAB_KEY].map(row => row.label)).toEqual(['← dcterms:subject']);
  });

  it('appends the next page of a row without repeating a statement', () => {
    const firstPage = incomingProperty(RICO + 'hasOrHadSubject', [statement('A'), statement('B')], { statementCount: 4 });
    const row = buildIncomingPropertyRowsByTab({ entityIri: 'http://ex.org/ada', incomingProperties: [firstPage] }, ontologyCatalog)[RICO_NAMESPACE][0];

    const nextRow = withNextIncomingStatementPage(row, { ...firstPage, statements: [statement('B'), statement('C'), statement('D')] });

    expect(nextRow.statements.map(incomingStatement => incomingStatement.subjectDisplayName)).toEqual(['A', 'B', 'C', 'D']);
  });

  it('counts the internal and external statements pointing to an entity to delete', () => {
    const rowsByTab = buildIncomingPropertyRowsByTab({ entityIri: 'http://ex.org/ada', incomingProperties: [
      incomingProperty(RICO + 'hasOrHadSubject', [statement('Photo 001'), statement('Photo 002', 'EXTERNAL')]),
      incomingProperty('http://purl.org/dc/terms/subject', [statement('Notebook')])
    ] }, ontologyCatalog);

    expect(incomingStatementsOfDeletedEntity(rowsByTab)).toEqual({
      internalStatementCount: 2, externalStatementCount: 1, externalDataSourceShortNames: ['corpusA'],
      internalSubjectNames: ['Photo 001', 'Notebook']
    });
  });
});
