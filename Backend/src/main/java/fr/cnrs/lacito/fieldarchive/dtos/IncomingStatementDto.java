package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * One incoming statement of an entity: its subject, read like a linked entity, and its data source.
 *
 * @param subjectIri             the subject's IRI; null for a blank node
 * @param subjectDisplayName     the subject's display name; null for a blank node
 * @param subjectTypeIris        the subject's types, in every data source
 * @param dataSourceKind         internal or external
 * @param dataSourceShortName    the data source of the statement (the first one when it is in several of the same kind)
 * @param isAlsoStatedFromEntity the data sources also state it from the entity: {@code <entity> <inverse of the
 *                               predicate> <subject>}, or {@code <entity> <predicate> <subject>} for a symmetric predicate
 */
public record IncomingStatementDto(String subjectIri, String subjectDisplayName, List<String> subjectTypeIris,
                                   DataSourceKind dataSourceKind, String dataSourceShortName, boolean isAlsoStatedFromEntity) {}
