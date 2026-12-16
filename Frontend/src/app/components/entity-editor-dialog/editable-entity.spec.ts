import { EditableEntity } from './editable-entity';

describe('EditableEntity', () => {
  const RICO = 'https://www.ica.org/standards/RiC/ontology#';

  it('sends one entry per predicate, without empty literals nor external values', () => {
    const editableEntity = new EditableEntity({
      iri: 'http://ex.org/a',
      properties: [
        { predicateIri: RICO + 'name', valueKind: 'LITERAL', values: [
          { value: 'Ada', dataSourceKind: 'INTERNAL' },
          { value: '  ', dataSourceKind: 'INTERNAL' },
          { value: 'Imported', dataSourceKind: 'EXTERNAL' }
        ] },
        { predicateIri: RICO + 'name', valueKind: 'LITERAL', values: [{ value: 'Ada Lovelace', dataSourceKind: 'INTERNAL' }] }
      ]
    });

    const request = editableEntity.replaceInternalPartRequest([RICO + 'Person']);

    expect(request.typeIris).toEqual([RICO + 'Person']);
    expect(request.properties.length).toBe(1);
    expect(request.properties[0].values.map(value => value.value)).toEqual(['Ada', 'Ada Lovelace']);
  });

  it('adopts a main property placeholder when it gets a linked entity', () => {
    const editableEntity = new EditableEntity({ iri: 'http://ex.org/session', properties: [] });
    const placeholder = { predicateIri: RICO + 'isOrWasPerformedBy', valueKind: 'IRI', values: [] };

    editableEntity.addLinkedEntityValue(placeholder, 'http://ex.org/ada', 'Ada', 'alpha_internal');
    editableEntity.addLinkedEntityValue(placeholder, 'http://ex.org/ada', 'Ada', 'alpha_internal');

    expect(editableEntity.entity.properties).toEqual([placeholder]);
    expect(placeholder.values.length).toBe(1);
  });

  it('finds the literal values changed while being edited', () => {
    const changedValue = { value: '2001', isBeingEdited: true, savedLiteral: { value: '2000', datatype: null, languageTag: null }, dataSourceKind: 'INTERNAL' };
    const unchangedValue = { value: 'x', isBeingEdited: true, savedLiteral: { value: 'x', datatype: null, languageTag: null }, dataSourceKind: 'INTERNAL' };
    const editableEntity = new EditableEntity({ iri: 'http://ex.org/a', properties: [
      { predicateIri: RICO + 'date', valueKind: 'LITERAL', values: [changedValue, unchangedValue] }
    ] });

    expect(editableEntity.changedLiteralValuesBeingEdited().map(changed => changed.literalValue)).toEqual([changedValue]);
  });

  it('leaves the hidden relation-valued properties out of what it sends', () => {
    const editableEntity = new EditableEntity({ iri: 'http://ex.org/session', properties: [
      { predicateIri: RICO + 'thingIsSourceOfRelation', valueKind: 'IRI', values: [{ value: 'http://ex.org/relation', dataSourceKind: 'INTERNAL' }] },
      { predicateIri: RICO + 'name', valueKind: 'LITERAL', values: [{ value: 'Session 3', dataSourceKind: 'INTERNAL' }] }
    ] });

    const request = editableEntity.replaceInternalPartRequest([RICO + 'Activity'], new Set([RICO + 'thingIsSourceOfRelation']));

    expect(request.properties.map(property => property.predicateIri)).toEqual([RICO + 'name']);
  });
});
