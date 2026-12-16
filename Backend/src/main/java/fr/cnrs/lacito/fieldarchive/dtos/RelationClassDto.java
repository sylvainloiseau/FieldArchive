package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * A relation class: a subclass of {@code rico:Relation} whose shape is known, read once from RiC-O
 * ({@code RelationClassExtractor}).
 *
 * @param label                        the configured label ({@code mainRelations}), else the English {@code rdfs:label}
 * @param sourceTypeIris               DIRECTED: the types of the source (several for an {@code owl:unionOf}); else empty
 * @param targetTypeIris               DIRECTED: the types of the target; else empty
 * @param connectedTypeIris            CONNECTING: the types of the connected entities; else empty
 * @param equivalentPropertyIri        the direct property equivalent to the relation (source → target, or
 *                                     between connected entities), from its {@code owl:propertyChainAxiom}; null when none
 * @param inverseEquivalentPropertyIri DIRECTED: the direct property from the target to the source; null when none
 * @param rolePropertyIri              the reflexive property of the class's {@code owl:hasSelf} definition; null when none
 */
public record RelationClassDto(
        String iri,
        String localName,
        String label,
        RelationShape shape,
        List<String> sourceTypeIris,
        List<String> targetTypeIris,
        List<String> connectedTypeIris,
        String equivalentPropertyIri,
        String inverseEquivalentPropertyIri,
        String rolePropertyIri
) {
    /** The same relation class under another label. */
    public RelationClassDto withLabel(String newLabel) {
        return new RelationClassDto(iri, localName, newLabel, shape, sourceTypeIris, targetTypeIris, connectedTypeIris,
                equivalentPropertyIri, inverseEquivalentPropertyIri, rolePropertyIri);
    }
}
