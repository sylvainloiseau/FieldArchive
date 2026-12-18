// Helpers over the relation classes of the ontology catalog (RiC-O subclasses of rico:Relation, see
// models/ontology-catalog.model.ts RelationClass) and over relation entities.
import { RelationSide } from '../../models/entity.model';
import { RelationClass } from '../../models/ontology-catalog.model';

const RICO = 'https://www.ica.org/standards/RiC/ontology#';
export const RELATION_HAS_SOURCE_IRI = RICO + 'relationHasSource';
export const RELATION_HAS_TARGET_IRI = RICO + 'relationHasTarget';
export const RELATION_CONNECTS_IRI = RICO + 'relationConnects';
const RICO_THING_IRI = RICO + 'Thing';

/** What a direct property is for the relation classes (see relationClassOfDirectProperty). */
export type DirectLinkDirection = 'FORWARD' | 'INVERSE' | 'CONNECTING';

/** Every relation class of the catalog. */
export function relationClassesOfCatalog(ontologyCatalog: Record<string, any> | null | undefined): RelationClass[] {
  return Object.values<any>(ontologyCatalog ?? {}).flatMap(ontologyCatalogEntry => ontologyCatalogEntry?.relationClasses ?? []);
}

export function relationClassOfIri(relationClassIri: string, ontologyCatalog: Record<string, any>): RelationClass | null {
  return relationClassesOfCatalog(ontologyCatalog).find(relationClass => relationClass.iri === relationClassIri) ?? null;
}

/** The relation class among an entity's types (the first one that is no superclass of another), or null. */
export function relationClassOfEntityTypes(typeIris: string[], ontologyCatalog: Record<string, any>): RelationClass | null {
  const relationClassesOfTypes = typeIris.map(typeIri => relationClassOfIri(typeIri, ontologyCatalog)).filter((relationClass): relationClass is RelationClass => !!relationClass);
  const superclassIrisByClassIri: Record<string, string[]> = Object.assign({}, ...Object.values<any>(ontologyCatalog ?? {}).map(entry => entry?.superclassIrisByClassIri ?? {}));
  const isSuperclassOf = (candidateIri: string, classIri: string): boolean => {
    const classIrisToVisit = [...(superclassIrisByClassIri[classIri] ?? [])];
    const visitedClassIris = new Set<string>();
    while (classIrisToVisit.length) {
      const visitedClassIri = classIrisToVisit.pop()!;
      if (visitedClassIri === candidateIri) return true;
      if (visitedClassIris.has(visitedClassIri)) continue;
      visitedClassIris.add(visitedClassIri);
      classIrisToVisit.push(...(superclassIrisByClassIri[visitedClassIri] ?? []));
    }
    return false;
  };
  return relationClassesOfTypes.find(candidateClass => !relationClassesOfTypes.some(otherClass => otherClass !== candidateClass && isSuperclassOf(candidateClass.iri, otherClass.iri)))
    ?? relationClassesOfTypes[0] ?? null;
}

/**
 * The relation class a direct property is the equivalent (FORWARD, CONNECTING) or inverse equivalent (INVERSE)
 * property of, or null.
 */
export function relationClassOfDirectProperty(propertyIri: string, ontologyCatalog: Record<string, any>): { relationClass: RelationClass; direction: DirectLinkDirection } | null {
  for (const relationClass of relationClassesOfCatalog(ontologyCatalog)) {
    if (relationClass.equivalentPropertyIri === propertyIri) return { relationClass, direction: relationClass.shape === 'DIRECTED' ? 'FORWARD' : 'CONNECTING' };
    if (relationClass.inverseEquivalentPropertyIri === propertyIri) return { relationClass, direction: 'INVERSE' };
  }
  return null;
}

/** The types an entity must have to be on the editable side of a relation class: its source types, or its connected types. */
export function editableSideTypeIrisOf(relationClass: RelationClass): string[] {
  return relationClass.shape === 'DIRECTED' ? relationClass.sourceTypeIris : relationClass.connectedTypeIris;
}

/**
 * The relation classes an entity can be the source (or a connected entity) of: one of their source (or connected)
 * types is among the entity's types and superclasses. Those with a specific source type come first, then those of
 * rico:Thing (offered on every page); each group by label.
 */
export function relationClassesOfferedForTypes(typeIrisWithSuperclasses: ReadonlySet<string>, relationClasses: RelationClass[]): RelationClass[] {
  const offeredRelationClasses = relationClasses.filter(relationClass => editableSideTypeIrisOf(relationClass).some(typeIri => typeIrisWithSuperclasses.has(typeIri)));
  const isForEveryThing = (relationClass: RelationClass) => editableSideTypeIrisOf(relationClass).includes(RICO_THING_IRI);
  return offeredRelationClasses.sort((firstClass, secondClass) =>
    Number(isForEveryThing(firstClass)) - Number(isForEveryThing(secondClass)) || firstClass.label.localeCompare(secondClass.label));
}

/** The properties the relation rows replace (role properties, properties whose range is a relation): never shown nor offered. */
export function relationValuedPropertyIrisOfCatalog(ontologyCatalog: Record<string, any>): Set<string> {
  return new Set(Object.values<any>(ontologyCatalog ?? {}).flatMap(ontologyCatalogEntry => ontologyCatalogEntry?.relationValuedPropertyIris ?? []));
}

/** The label of the property of this IRI in the catalog, or null. */
export function propertyLabelOf(propertyIri: string | null, ontologyCatalog: Record<string, any>): string | null {
  if (!propertyIri) return null;
  for (const ontologyCatalogEntry of Object.values<any>(ontologyCatalog ?? {})) {
    const propertyDefinition = (ontologyCatalogEntry?.propertyDefinitions ?? []).find((definition: any) => definition.iri === propertyIri);
    if (propertyDefinition) return propertyDefinition.label ?? null;
  }
  return null;
}

/**
 * The label of a relation row: the relation class's label on the source (or connected) side; on the target side, the
 * label of its inverse equivalent property ("performs or performed"), else "<label> (as target)".
 */
export function relationRowLabelOf(relationClass: RelationClass, sideOfEntity: RelationSide, ontologyCatalog: Record<string, any>): string {
  if (sideOfEntity !== 'TARGET') return relationClass.label;
  return propertyLabelOf(relationClass.inverseEquivalentPropertyIri, ontologyCatalog) ?? `${relationClass.label} (as target)`;
}

/** The label of a relation class's equivalent direct property ("is or was performed by"), else its local name. */
export function equivalentPropertyLabelOf(relationClass: RelationClass, ontologyCatalog: Record<string, any>): string {
  return propertyLabelOf(relationClass.equivalentPropertyIri, ontologyCatalog) ?? (relationClass.equivalentPropertyIri ?? '').split('#').pop() ?? '';
}

/** The names (else IRIs) of the entities a relation entity links by one wiring property. */
export function linkedEntityNamesOf(relationEntity: any, wiringPropertyIri: string): string[] {
  const wiringProperty = (relationEntity?.properties ?? []).find((entityProperty: any) => entityProperty.predicateIri === wiringPropertyIri);
  return (wiringProperty?.values ?? []).filter((value: any) => !!value?.value).map((value: any) => value.linkedEntityName || value.value);
}

/** The display name of a relation entity: "source → target", or its connected entities joined by " — "; null when it links nothing. */
export function relationDisplayNameOf(relationEntity: any): string | null {
  const sourceNames = linkedEntityNamesOf(relationEntity, RELATION_HAS_SOURCE_IRI);
  const targetNames = linkedEntityNamesOf(relationEntity, RELATION_HAS_TARGET_IRI);
  if (sourceNames.length && targetNames.length) return `${sourceNames.join(', ')} → ${targetNames.join(', ')}`;
  const connectedNames = linkedEntityNamesOf(relationEntity, RELATION_CONNECTS_IRI);
  return connectedNames.length ? connectedNames.join(' — ') : null;
}

/** Whether every type and value of an entity is in the internal data source (a relation that can be deleted or converted). */
export function isEntirelyInternal(entity: any): boolean {
  return (entity?.types ?? []).every((entityType: any) => entityType.dataSourceKind === 'INTERNAL')
    && (entity?.properties ?? []).every((entityProperty: any) => (entityProperty.values ?? []).every((value: any) => value.dataSourceKind === 'INTERNAL'));
}
