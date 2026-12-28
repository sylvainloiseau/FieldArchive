// The request that a candidate gives: what is missing below the entity is created, with the names of the proposal.
import { AssociationProposal, DescriptionCandidate, EntityChoice, FileAssociationRequest } from '../../models/file-association.model';
import { FolderItem, FolderRole } from '../../models/folder-item.model';

export function existingEntityChoice(iri: string): EntityChoice {
  return { existingIri: iri, newEntity: null };
}

/** The candidate is the Record of the recording that the file transcribes: the file gets a Record of its own. */
export function isRecordOfTranscribedRecording(candidate: DescriptionCandidate): boolean {
  return candidate.entity.level === 'RECORD_RESOURCE'
    && candidate.reasons.some(reason => ['NAMED_IN_FILE', 'TRANSCRIPTION_OF_SAME_BASE_NAME', 'ONLY_RECORDING_OF_FOLDER'].includes(reason.reason));
}

/** What a folder becomes with this candidate; null for a file. */
export function folderRoleWithCandidate(item: FolderItem, candidate: DescriptionCandidate, likelyFolderRole: FolderRole | null): FolderRole | null {
  if (item.itemKind === 'FILE') return null;
  return candidate.entity.level === 'INSTANTIATION' ? 'INSTANTIATION' : likelyFolderRole ?? 'RECORD_RESOURCE';
}

/** @param proposal the proposal of the item, with the folder role of `folderRoleWithCandidate` */
export function requestOfCandidate(proposal: AssociationProposal, candidate: DescriptionCandidate): FileAssociationRequest {
  const proposedRequest = proposal.request;
  const chosenEntity = existingEntityChoice(candidate.entity.iri!);
  const requestWithoutChain: FileAssociationRequest = {
    ...proposedRequest, instantiation: null, recordResource: null, includedInRecordSetIri: null, event: null, eventLinkPropertyIri: null,
    isTranscription: false, transcribedRecordResourceIri: null, transcribedRecording: null
  };
  switch (candidate.entity.level) {
    case 'INSTANTIATION':
      return { ...requestWithoutChain, instantiation: chosenEntity };
    case 'RECORD_RESOURCE':
      if (isRecordOfTranscribedRecording(candidate)) {
        return { ...proposedRequest, isTranscription: true, transcribedRecordResourceIri: candidate.entity.iri, transcribedRecording: null };
      }
      return { ...requestWithoutChain, instantiation: proposedRequest.instantiation, recordResource: chosenEntity };
    case 'EVENT':
      return { ...proposedRequest, event: chosenEntity, eventLinkPropertyIri: null };
  }
}

/** The button of a candidate says what is created below it. */
export function actionLabelOfCandidate(candidate: DescriptionCandidate, folderRole: FolderRole | null): string {
  const isFolderDescribedAsRecordResource = folderRole === 'RECORD_RESOURCE';
  switch (candidate.entity.level) {
    case 'INSTANTIATION':
      return folderRole === null ? 'Add to this instantiation' : 'Associate with all its files';
    case 'RECORD_RESOURCE':
      if (isRecordOfTranscribedRecording(candidate)) return 'Create its transcription record';
      return isFolderDescribedAsRecordResource ? 'Associate' : 'Create its instantiation';
    case 'EVENT':
      return isFolderDescribedAsRecordResource ? 'Create record set' : 'Create record + instantiation';
  }
}
