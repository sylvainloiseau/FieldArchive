import {
  addablePropertyDefinitionsOf, buildPropertySheets, isTextOrLinkRow, RICO_NAME_PROPERTY_IRI, UNKNOWN_ONTOLOGIES_TAB_KEY, unknownOntologyPropertyLabelOf,
  valueKindOfNewValuesOf
} from './property-sheet';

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

describe('borrowed properties', () => {
  const PREMIS_NAMESPACE = 'http://www.loc.gov/premis/rdf/v3/';
  const INCLUDES_IRI = 'http://id.loc.gov/vocabulary/preservation/relationshipSubType/inc';
  const includesDefinition: any = {
    iri: INCLUDES_IRI, localName: 'inc', label: 'includes', inverseLabel: 'is included in', isReadOnly: true, kind: 'OBJECT_PROPERTY',
    domainIri: PREMIS_NAMESPACE + 'Representation', domainLocalName: 'Representation', rangeTypes: [{ iri: PREMIS_NAMESPACE + 'File', localName: 'File' }]
  };
  const ontologyCatalog: any = {
    [PREMIS_NAMESPACE]: { name: 'premis', borrowedPropertyIris: [INCLUDES_IRI], propertyDefinitions: [includesDefinition], superclassIrisByClassIri: {} }
  };
  const entityIncludingAFile = () => ({ iri: 'http://ex.org/inst', properties: [
    { predicateIri: INCLUDES_IRI, valueKind: 'IRI', valueCount: 48, values: [{ valueKind: 'IRI', value: 'http://ex.org/file1', dataSourceKind: 'INTERNAL' }] }
  ] });

  it('are shown in the tab of the ontology that borrows them, read-only on an entity of their domain', () => {
    const sheets = buildPropertySheets(entityIncludingAFile(), [PREMIS_NAMESPACE + 'Representation'], ontologyCatalog, { hasUnknownOntologiesSheet: true });
    const includesRow = sheets[PREMIS_NAMESPACE].otherProperties[0];

    expect(Object.keys(sheets)).toEqual([PREMIS_NAMESPACE]);
    expect(includesRow.isReadOnlyRow).toBeTrue();
    expect(includesRow.predicateLabel).toBe('includes');
    expect(buildPropertySheets(entityIncludingAFile(), [], ontologyCatalog)[PREMIS_NAMESPACE].otherProperties[0].isReadOnlyRow).toBeFalse();
  });

  it('are shown on the entities of their domains only when the configuration says so (rdf:value), else as an unknown ontology', () => {
    const RDF_VALUE_IRI = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#value';
    const valueDefinitionFor = (domainLocalName: string) => ({
      iri: RDF_VALUE_IRI, localName: 'value', label: 'value', isReadOnly: true, isShownForDomainsOnly: true, kind: 'DATA_PROPERTY',
      domainIri: PREMIS_NAMESPACE + domainLocalName, domainLocalName, rangeTypes: null
    });
    const catalogWithValue: any = { [PREMIS_NAMESPACE]: {
      name: 'premis', borrowedPropertyIris: [INCLUDES_IRI, RDF_VALUE_IRI], superclassIrisByClassIri: {},
      propertyDefinitions: [includesDefinition, valueDefinitionFor('StorageLocation'), valueDefinitionFor('Fixity')]
    } };
    const sheetsOfEntityWithValue = (typeIris: string[]) => buildPropertySheets({ iri: 'http://ex.org/entity', properties: [
      { predicateIri: RDF_VALUE_IRI, valueKind: 'LITERAL', values: [{ value: 'Sessions/S3', dataSourceKind: 'INTERNAL' }] }
    ] }, typeIris, catalogWithValue, { hasUnknownOntologiesSheet: true });

    for (const domainLocalName of ['StorageLocation', 'Fixity']) {
      const sheets = sheetsOfEntityWithValue([PREMIS_NAMESPACE + domainLocalName]);
      expect(sheets[PREMIS_NAMESPACE].otherProperties.map((row: any) => [row.predicateIri, row.isReadOnlyRow])).toEqual([[RDF_VALUE_IRI, true]]);
      expect(sheets[UNKNOWN_ONTOLOGIES_TAB_KEY]).toBeUndefined();
    }
    for (const typeIris of [[], ['http://ex.org/Measurement'], [PREMIS_NAMESPACE + 'File']]) {
      const sheets = sheetsOfEntityWithValue(typeIris);
      expect(sheets[PREMIS_NAMESPACE].otherProperties).toEqual([]);
      expect(sheets[UNKNOWN_ONTOLOGIES_TAB_KEY].otherProperties.map((row: any) => [row.predicateIri, row.isReadOnlyRow])).toEqual([[RDF_VALUE_IRI, false]]);
    }
  });

  it('are never offered by "+ Add property" when they are read-only', () => {
    expect(addablePropertyDefinitionsOf(ontologyCatalog[PREMIS_NAMESPACE], new Set([PREMIS_NAMESPACE + 'Representation']), new Set(), new Set())).toEqual([]);
  });
});

describe('text or link properties and properties applicable to any type', () => {
  const DC_NAMESPACE = 'http://purl.org/dc/elements/1.1/';
  const FOAF_NAMESPACE = 'http://xmlns.com/foaf/0.1/';

  function definitionWithoutDomain(iri: string, kind: string) {
    return {
      iri, localName: iri.substring(iri.lastIndexOf('/') + 1), label: null, kind, domainIri: null, domainLocalName: null,
      rangeTypes: [], datatypeCategory: 'LITERAL', datatypeIri: null, language: null, cardinality: null, isSymmetric: false
    };
  }

  const ontologyCatalog: any = {
    [DC_NAMESPACE]: {
      name: 'dc', arePropertiesApplicableToAnyType: true,
      propertyDefinitions: [definitionWithoutDomain(DC_NAMESPACE + 'creator', 'TEXT_OR_LINK_PROPERTY'), definitionWithoutDomain(DC_NAMESPACE + 'title', 'TEXT_OR_LINK_PROPERTY')]
    },
    [FOAF_NAMESPACE]: {
      name: 'foaf', arePropertiesApplicableToAnyType: false,
      propertyDefinitions: [definitionWithoutDomain(FOAF_NAMESPACE + 'membershipClass', 'TEXT_OR_LINK_PROPERTY')]
    }
  };

  it('offers the properties without domain only in an ontology whose properties apply to any type', () => {
    const noType = new Set<string>();

    expect(addablePropertyDefinitionsOf(ontologyCatalog[DC_NAMESPACE], noType, new Set([DC_NAMESPACE + 'title']), new Set())
      .map(propertyDefinition => propertyDefinition.iri)).toEqual([DC_NAMESPACE + 'creator']);
    expect(addablePropertyDefinitionsOf(ontologyCatalog[FOAF_NAMESPACE], noType, new Set(), new Set())).toEqual([]);
  });

  it('gives a text or link row literal new values, whatever the kind of its first value', () => {
    const entity: any = { iri: 'http://ex.org/record', properties: [
      { predicateIri: DC_NAMESPACE + 'creator', valueKind: 'IRI', values: [{ valueKind: 'IRI', value: 'http://ex.org/jean', dataSourceKind: 'INTERNAL' }] }
    ] };

    const creatorRow = buildPropertySheets(entity, [], ontologyCatalog)[DC_NAMESPACE].otherProperties[0];

    expect(isTextOrLinkRow(creatorRow)).toBeTrue();
    expect(valueKindOfNewValuesOf(creatorRow)).toBe('LITERAL');
    expect(valueKindOfNewValuesOf({ predicateIri: 'http://example.org/p', valueKind: 'IRI', values: [] })).toBe('IRI');
  });
});
