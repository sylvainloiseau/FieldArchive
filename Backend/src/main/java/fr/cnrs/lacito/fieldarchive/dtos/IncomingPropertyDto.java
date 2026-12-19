package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * The incoming statements of an entity that have one predicate.
 *
 * @param predicateIri       the predicate
 * @param propertyDefinition its definition in a defined ontology, null outside them
 * @param inversePropertyIri the {@code owl:inverseOf} of the predicate in its ontology, null when none
 * @param statementCount     every incoming statement of this predicate (one per subject and data source kind),
 *                           including those outside the page of {@code statements}
 * @param internalStatementCount       how many of them are in the internal data source
 * @param externalDataSourceShortNames the external data sources holding the others
 * @param statements         the requested page of them: internal ones first, then by subject display name
 */
public record IncomingPropertyDto(String predicateIri, OntologyPropertyDto propertyDefinition, String inversePropertyIri,
                                  int statementCount, int internalStatementCount, List<String> externalDataSourceShortNames,
                                  List<IncomingStatementDto> statements) {}
