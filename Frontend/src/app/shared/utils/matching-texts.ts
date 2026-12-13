// Texts shown by the data matching pages.
import { ComparatorName, EntityNode, StaleReason } from '../../models/matching.model';

/** One line of explanation per comparator, for the settings page. */
export const HELP_TEXT_BY_COMPARATOR_NAME: Record<ComparatorName, string> = {
  auto: 'Chosen from each value: dates, numbers, linked entities, else text.',
  string: 'Text similarity (accents, case and punctuation ignored).',
  name: 'Like text, but word order is ignored: "Dupont, Jean" = "Jean Dupont".',
  text: 'Shared words, for long descriptions.',
  exact: 'Equal or not (identifiers, e-mails, gender…).',
  date: 'Same day = 100 %, overlapping dates (e.g. a year and a day in it) = 85 %, else 0.',
  number: 'Equal within a tolerance.',
  linkedEntity: 'Same linked entity, or similar names of the linked entities.'
};

export const LABEL_BY_STALE_REASON: Record<StaleReason, string> = {
  neverRun: 'never run',
  dataChanged: 'a source changed since the last run',
  configurationChanged: 'the settings changed since the last run',
  decisionsRevoked: 'links were undone since the last run'
};

/** The display name of an entity node: the name recorded in the link, else its IRI. */
export function displayNameOfEntityNode(entityNode: EntityNode | null | undefined): string {
  if (!entityNode) return '';
  return entityNode.displayName || entityNode.iri;
}
