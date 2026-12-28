import { AssociationProposal, DescriptionCandidate, FileAssociationRequest } from '../../../models/file-association.model';
import { DescribedEntity } from '../../../models/folder-item.model';
import { requestOfCandidate } from '../candidate-request';
import { choicesOfProposal, eventLinkPropertiesOf, isEventAsked, missingChoiceOf, requestOfChoices, resetEventLinkWhenNotApplicable, sentenceOfRequest } from './describe-item-choices';

const RICO = 'https://www.ica.org/standards/RiC/ontology#';
const entity = (iri: string, name: string, level: DescribedEntity['level'], typeName: string): DescribedEntity =>
  ({ iri, name, level, typeIri: RICO + typeName, date: null, dataSourceKind: 'INTERNAL', dataSourceShortName: 'p_internal' });

const recordSet = entity('urn:set', 'Session 3', 'RECORD_RESOURCE', 'RecordSet');
const record = entity('urn:record', 'Record S3', 'RECORD_RESOURCE', 'Record');
const instantiation = entity('urn:instantiation', 'S3.mp4', 'INSTANTIATION', 'Instantiation');
const activity = entity('urn:activity', 'Session 3', 'EVENT', 'Activity');

const candidateOf = (candidateEntity: DescribedEntity, candidateChanges: Partial<DescriptionCandidate> = {}): DescriptionCandidate =>
  ({ entity: candidateEntity, recordResources: [], events: [], reasons: [], score: 1, fileCount: 0, ...candidateChanges });

const requestOfRecording: FileAssociationRequest = {
  definedFolderIri: 'urn:folder', relativePaths: ['S3/S3.wav'], folderRole: null, excludedRelativePaths: [],
  instantiation: { existingIri: null, newEntity: { typeIri: null, name: 'S3.wav', date: null, activityTypeIri: null } },
  recordResource: { existingIri: null, newEntity: { typeIri: RICO + 'Record', name: 'Record S3', date: null, activityTypeIri: null } },
  includedInRecordSetIri: 'urn:set',
  event: { existingIri: null, newEntity: { typeIri: RICO + 'Activity', name: 'Activity S3', date: '2026-03-12', activityTypeIri: null } },
  eventLinkPropertyIri: null, areAlreadyIncludedFilesMoved: false, isTranscription: false, transcribedRecordResourceIri: null, transcribedRecording: null
};

const proposalOf = (request: FileAssociationRequest, referencedEntities: DescribedEntity[] = [recordSet]): AssociationProposal => ({
  request, referencedEntities, estimatedDates: [{ date: '2026-03-12', origin: 'FILE_NAME' }], isDateDoubtful: false, isOneInstantiationLikely: false, filesOfFolder: [], transcribedRecordingName: null
});

describe('choices of the describe dialog', () => {
  it('sends the proposal back when nothing is changed', () => {
    const choices = choicesOfProposal(proposalOf(requestOfRecording));
    expect(missingChoiceOf(choices)).toBeNull();
    expect(requestOfChoices(requestOfRecording, choices)).toEqual(requestOfRecording);
    expect(sentenceOfRequest(requestOfRecording, choices)).toBe('Creates 1 Instantiation, 1 Record and 1 Activity, linked to the Record set "Session 3".');
  });

  it('sends only the file with an existing instantiation', () => {
    const choices = choicesOfProposal(proposalOf(requestOfRecording));
    choices.instantiationChoice = 'EXISTING';
    expect(missingChoiceOf(choices)).toBe('Choose an instantiation.');
    choices.existingInstantiation = candidateOf(instantiation, { recordResources: [record] });
    const request = requestOfChoices(requestOfRecording, choices);
    expect(request.instantiation).toEqual({ existingIri: 'urn:instantiation', newEntity: null });
    expect([request.recordResource, request.event, request.includedInRecordSetIri]).toEqual([null, null, null]);
    expect(sentenceOfRequest(request, choices)).toBe('Links the file to the Instantiation "S3.mp4".');
  });

  it('does not ask the event of an existing record that has one', () => {
    const choices = choicesOfProposal(proposalOf(requestOfRecording));
    choices.recordResourceChoice = 'EXISTING';
    choices.existingRecordResource = record;
    expect(isEventAsked(choices)).toBeTrue();
    choices.eventsOfExistingRecordResource = [activity];
    expect(isEventAsked(choices)).toBeFalse();
    const request = requestOfChoices(requestOfRecording, choices);
    expect(request.event).toBeNull();
    expect(request.includedInRecordSetIri).toBeNull();
  });

  it('gives the default link first: "documents" for an activity, "results or resulted from" for another event', () => {
    const choices = choicesOfProposal(proposalOf(requestOfRecording));
    const defaultLinkLabel = () => eventLinkPropertiesOf(choices)[0].label;
    expect(defaultLinkLabel()).toBe('documents');
    choices.eventChoice = 'EXISTING'; // none chosen yet
    expect(defaultLinkLabel()).toBe('documents');
    choices.existingEvent = activity;
    expect(defaultLinkLabel()).toBe('documents');
    choices.existingEvent = entity('urn:event', 'Festival', 'EVENT', 'Event');
    expect(defaultLinkLabel()).toBe('results or resulted from');
    expect(eventLinkPropertiesOf(choices).map(linkProperty => linkProperty.label)).not.toContain('documents');
    choices.eventChoice = 'NEW'; // the event chosen before is kept, not used
    expect(defaultLinkLabel()).toBe('documents');
  });

  it('goes back to the default link when the chosen property does not apply to the event', () => {
    const choices = choicesOfProposal(proposalOf(requestOfRecording));
    choices.eventChoice = 'EXISTING';
    choices.eventLinkPropertyIri = RICO + 'documents';
    choices.existingEvent = activity;
    resetEventLinkWhenNotApplicable(choices);
    expect(choices.eventLinkPropertyIri).toBe(RICO + 'documents');
    choices.existingEvent = entity('urn:event', 'Festival', 'EVENT', 'Event');
    resetEventLinkWhenNotApplicable(choices);
    expect(choices.eventLinkPropertyIri).toBeNull();
    choices.eventLinkPropertyIri = RICO + 'hasOrHadSubject'; // applies to any event
    resetEventLinkWhenNotApplicable(choices);
    expect(choices.eventLinkPropertyIri).toBe(RICO + 'hasOrHadSubject');
  });

  it('has neither instantiation nor file list for a folder described as a RecordResource', () => {
    const requestOfFolder: FileAssociationRequest = { ...requestOfRecording, relativePaths: ['S3'], folderRole: 'RECORD_RESOURCE', instantiation: null };
    const choices = choicesOfProposal(proposalOf(requestOfFolder));
    expect(requestOfChoices(requestOfFolder, choices).instantiation).toBeNull();
    choices.recordResourceChoice = 'NONE';
    expect(missingChoiceOf(choices)).toBe('Choose what the folder is.');
  });

  it('asks the names that are left empty', () => {
    const choices = choicesOfProposal(proposalOf(requestOfRecording));
    choices.eventName = '  ';
    expect(missingChoiceOf(choices)).toBe('Give a name to the activity.');
    choices.eventChoice = 'NONE';
    expect(missingChoiceOf(choices)).toBeNull();
  });
});

describe('request of a candidate', () => {
  const proposal = proposalOf(requestOfRecording);

  it('only links an instantiation', () => {
    const request = requestOfCandidate(proposal, candidateOf(instantiation));
    expect(request.instantiation?.existingIri).toBe('urn:instantiation');
    expect([request.recordResource, request.event]).toEqual([null, null]);
  });

  it('creates the instantiation of a record, and the record of an event', () => {
    const requestOfRecord = requestOfCandidate(proposal, candidateOf(record));
    expect(requestOfRecord.instantiation?.newEntity?.name).toBe('S3.wav');
    expect(requestOfRecord.recordResource?.existingIri).toBe('urn:record');
    expect(requestOfRecord.event).toBeNull();
    const requestOfEvent = requestOfCandidate(proposal, candidateOf(activity));
    expect(requestOfEvent.recordResource?.newEntity?.name).toBe('Record S3');
    expect(requestOfEvent.event?.existingIri).toBe('urn:activity');
  });

  it('gives a transcription a record of its own', () => {
    const request = requestOfCandidate(proposal, candidateOf(record, { reasons: [{ reason: 'NAMED_IN_FILE', detail: 'S3.wav' }] }));
    expect(request.recordResource?.newEntity?.name).toBe('Record S3');
    expect(request.isTranscription).toBeTrue();
    expect(request.transcribedRecordResourceIri).toBe('urn:record');
  });
});
