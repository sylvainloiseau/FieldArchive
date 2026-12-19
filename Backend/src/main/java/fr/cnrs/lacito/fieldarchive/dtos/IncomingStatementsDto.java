package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * Answer of {@code GET /entities/by-iri/incoming-statements}: the incoming statements of one entity (the triples of
 * the data sources whose object it is), grouped by predicate.
 *
 * @param entityIri          the entity they point to
 * @param incomingProperties one entry per predicate
 */
public record IncomingStatementsDto(String entityIri, List<IncomingPropertyDto> incomingProperties) {}
