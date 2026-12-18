import { buildPropertySheets, RICO_NAME_PROPERTY_IRI, UNKNOWN_ONTOLOGIES_TAB_KEY, unknownOntologyPropertyLabelOf } from './property-sheet';

describe('buildPropertySheets', () => {
  const RICO_NAMESPACE = 'https://www.ica.org/standards/RiC/ontology';
  const RICO = RICO_NAMESPACE + '#';

  function definition(localName: string, domainLocalName: string, rangeLocalName: string | null, kind = 'OBJECT_PROPERTY') {
    return {
      iri: RICO + localName, localName, label: localName, kind,
      domainIri: RICO + domainLocalName, domainLocalName,
      rangeTypes: rangeLocalName ? [{ iri: RICO + rangeLocalName, localName: rangeLocalName }] : null,
      datatypeCategory: null, datatypeIri: null, language: null, cardinality: null, isSymmetric: false
    };
  }

  const ontologyCatalog: any = {
    [RICO_NAMESPACE]: {
      name: 'rico',
      mainPropertiesByTypeLocalName: { Activity: [RICO + 'isOrWasPerformedBy'] },
      propertyDefinitions: [
        definition('isOrWasPerformedBy', 'Activity', 'Agent'),
        definition('relationHasTarget', 'Relation', 'Thing'),
        definition('relationHasTarget', 'PerformanceRelation', 'Agent'),
        definition('relationCertainty', 'Relation', null, 'DATA_PROPERTY'),
        definition('name', 'Thing', null, 'DATA_PROPERTY')
      ],
      superclassIrisByClassIri: { [RICO + 'PerformanceRelation']: [RICO + 'Relation'] }
    }
  };

  it('builds the main property rows of the entity types, with a placeholder, and an empty name field', () => {
    const entity: any = { iri: 'http://ex.org/session', properties: [] };

    const propertySheet = buildPropertySheets(entity, [RICO + 'Activity'], ontologyCatalog)[RICO_NAMESPACE];

    expect(propertySheet.mainPropertyRowsByType['Activity'].map((row: any) => row.predicateIri)).toEqual([RICO + 'isOrWasPerformedBy']);
    expect(propertySheet.mainPropertyRowsByType['Activity'][0].values).toEqual([]);
    expect(propertySheet.nameProperty.predicateIri).toBe(RICO_NAME_PROPERTY_IRI);
    expect(entity.properties.length).toBe(1); // the empty name, saved once typed
  });

  it('gives a relation entity its configured main properties, the range of its own class, and no name field', () => {
    const entity: any = { iri: 'http://ex.org/relation', properties: [
      { predicateIri: RICO + 'relationHasTarget', valueKind: 'IRI', values: [{ value: 'http://ex.org/ada' }] }
    ] };

    const propertySheet = buildPropertySheets(entity, [RICO + 'PerformanceRelation'], ontologyCatalog, {
      mainPropertyIrisOverride: { typeKey: 'PerformanceRelation', propertyIris: [RICO + 'relationHasTarget', RICO + 'relationCertainty'] },
      hasNameField: false
    })[RICO_NAMESPACE];

    const mainRows = propertySheet.mainPropertyRowsByType['PerformanceRelation'];
    expect(mainRows.map((row: any) => row.predicateIri)).toEqual([RICO + 'relationHasTarget', RICO + 'relationCertainty']);
    expect(mainRows[0].propertyDefinition.rangeIriOrIris).toBe(RICO + 'Agent');
    expect(propertySheet.otherProperties).toEqual([]);
    expect(propertySheet.nameProperty).toBeNull();
  });

  it('leaves the hidden properties out of the rows', () => {
    const entity: any = { iri: 'http://ex.org/session', properties: [
      { predicateIri: RICO + 'thingIsSourceOfRelation', valueKind: 'IRI', values: [{ value: 'http://ex.org/relation' }] }
    ] };

    const propertySheet = buildPropertySheets(entity, [RICO + 'Activity'], ontologyCatalog,
      { hiddenPredicateIris: new Set([RICO + 'thingIsSourceOfRelation']) })[RICO_NAMESPACE];

    expect(propertySheet.otherProperties).toEqual([]);
  });

  it('puts the properties of no defined ontology, bookkeeping dates included, in the unknown-ontologies sheet when asked', () => {
    const DCTERMS = 'http://purl.org/dc/terms/';
    const entity: any = { iri: 'http://ex.org/session', properties: [
      { predicateIri: DCTERMS + 'modified', valueKind: 'LITERAL', values: [{ value: '2026-12-18T10:00:00Z', dataSourceKind: 'INTERNAL' }] },
      { predicateIri: DCTERMS + 'created', valueKind: 'LITERAL', values: [{ value: '2026-12-01T10:00:00Z', dataSourceKind: 'INTERNAL' }] },
      { predicateIri: 'http://example.org/vocabulary#mentions', valueKind: 'IRI', values: [{ value: 'http://ex.org/ada', dataSourceKind: 'EXTERNAL' }] },
      { predicateIri: RICO + 'isOrWasPerformedBy', valueKind: 'IRI', values: [{ value: 'http://ex.org/ada' }] }
    ] };

    const propertySheets = buildPropertySheets(entity, [RICO + 'Activity'], ontologyCatalog, { hasUnknownOntologiesSheet: true });

    expect(propertySheets[UNKNOWN_ONTOLOGIES_TAB_KEY].otherProperties.map((row: any) => unknownOntologyPropertyLabelOf(row.predicateIri)))
      .toEqual(['dcterms:created', 'dcterms:modified', 'mentions']);
    expect(buildPropertySheets(entity, [RICO + 'Activity'], ontologyCatalog)[UNKNOWN_ONTOLOGIES_TAB_KEY]).toBeUndefined();
  });
});
