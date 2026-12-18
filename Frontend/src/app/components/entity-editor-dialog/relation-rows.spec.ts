import { buildRelationRows } from './relation-rows';

describe('buildRelationRows', () => {
  const RICO_NAMESPACE = 'https://www.ica.org/standards/RiC/ontology';
  const RICO = RICO_NAMESPACE + '#';

  const performanceRelation = {
    iri: RICO + 'PerformanceRelation', localName: 'PerformanceRelation', label: 'Performance Relation', shape: 'DIRECTED',
    sourceTypeIris: [RICO + 'Activity'], targetTypeIris: [RICO + 'Agent'], connectedTypeIris: [],
    equivalentPropertyIri: RICO + 'isOrWasPerformedBy', inverseEquivalentPropertyIri: RICO + 'performsOrPerformed', rolePropertyIri: null
  };
  const creationRelation = { ...performanceRelation, iri: RICO + 'CreationRelation', localName: 'CreationRelation', label: 'Creation Relation',
    sourceTypeIris: [RICO + 'Record'], equivalentPropertyIri: RICO + 'hasCreator', inverseEquivalentPropertyIri: RICO + 'isCreatorOf' };
  const ontologyCatalog: any = {
    [RICO_NAMESPACE]: {
      relationClasses: [performanceRelation, creationRelation],
      mainRelationClassIris: [RICO + 'PerformanceRelation'],
      mainPropertiesByRelationClassLocalName: { PerformanceRelation: [RICO + 'relationCertainty'] },
      relationValuedPropertyIris: [],
      superclassIrisByClassIri: {},
      propertyDefinitions: [
        { iri: RICO + 'relationHasTarget', localName: 'relationHasTarget', label: 'relation has target', kind: 'OBJECT_PROPERTY', domainIri: RICO + 'PerformanceRelation', rangeTypes: [{ iri: RICO + 'Agent', localName: 'Agent' }] },
        { iri: RICO + 'relationCertainty', localName: 'relationCertainty', label: 'relation certainty', kind: 'DATA_PROPERTY', domainIri: RICO + 'Relation', rangeTypes: null },
        { iri: RICO + 'isCreatorOf', localName: 'isCreatorOf', label: 'is creator of', kind: 'OBJECT_PROPERTY', domainIri: RICO + 'Agent', rangeTypes: null }
      ]
    }
  };

  function relationEntity(relationClassIri: string, sourceName: string, targetName: string): any {
    return {
      iri: 'http://ex.org/relation/' + sourceName, types: [{ iri: relationClassIri, dataSourceKind: 'INTERNAL' }], dataSourceKind: 'INTERNAL',
      properties: [
        { predicateIri: RICO + 'relationHasSource', valueKind: 'IRI', values: [{ value: 'http://ex.org/' + sourceName, linkedEntityName: sourceName, dataSourceKind: 'INTERNAL' }] },
        { predicateIri: RICO + 'relationHasTarget', valueKind: 'IRI', values: [{ value: 'http://ex.org/' + targetName, linkedEntityName: targetName, dataSourceKind: 'INTERNAL' }] }
      ]
    };
  }

  it('shows a main relation with a new-relation bullet after its direct property, on a page that can be its source', () => {
    const relationRows = buildRelationRows({ iri: 'http://ex.org/session', relations: [] }, new Set([RICO + 'Activity']), ontologyCatalog,
      { [RICO_NAMESPACE]: new Set([RICO + 'isOrWasPerformedBy']) }, new Set(), null)[RICO_NAMESPACE];

    const placedRows = relationRows.mainRelationRowsByEquivalentPropertyIri[RICO + 'isOrWasPerformedBy'];
    expect(placedRows.length).toBe(1);
    expect(placedRows[0].isNewRelationBulletShown).toBeTrue();
    expect(relationRows.unplacedMainRelationRows).toEqual([]);
  });

  it('builds the sub-form of a relation: its target line, then its main properties, its source hidden', () => {
    const displayedEntity = { iri: 'http://ex.org/Session', relations: [{ sideOfEntity: 'SOURCE', relationClassIri: RICO + 'PerformanceRelation', relationEntity: relationEntity(RICO + 'PerformanceRelation', 'Session', 'Abigael') }] };
    const relationRows = buildRelationRows(displayedEntity, new Set([RICO + 'Activity']), ontologyCatalog, {}, new Set(), null)[RICO_NAMESPACE];

    const relationRow = relationRows.unplacedMainRelationRows[0];
    expect(relationRow.isNewRelationBulletShown).toBeFalse();
    const relationBullet = relationRow.bullets[0];
    expect(relationBullet.subFormRows.map((row: any) => row.predicateIri)).toEqual([RICO + 'relationHasTarget', RICO + 'relationCertainty']);
    expect(relationBullet.subFormRows[0].propertyDefinition.label).toBe('target');
    expect(relationBullet.displayName).toBe('Session → Abigael');
  });

  it('puts the relations of which the entity is the target in read-only rows of the incoming statements section, named after the inverse property', () => {
    const displayedEntity = { iri: 'http://ex.org/Abigael', relations: [{ sideOfEntity: 'TARGET', relationClassIri: RICO + 'CreationRelation', relationEntity: relationEntity(RICO + 'CreationRelation', 'Record12', 'Abigael') }] };
    const relationRows = buildRelationRows(displayedEntity, new Set([RICO + 'Person']), ontologyCatalog, {}, new Set(), null)[RICO_NAMESPACE];

    expect(relationRows.otherRelationRows).toEqual([]);
    expect(relationRows.targetRelationRows.length).toBe(1);
    expect(relationRows.targetRelationRows[0].isReadOnly).toBeTrue();
    expect(relationRows.targetRelationRows[0].label).toBe('is creator of');
    expect(relationRows.targetRelationRows[0].bullets[0].sources).toEqual([{ iri: 'http://ex.org/Record12', name: 'Record12' }]);
  });
});
