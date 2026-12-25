// One entity being edited in the entity editor: the displayed entity, or a relation entity of a relation sub-form.
import { EntityProperty, EntityPropertyValue, ReplaceInternalPartOfEntityRequest, ValueKind } from '../../models/entity.model';
import { RDF_LANG_STRING_IRI, isUntypedDatatypeIri, problemOfLiteralValue } from '../../shared/utils/literal-datatypes';
import { isBlankValue } from './property-sheet';

/** A literal value being edited, and the one that was saved. */
export interface ChangedLiteralValue {
  literalValue: any;
  propertyOfValue: any;
}

/**
 * The value as sent to the backend: a language string has its tag and no datatype; a typed literal is trimmed (XSD
 * ignores the spaces around it); a plain literal has no datatype (never rdfs:Literal).
 */
export function literalPartsToSave(valueKind: string, value: any): { value: string; datatype: string | null; languageTag: string | null } {
  if (valueKind !== 'LITERAL') return { value: value.value, datatype: value.datatype ?? null, languageTag: value.languageTag ?? null };
  if (value.languageTag) return { value: value.value, datatype: null, languageTag: String(value.languageTag).trim() };
  if (isUntypedDatatypeIri(value.datatype) || value.datatype === RDF_LANG_STRING_IRI) return { value: value.value, datatype: null, languageTag: null };
  return { value: String(value.value).trim(), datatype: value.datatype, languageTag: null };
}

/** The kind of one value: its own (set on every value read), else its property's (a value made by older code). */
export function valueKindOfValue(value: any, propertyOfValue: any): ValueKind | null {
  return value?.valueKind ?? propertyOfValue?.valueKind ?? null;
}

/**
 * A value of a text or link property switched from literal to link (the switch button) whose entity is not chosen
 * yet. Saving the entity meanwhile keeps the literal it was (`savedLiteral`), or nothing for a new value.
 */
export function isPendingLinkValue(value: any): boolean {
  return !!value?.isChoosingLink && value?.valueKind === 'IRI' && isBlankValue(value?.value);
}

/** The switch button on a literal being edited: it becomes a pending link value (its text is kept for switching back). */
export function turnLiteralValueIntoPendingLink(literalValue: any): void {
  literalValue.literalBeforeLink = { value: literalValue.value ?? '', datatype: literalValue.datatype ?? null, languageTag: literalValue.languageTag ?? null };
  literalValue.valueKind = 'IRI';
  literalValue.value = null;
  literalValue.datatype = null;
  literalValue.languageTag = null;
  literalValue.linkedEntityName = '';
  literalValue.isBeingEdited = false;
  literalValue.isChoosingLink = true;
}

/** The switch button on a pending link value: back to the literal being edited, with the text it had. */
export function turnPendingLinkIntoLiteralValue(pendingLinkValue: any): void {
  const literalBeforeLink = pendingLinkValue.literalBeforeLink ?? { value: '', datatype: null, languageTag: null };
  pendingLinkValue.valueKind = 'LITERAL';
  pendingLinkValue.value = literalBeforeLink.value;
  pendingLinkValue.datatype = literalBeforeLink.datatype;
  pendingLinkValue.languageTag = literalBeforeLink.languageTag;
  pendingLinkValue.linkedEntityName = null;
  pendingLinkValue.isChoosingLink = false;
  pendingLinkValue.isBeingEdited = true;
  delete pendingLinkValue.literalBeforeLink;
}

/** Why a literal value cannot be saved as it is; null when it can. */
export function literalProblemOf(literalValue: any): string | null {
  return problemOfLiteralValue(literalValue?.value, literalValue?.datatype, literalValue?.languageTag);
}

/**
 * The values of one entity as the editor changes them. Its rows (see property-sheet.ts) are its own property objects,
 * plus placeholders that it adopts when they get a value; `replaceInternalPartRequest` builds what is saved.
 */
export class EditableEntity {

  constructor(public entity: any) {
    if (!this.entity.properties) this.entity.properties = [];
  }

  get iri(): string {
    return this.entity?.iri;
  }

  /** The IRIs of the entity's internal types, as read (the displayed entity's come from its type chips instead). */
  get internalTypeIris(): string[] {
    return (this.entity?.types ?? []).filter((entityType: any) => entityType.dataSourceKind === 'INTERNAL').map((entityType: any) => entityType.iri);
  }

  /** Makes a row part of the entity: a main property placeholder gets saved once it has a value. */
  adoptProperty(property: any): void {
    if (!this.entity.properties.includes(property)) this.entity.properties.push(property);
  }

  /** Adds a link to an entity as a new internal value of an object property (never twice the same). */
  addLinkedEntityValue(objectProperty: any, linkedEntityIri: string, linkedEntityName: string, internalDataSourceShortName: string | null): void {
    const newLinkedEntityValue = {
      valueKind: 'IRI',
      value: linkedEntityIri,
      linkedEntityName: linkedEntityName,
      datatype: null,
      languageTag: null,
      dataSourceKind: 'INTERNAL',
      dataSourceShortName: internalDataSourceShortName
    };
    // The predicate may already be in the entity (then it is the object on screen)
    const existingPropertyOfEntity = this.entity.properties.find((entityProperty: any) => entityProperty.predicateIri === objectProperty.predicateIri);
    if (existingPropertyOfEntity) {
      if (!existingPropertyOfEntity.values.some((value: any) => value.value === newLinkedEntityValue.value)) {
        existingPropertyOfEntity.values.push(newLinkedEntityValue);
      }
    } else {
      // An empty main property row is a placeholder: adopt it, so that the object on screen is the one saved
      objectProperty.values = [...(objectProperty.values ?? []), newLinkedEntityValue];
      this.entity.properties.push(objectProperty);
    }
  }

  /**
   * The entity chosen for a pending link value: the value becomes a link to it (or is dropped when the property
   * already links that entity).
   */
  linkPendingLinkValue(propertyOfValue: any, pendingLinkValue: any, linkedEntityIri: string, linkedEntityName: string): void {
    const isEntityAlreadyLinked = (propertyOfValue.values ?? []).some((value: any) => value !== pendingLinkValue
      && valueKindOfValue(value, propertyOfValue) === 'IRI' && value.value === linkedEntityIri);
    if (isEntityAlreadyLinked) {
      propertyOfValue.values = propertyOfValue.values.filter((value: any) => value !== pendingLinkValue);
      return;
    }
    pendingLinkValue.valueKind = 'IRI';
    pendingLinkValue.value = linkedEntityIri;
    pendingLinkValue.linkedEntityName = linkedEntityName;
    pendingLinkValue.datatype = null;
    pendingLinkValue.languageTag = null;
    pendingLinkValue.isChoosingLink = false;
    pendingLinkValue.isBeingEdited = false;
    delete pendingLinkValue.literalBeforeLink;
    delete pendingLinkValue.savedLiteral;
    this.adoptProperty(propertyOfValue);
  }

  /** Adds an empty literal value in edit mode to a property (adopting a placeholder row). */
  addEmptyLiteralValue(literalProperty: any, datatypeIri: string | null): void {
    literalProperty.values.push({ valueKind: 'LITERAL', languageTag: null, value: '', dataSourceKind: 'INTERNAL', isBeingEdited: true, datatype: datatypeIri });
    this.adoptProperty(literalProperty);
  }

  /** A property chosen in the property selector: a new empty value, in a new property or after its values. */
  addEmptyValueOfChosenProperty(chosenPropertyDefinition: any, literalDatatypeIri: string | null, internalDataSourceShortName: string | null): void {
    const predicateIri = chosenPropertyDefinition.iri;
    // a text or link property starts with a literal (the switch button turns it into a link)
    const propertyKind = chosenPropertyDefinition.kind === 'OBJECT_PROPERTY' ? 'IRI' : 'LITERAL';
    const existingPropertyOfEntity = this.entity.properties.find((entityProperty: any) => entityProperty.predicateIri === predicateIri);
    const newEmptyValue: any = {
      valueKind: propertyKind,
      value: null,
      datatype: propertyKind === 'LITERAL' ? literalDatatypeIri : null,
      languageTag: null,
      linkedEntityName: '',
      dataSourceKind: 'INTERNAL',
      dataSourceShortName: internalDataSourceShortName
    };
    if (existingPropertyOfEntity) {
      existingPropertyOfEntity.values = [...(existingPropertyOfEntity.values ?? []), newEmptyValue];
      return;
    }
    const singleRangeType = chosenPropertyDefinition.rangeTypes?.length === 1 ? chosenPropertyDefinition.rangeTypes[0] : null;
    this.entity.properties.push({
      predicateIri: predicateIri,
      valueKind: propertyKind,
      propertyKind: chosenPropertyDefinition.kind,
      rangeIriOrIris: singleRangeType?.iri ?? '',
      rangeLocalNameOrNames: singleRangeType?.localName ?? '',
      values: [{ ...newEmptyValue, isBeingEdited: true }]
    });
  }

  /** The literal values still in edit mode whose text, datatype or language tag differs from what is saved. */
  changedLiteralValuesBeingEdited(): ChangedLiteralValue[] {
    const changedLiteralValues: ChangedLiteralValue[] = [];
    for (const entityProperty of this.entity.properties) {
      for (const literalValue of (entityProperty?.values ?? [])) {
        if (valueKindOfValue(literalValue, entityProperty) !== 'LITERAL') continue;
        if (!literalValue?.isBeingEdited || literalValue.dataSourceKind === 'EXTERNAL') continue;
        const savedLiteral = literalValue.savedLiteral;
        const isChanged = savedLiteral
          ? savedLiteral.value !== literalValue.value || savedLiteral.datatype !== (literalValue.datatype ?? null)
            || savedLiteral.languageTag !== (literalValue.languageTag ?? null)
          : !isBlankValue(literalValue.value);
        if (isChanged) changedLiteralValues.push({ literalValue, propertyOfValue: entityProperty });
      }
    }
    return changedLiteralValues;
  }

  /**
   * The body of PUT /entities/by-iri: the internal types and, one entry per predicate (the backend replaces a
   * predicate's values entry by entry, so two entries would let the last erase the first), the internal values, each
   * with its own kind (a property may hold literals and IRIs), empty literals left out; a pending link value is saved
   * as the literal it was, if it was one. The predicates of `predicateIrisLeftUnchanged` are not sent: the backend
   * keeps them as they are (the relation-valued properties, never shown, such as rico:thingIsSourceOfRelation).
   */
  replaceInternalPartRequest(internalTypeIris: string[], predicateIrisLeftUnchanged: ReadonlySet<string> = new Set()): ReplaceInternalPartOfEntityRequest {
    const internalValuesByPredicateIri = new Map<string, EntityProperty>();
    for (const entityProperty of this.entity.properties) {
      if (!entityProperty || !entityProperty.predicateIri) continue; // drop anything malformed
      if (predicateIrisLeftUnchanged.has(entityProperty.predicateIri)) continue;
      const internalValuesToSave: EntityPropertyValue[] = [];
      for (const value of (entityProperty.values || [])) {
        if (!value || value.dataSourceKind === 'EXTERNAL') continue;
        const valueAsSaved = isPendingLinkValue(value)
          ? (value.savedLiteral ? { ...value.savedLiteral, valueKind: 'LITERAL' } : null)
          : value;
        if (!valueAsSaved || valueAsSaved.value == null) continue;
        const valueKind = valueKindOfValue(valueAsSaved, entityProperty);
        if (!valueKind) continue;
        if (valueKind === 'LITERAL' && String(valueAsSaved.value).trim() === '') continue;
        internalValuesToSave.push({ valueKind, ...literalPartsToSave(valueKind, valueAsSaved) });
      }
      const alreadyCollectedProperty = internalValuesByPredicateIri.get(entityProperty.predicateIri);
      if (alreadyCollectedProperty) {
        for (const valueToSave of internalValuesToSave) {
          if (!alreadyCollectedProperty.values.some(collectedValue => collectedValue.valueKind === valueToSave.valueKind
            && collectedValue.value === valueToSave.value
            && collectedValue.languageTag === valueToSave.languageTag && collectedValue.datatype === valueToSave.datatype)) {
            alreadyCollectedProperty.values.push(valueToSave);
          }
        }
      } else {
        internalValuesByPredicateIri.set(entityProperty.predicateIri, {
          predicateIri: entityProperty.predicateIri,
          valueKind: entityProperty.valueKind ?? internalValuesToSave[0]?.valueKind ?? 'LITERAL',
          values: internalValuesToSave
        });
      }
    }
    return { typeIris: internalTypeIris, properties: [...internalValuesByPredicateIri.values()] };
  }
}
