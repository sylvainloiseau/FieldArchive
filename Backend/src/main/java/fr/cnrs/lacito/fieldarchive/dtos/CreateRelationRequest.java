package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * Body of {@code POST /entities/relations}: a relation entity to create in the internal data source.
 *
 * @param sourceIri     DIRECTED relation classes: the source
 * @param targetIri     DIRECTED relation classes: the target
 * @param connectedIris CONNECTING relation classes: the connected entities (at least two)
 */
public record CreateRelationRequest(String relationClassIri, String sourceIri, String targetIri, List<String> connectedIris) {}
