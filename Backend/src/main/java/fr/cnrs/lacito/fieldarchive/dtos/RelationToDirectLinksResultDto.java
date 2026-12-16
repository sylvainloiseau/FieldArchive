package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * Answer of {@code POST /entities/relations/to-direct-links}: what turning a relation into direct links writes
 * and deletes (or would, on a dry run).
 *
 * @param directLinks        the direct links the relation turns into, those already present marked (and not written twice)
 * @param valuesToLose       the relation's values other than its type, its linked entities, its role and its
 *                           bookkeeping dates, deleted with it
 */
public record RelationToDirectLinksResultDto(List<DirectLinkDto> directLinks, List<LostValueDto> valuesToLose) {}
