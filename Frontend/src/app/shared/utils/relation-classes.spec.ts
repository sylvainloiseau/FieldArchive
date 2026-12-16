import { RelationClass } from '../../models/ontology-catalog.model';
import {
  relationClassOfDirectProperty, relationClassOfEntityTypes, relationClassesOfferedForTypes, relationDisplayNameOf, relationRowLabelOf
} from './relation-classes';

describe('relation-classes', () => {
  const RICO_NAMESPACE = 'https://www.ica.org/standards/RiC/ontology';
  const RICO = RICO_NAMESPACE + '#';

  function relationClass(localName: string, shape: 'DIRECTED' | 'CONNECTING', sideTypes: string[], equivalent: string, inverse: string | null): RelationClass {
    return {
      iri: RICO + localName, localName, label: localName.replace('Relation', ' Relation'), shape,
      sourceTypeIris: shape === 'DIRECTED' ? sideTypes.map(type => RICO + type) : [],
      targetTypeIris: shape === 'DIRECTED' ? [RICO + 'Agent'] : [],
      connectedTypeIris: shape === 'CONNECTING' ? sideTypes.map(type => RICO + type) : [],
      equivalentPropertyIri: RICO + equivalent, inverseEquivalentPropertyIri: inverse ? RICO + inverse : null, rolePropertyIri: null
    };
  }

  const performanceRelation = relationClass('PerformanceRelation', 'DIRECTED', ['Activity'], 'isOrWasPerformedBy', 'performsOrPerformed');
  const eventRelation = relationClass('EventRelation', 'DIRECTED', ['Event'], 'isEventAssociatedWith', 'isAssociatedWithEvent');
  const wholePartRelation = relationClass('WholePartRelation', 'DIRECTED', ['Thing'], 'hasOrHadPart', 'isOrWasPartOf');
  const siblingRelation = relationClass('SiblingRelation', 'CONNECTING', ['Person'], 'hasSibling', null);
  const ontologyCatalog: any = {
    [RICO_NAMESPACE]: {
      relationClasses: [performanceRelation, eventRelation, wholePartRelation, siblingRelation],
      superclassIrisByClassIri: { [RICO + 'PerformanceRelation']: [RICO + 'EventRelation'] },
      propertyDefinitions: [{ iri: RICO + 'performsOrPerformed', label: 'performs or performed' }]
    }
  };

  it('finds the relation class and the direction of a direct property', () => {
    expect(relationClassOfDirectProperty(RICO + 'isOrWasPerformedBy', ontologyCatalog)?.direction).toBe('FORWARD');
    expect(relationClassOfDirectProperty(RICO + 'performsOrPerformed', ontologyCatalog)?.direction).toBe('INVERSE');
    expect(relationClassOfDirectProperty(RICO + 'hasSibling', ontologyCatalog)?.direction).toBe('CONNECTING');
    expect(relationClassOfDirectProperty(RICO + 'name', ontologyCatalog)).toBeNull();
  });

  it('takes the most specific relation class among the types', () => {
    expect(relationClassOfEntityTypes([RICO + 'EventRelation', RICO + 'PerformanceRelation'], ontologyCatalog)?.localName).toBe('PerformanceRelation');
    expect(relationClassOfEntityTypes([RICO + 'Person'], ontologyCatalog)).toBeNull();
  });

  it('offers the relation classes of the source types, those of any thing last', () => {
    const activityTypes = new Set([RICO + 'Activity', RICO + 'Event', RICO + 'Thing']);
    expect(relationClassesOfferedForTypes(activityTypes, ontologyCatalog[RICO_NAMESPACE].relationClasses).map(offered => offered.localName))
      .toEqual(['EventRelation', 'PerformanceRelation', 'WholePartRelation']);
    expect(relationClassesOfferedForTypes(new Set([RICO + 'Person', RICO + 'Thing']), ontologyCatalog[RICO_NAMESPACE].relationClasses).map(offered => offered.localName))
      .toEqual(['SiblingRelation', 'WholePartRelation']);
  });

  it('names a row after the inverse property on the target side', () => {
    expect(relationRowLabelOf(performanceRelation, 'SOURCE', ontologyCatalog)).toBe('Performance Relation');
    expect(relationRowLabelOf(performanceRelation, 'TARGET', ontologyCatalog)).toBe('performs or performed');
    expect(relationRowLabelOf(eventRelation, 'TARGET', ontologyCatalog)).toBe('Event Relation (as target)');
  });

  it('names a relation entity after the entities it links', () => {
    const linked = (predicate: string, ...names: string[]) => ({ predicateIri: RICO + predicate, values: names.map(name => ({ value: 'http://ex.org/' + name, linkedEntityName: name })) });
    expect(relationDisplayNameOf({ properties: [linked('relationHasSource', 'Session 3'), linked('relationHasTarget', 'Abigael')] })).toBe('Session 3 → Abigael');
    expect(relationDisplayNameOf({ properties: [linked('relationConnects', 'Cleo', 'Hugo')] })).toBe('Cleo — Hugo');
    expect(relationDisplayNameOf({ properties: [] })).toBeNull();
  });
});
