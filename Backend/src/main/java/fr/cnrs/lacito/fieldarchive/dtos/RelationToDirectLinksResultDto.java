package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * Answer of {@code POST /entities/relations/to-direct-links}: what turning a relation into direct links writes
 * and deletes (or would, on a dry run).
 *
 * @param directLinksToWrite the direct links written, those already present left out
 * @param valuesToLose       the relation's values other than its type, its linked entities, its role and its
 *                           bookkeeping dates, deleted with it
 */
public record RelationToDirectLinksResultDto(List<DirectLinkDto> directLinksToWrite, List<LostValueDto> valuesToLose) {}
