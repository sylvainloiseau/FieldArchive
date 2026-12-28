// The choices of the "Describe" dialog and the request they give (pure functions).
import { AssociationProposal, DescriptionCandidate, EntityChoice, FileAssociationRequest } from '../../../models/file-association.model';
import { DescribedEntity, FolderRole } from '../../../models/folder-item.model';
import { typeLabelOfEntity } from '../../../shared/utils/file-texts';
import { RICO_NORMALIZED_NAMESPACE, localNameOfIri } from '../../../shared/utils/iri-names';
import { existingEntityChoice } from '../candidate-request';

const RICO = RICO_NORMALIZED_NAMESPACE + '#';
export const RECORD_TYPE_IRI = RICO + 'Record';
export const ACTIVITY_TYPE_IRI = RICO + 'Activity';

export const RECORD_RESOURCE_TYPES = [
  { typeIri: RICO + 'RecordSet', label: 'Record set' },
  { typeIri: RECORD_TYPE_IRI, label: 'Record' },
  { typeIri: RICO + 'RecordPart', label: 'Record part' }
];

export interface EventLinkProperty {
  propertyIri: string;
  label: string;
  isForActivitiesOnly: boolean;
}

/**
 * From a record resource to an event; only an Activity can be documented. The first one that applies to the event is the
 * default link: the backend has the same rule (FileAssociationWriter.writeLinksOfRecordResource).
 */
const EVENT_LINK_PROPERTIES: EventLinkProperty[] = [
  { propertyIri: RICO + 'documents', label: 'documents', isForActivitiesOnly: true },
  { propertyIri: RICO + 'resultsOrResultedFrom', label: 'results or resulted from', isForActivitiesOnly: false },
  { propertyIri: RICO + 'isAssociatedWithEvent', label: 'is associated with event', isForActivitiesOnly: false },
  { propertyIri: RICO + 'hasOrHadMainSubject', label: 'has main subject', isForActivitiesOnly: false },
  { propertyIri: RICO + 'hasOrHadSubject', label: 'has subject', isForActivitiesOnly: false }
];

export type LevelChoice = 'NEW' | 'EXISTING' | 'NONE';

export interface DescribeItemChoices {
  /** null for files. */
  folderRole: FolderRole | null;
  relativePaths: string[];
  excludedRelativePaths: string[];
  instantiationChoice: Exclude<LevelChoice, 'NONE'>;
  instantiationName: string;
  existingInstantiation: DescriptionCandidate | null;
  recordResourceChoice: LevelChoice;
  recordResourceTypeIri: string;
  recordResourceName: string;
  existingRecordResource: DescribedEntity | null;
  /** The events that the existing record resource has already. */
  eventsOfExistingRecordResource: DescribedEntity[];
  containingRecordResource: DescribedEntity | null;
  isIncludedInContainingRecordResource: boolean;
  eventChoice: LevelChoice;
  eventName: string;
  eventDate: string;
  existingEvent: DescribedEntity | null;
  /** null: the default of the type of the event. */
  eventLinkPropertyIri: string | null;
}

/** The dialog opens on what "Create all" would write. */
export function choicesOfProposal(proposal: AssociationProposal): DescribeItemChoices {
  const request = proposal.request;
  const entityOf = (iri: string | null | undefined) => proposal.referencedEntities.find(entity => entity.iri === iri) ?? null;
  const levelChoiceOf = (entityChoice: EntityChoice | null): LevelChoice => !entityChoice ? 'NONE' : entityChoice.existingIri ? 'EXISTING' : 'NEW';
  const existingRecordResource = entityOf(request.recordResource?.existingIri);
  const containingRecordResource = entityOf(request.includedInRecordSetIri);
  return {
    folderRole: request.folderRole,
    relativePaths: [...request.relativePaths],
    excludedRelativePaths: [...request.excludedRelativePaths],
    instantiationChoice: 'NEW',
    instantiationName: request.instantiation?.newEntity?.name ?? '',
    existingInstantiation: null,
    recordResourceChoice: levelChoiceOf(request.recordResource),
    recordResourceTypeIri: request.recordResource?.newEntity?.typeIri ?? RECORD_TYPE_IRI,
    recordResourceName: request.recordResource?.newEntity?.name ?? '',
    existingRecordResource,
    // the proposal gives no event with an existing Record that has one
    eventsOfExistingRecordResource: existingRecordResource && !request.event ? proposal.referencedEntities.filter(entity => entity.level === 'EVENT') : [],
    containingRecordResource,
    isIncludedInContainingRecordResource: containingRecordResource !== null,
    eventChoice: levelChoiceOf(request.event),
    eventName: request.event?.newEntity?.name ?? '',
    eventDate: request.event?.newEntity?.date ?? proposal.estimatedDates[0]?.date ?? '',
    existingEvent: entityOf(request.event?.existingIri),
    eventLinkPropertyIri: request.eventLinkPropertyIri
  };
}

export function isFolderDescribedAsRecordResource(choices: DescribeItemChoices): boolean {
  return choices.folderRole === 'RECORD_RESOURCE';
}

/** The Record and the event of an existing Instantiation are shown, not asked. */
export function isChainOfInstantiationUsed(choices: DescribeItemChoices): boolean {
  return !isFolderDescribedAsRecordResource(choices) && choices.instantiationChoice === 'EXISTING';
}

/** The event is not asked without a record resource, nor when the existing one has an event already. */
export function isEventAsked(choices: DescribeItemChoices): boolean {
  if (isChainOfInstantiationUsed(choices) || choices.recordResourceChoice === 'NONE') return false;
  return choices.recordResourceChoice === 'NEW' || choices.eventsOfExistingRecordResource.length === 0;
}

/** The properties that can link the record to the event of the choices, the default one first; a new event is an Activity. */
export function eventLinkPropertiesOf(choices: DescribeItemChoices): EventLinkProperty[] {
  const typeIriOfExistingEvent = choices.eventChoice === 'EXISTING' ? choices.existingEvent?.typeIri : null;
  const isActivity = !typeIriOfExistingEvent || typeIriOfExistingEvent === ACTIVITY_TYPE_IRI;
  return EVENT_LINK_PROPERTIES.filter(linkProperty => isActivity || !linkProperty.isForActivitiesOnly);
}

/** After another event is chosen: back to the default link when the chosen property does not apply to it ("documents" and an event that is not an Activity). */
export function resetEventLinkWhenNotApplicable(choices: DescribeItemChoices): void {
  if (!eventLinkPropertiesOf(choices).some(linkProperty => linkProperty.propertyIri === choices.eventLinkPropertyIri)) choices.eventLinkPropertyIri = null;
}

/** What is left to choose or to type before the request can be sent; null when nothing. */
export function missingChoiceOf(choices: DescribeItemChoices): string | null {
  if (!isFolderDescribedAsRecordResource(choices)) {
    if (choices.instantiationChoice === 'EXISTING') return choices.existingInstantiation ? null : 'Choose an instantiation.';
    if (!choices.instantiationName.trim()) return 'Give a name to the instantiation.';
  }
  if (choices.recordResourceChoice === 'NONE' && isFolderDescribedAsRecordResource(choices)) return 'Choose what the folder is.';
  if (choices.recordResourceChoice === 'EXISTING' && !choices.existingRecordResource) return 'Choose a record.';
  if (choices.recordResourceChoice === 'NEW' && !choices.recordResourceName.trim()) return 'Give a name to the record.';
  if (isEventAsked(choices)) {
    if (choices.eventChoice === 'EXISTING' && !choices.existingEvent) return 'Choose an event.';
    if (choices.eventChoice === 'NEW' && !choices.eventName.trim()) return 'Give a name to the activity.';
  }
  return null;
}

/** @param proposedRequest the request that the dialog opened on, for what it does not ask (the recording of a transcription) */
export function requestOfChoices(proposedRequest: FileAssociationRequest, choices: DescribeItemChoices): FileAssociationRequest {
  const isChainUsed = isChainOfInstantiationUsed(choices);
  const newEntityChoice = (typeIri: string | null, name: string, date: string | null = null): EntityChoice =>
    ({ existingIri: null, newEntity: { typeIri, name: name.trim(), date: date || null, activityTypeIri: null } });

  const instantiation = isFolderDescribedAsRecordResource(choices) ? null
    : isChainUsed ? existingEntityChoice(choices.existingInstantiation!.entity.iri!) : newEntityChoice(null, choices.instantiationName);
  const recordResource = isChainUsed || choices.recordResourceChoice === 'NONE' ? null
    : choices.recordResourceChoice === 'EXISTING' ? existingEntityChoice(choices.existingRecordResource!.iri!) : newEntityChoice(choices.recordResourceTypeIri, choices.recordResourceName);
  const event = !isEventAsked(choices) || choices.eventChoice === 'NONE' ? null
    : choices.eventChoice === 'EXISTING' ? existingEntityChoice(choices.existingEvent!.iri!) : newEntityChoice(ACTIVITY_TYPE_IRI, choices.eventName, choices.eventDate);
  const isIncluded = !!recordResource?.newEntity && choices.isIncludedInContainingRecordResource && choices.containingRecordResource !== null;
  const isTranscription = proposedRequest.isTranscription && recordResource !== null;
  return {
    definedFolderIri: proposedRequest.definedFolderIri,
    relativePaths: choices.relativePaths,
    folderRole: choices.folderRole,
    excludedRelativePaths: choices.folderRole === 'INSTANTIATION' ? choices.excludedRelativePaths : [],
    instantiation, recordResource,
    includedInRecordSetIri: isIncluded ? choices.containingRecordResource!.iri : null,
    event,
    eventLinkPropertyIri: event ? choices.eventLinkPropertyIri : null,
    areAlreadyIncludedFilesMoved: proposedRequest.areAlreadyIncludedFilesMoved,
    isTranscription,
    transcribedRecordResourceIri: isTranscription ? proposedRequest.transcribedRecordResourceIri : null,
    transcribedRecording: isTranscription ? proposedRequest.transcribedRecording : null
  };
}

/** The last line of the dialog: exactly what will be written. */
export function sentenceOfRequest(request: FileAssociationRequest, choices: DescribeItemChoices): string {
  const createdTexts: string[] = [];
  if (request.instantiation?.newEntity) createdTexts.push('1 Instantiation');
  if (request.recordResource?.newEntity) createdTexts.push(`1 ${typeLabelOfEntity({ typeIri: request.recordResource.newEntity.typeIri ?? RECORD_TYPE_IRI })}`);
  if (request.event?.newEntity) createdTexts.push(`1 ${localNameOfIri(request.event.newEntity.typeIri) || 'Activity'}`);
  const linkedTexts: string[] = [];
  if (request.instantiation?.existingIri) linkedTexts.push(`the Instantiation "${choices.existingInstantiation!.entity.name}"`);
  if (request.recordResource?.existingIri) linkedTexts.push(`the ${typeLabelOfEntity(choices.existingRecordResource!)} "${choices.existingRecordResource!.name}"`);
  if (request.includedInRecordSetIri) linkedTexts.push(`the ${typeLabelOfEntity(choices.containingRecordResource!)} "${choices.containingRecordResource!.name}"`);
  if (request.event?.existingIri) linkedTexts.push(`the ${typeLabelOfEntity(choices.existingEvent!)} "${choices.existingEvent!.name}"`);

  const joined = (texts: string[]) => texts.length < 2 ? texts.join('') : `${texts.slice(0, -1).join(', ')} and ${texts[texts.length - 1]}`;
  const recordingText = request.transcribedRecording ? ` The recording ${request.transcribedRecording.relativePaths[0].split('/').pop()} is described at the same time.` : '';
  if (!createdTexts.length) return `Links ${choices.folderRole ? 'the folder' : choices.relativePaths.length > 1 ? 'the files' : 'the file'} to ${joined(linkedTexts)}.${recordingText}`;
  return `Creates ${joined(createdTexts)}${linkedTexts.length ? `, linked to ${joined(linkedTexts)}` : ''}.${recordingText}`;
}
