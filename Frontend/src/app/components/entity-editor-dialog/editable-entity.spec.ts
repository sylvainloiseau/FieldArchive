import { EditableEntity, isPendingLinkValue, turnLiteralValueIntoPendingLink, turnPendingLinkIntoLiteralValue } from './editable-entity';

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

  const DC_CREATOR = 'http://purl.org/dc/elements/1.1/creator';

  it('sends each value of a property with its own kind', () => {
    const editableEntity = new EditableEntity({ iri: 'http://ex.org/record', properties: [
      { predicateIri: DC_CREATOR, valueKind: 'IRI', values: [
        { valueKind: 'IRI', value: 'http://ex.org/jean', linkedEntityName: 'Jean Dupont', dataSourceKind: 'INTERNAL' },
        { valueKind: 'LITERAL', value: 'Anonymous', datatype: null, languageTag: null, dataSourceKind: 'INTERNAL' },
        { valueKind: 'LITERAL', value: ' ', dataSourceKind: 'INTERNAL' }
      ] }
    ] });

    const request = editableEntity.replaceInternalPartRequest([]);

    expect(request.properties[0].values.map(value => `${value.valueKind} ${value.value}`)).toEqual(['IRI http://ex.org/jean', 'LITERAL Anonymous']);
  });

  it('switches a literal being edited to a pending link and back, keeping its text', () => {
    const literalValue: any = { valueKind: 'LITERAL', value: 'Jean', datatype: null, languageTag: 'fr', isBeingEdited: true, dataSourceKind: 'INTERNAL' };

    turnLiteralValueIntoPendingLink(literalValue);
    expect(isPendingLinkValue(literalValue)).toBeTrue();
    expect(literalValue.isBeingEdited).toBeFalse();

    turnPendingLinkIntoLiteralValue(literalValue);
    expect(isPendingLinkValue(literalValue)).toBeFalse();
    expect(literalValue.valueKind).toBe('LITERAL');
    expect(literalValue.value).toBe('Jean');
    expect(literalValue.languageTag).toBe('fr');
    expect(literalValue.isBeingEdited).toBeTrue();
  });

  it('saves a pending link value as the literal it was, and a new one not at all', () => {
    const existingLiteral: any = { valueKind: 'LITERAL', value: 'Anonymous edited', isBeingEdited: true, dataSourceKind: 'INTERNAL',
      savedLiteral: { value: 'Anonymous', datatype: null, languageTag: null } };
    const newLiteral: any = { valueKind: 'LITERAL', value: 'typed', isBeingEdited: true, dataSourceKind: 'INTERNAL' };
    const editableEntity = new EditableEntity({ iri: 'http://ex.org/record', properties: [
      { predicateIri: DC_CREATOR, valueKind: 'LITERAL', values: [existingLiteral, newLiteral] }
    ] });
    turnLiteralValueIntoPendingLink(existingLiteral);
    turnLiteralValueIntoPendingLink(newLiteral);

    const request = editableEntity.replaceInternalPartRequest([]);

    expect(request.properties[0].values.map(value => `${value.valueKind} ${value.value}`)).toEqual(['LITERAL Anonymous']);
  });

  it('links the entity chosen for a pending link value, unless the property already links it', () => {
    const pendingLinkValue: any = { valueKind: 'LITERAL', value: '', isBeingEdited: true, dataSourceKind: 'INTERNAL' };
    const secondPendingLinkValue: any = { valueKind: 'LITERAL', value: '', isBeingEdited: true, dataSourceKind: 'INTERNAL' };
    const creatorProperty: any = { predicateIri: DC_CREATOR, valueKind: 'LITERAL', values: [pendingLinkValue, secondPendingLinkValue] };
    const editableEntity = new EditableEntity({ iri: 'http://ex.org/record', properties: [creatorProperty] });
    turnLiteralValueIntoPendingLink(pendingLinkValue);
    turnLiteralValueIntoPendingLink(secondPendingLinkValue);

    editableEntity.linkPendingLinkValue(creatorProperty, pendingLinkValue, 'http://ex.org/jean', 'Jean Dupont');
    editableEntity.linkPendingLinkValue(creatorProperty, secondPendingLinkValue, 'http://ex.org/jean', 'Jean Dupont');

    expect(creatorProperty.values.length).toBe(1);
    expect(creatorProperty.values[0]).toEqual(jasmine.objectContaining({ valueKind: 'IRI', value: 'http://ex.org/jean', linkedEntityName: 'Jean Dupont', isChoosingLink: false }));
  });
});
