package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.IriNames;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.dtos.DataSourceKind;
import fr.cnrs.lacito.fieldarchive.dtos.IncomingPropertyDto;
import fr.cnrs.lacito.fieldarchive.dtos.IncomingStatementDto;
import fr.cnrs.lacito.fieldarchive.dtos.IncomingStatementsDto;
import fr.cnrs.lacito.fieldarchive.dtos.OntologyPropertyDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.springframework.stereotype.Service;

import java.util.*;

/**
 * The incoming statements of an entity: the triples of the data sources whose object it is ({@code <activity>
 * rico:isOrWasPerformedBy <agent>} for the agent), shown read-only under the property card of the entity editor.
 * Left out, because they are shown elsewhere or are not links between entities (plan:
 * {@code .claude/plans/incoming-statements-section.md}, §3):
 * <ul>
 *   <li>the statements of graphs that are not data sources (same-as, metadata, project property, RiC-O graphs);</li>
 *   <li>self statements ({@code A p A});</li>
 *   <li>{@code rdf:type}, the relation wiring ({@code relationHasSource}… and {@code thingIsSourceOfRelation}…, the
 *       relations being shown as relation rows) and every relation-valued property.</li>
 * </ul>
 */
@Service
public class IncomingStatementService {

    public static final int DEFAULT_STATEMENT_LIMIT = 20;
    public static final int MAXIMUM_STATEMENT_LIMIT = 500;

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();

    /** The predicates never listed as incoming statements, whatever the ontology configuration. */
    static final Set<IRI> PREDICATES_LEFT_OUT = leftOutPredicates();

    private static Set<IRI> leftOutPredicates() {
        Set<IRI> leftOutPredicates = new HashSet<>();
        leftOutPredicates.add(RDF.TYPE);
        leftOutPredicates.addAll(RelationLinks.WIRING_PREDICATES_FROM_RELATION);
        leftOutPredicates.addAll(RelationLinks.WIRING_PREDICATES_FROM_ENTITY);
        return Set.copyOf(leftOutPredicates);
    }

    private final DataSourceService dataSourceService;
    private final OntologyService ontologyService;
    private final RdfEntityService rdfEntityService;

    public IncomingStatementService(DataSourceService dataSourceService, OntologyService ontologyService, RdfEntityService rdfEntityService) {
        this.dataSourceService = dataSourceService;
        this.ontologyService = ontologyService;
        this.rdfEntityService = rdfEntityService;
    }

    /** One incoming statement as read, before its subject is named. */
    private record CollectedIncomingStatement(Resource subject, DataSourceKind dataSourceKind, String dataSourceShortName) {}

    /**
     * The incoming statements of an entity, grouped by predicate, each group paged.
     *
     * @param entityIri    the entity (it must have a statement as subject or as object)
     * @param predicateIri only this predicate, when given (the next page of one group)
     * @param offset       the first statement of each group to answer
     * @param limit        the most statements of each group to answer
     */
    public IncomingStatementsDto getIncomingStatements(String entityIri, String predicateIri, int offset, int limit) {
        if (!ProjectContext.isProjectOpen()) throw new BadRequestException("No project is open.");
        if (entityIri == null || entityIri.isBlank()) throw new BadRequestException("IRI is missing.");
        if (offset < 0) throw new BadRequestException("The offset cannot be negative.");
        if (limit < 1 || limit > MAXIMUM_STATEMENT_LIMIT) throw new BadRequestException("The limit must be between 1 and " + MAXIMUM_STATEMENT_LIMIT + ".");

        IRI entity = VALUE_FACTORY.createIRI(entityIri);
        IRI onlyPredicate = predicateIri == null || predicateIri.isBlank() ? null : VALUE_FACTORY.createIRI(predicateIri);
        Map<IRI, String> dataSourceShortNameByGraph = dataSourceService.dataSourceShortNameByGraph();
        IRI internalGraph = dataSourceService.internalDataSourceGraphIri();
        Resource[] dataSourceGraphs = dataSourceShortNameByGraph.keySet().toArray(new Resource[0]);

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            if (!connection.hasStatement(entity, null, null, false) && !connection.hasStatement(null, null, entity, false)) {
                throw new NotFoundException("Entity not found: " + entityIri);
            }

            // predicate → (subject, data source kind) → the statement, deduplicated as the outgoing values are
            Map<IRI, Map<String, CollectedIncomingStatement>> collectedStatementsByPredicate = new LinkedHashMap<>();
            try (var statements = connection.getStatements(null, onlyPredicate, entity, false)) {
                for (Statement statement : statements) {
                    if (!(statement.getContext() instanceof IRI graph) || !dataSourceShortNameByGraph.containsKey(graph)) continue;
                    if (statement.getSubject().equals(entity) || isLeftOut(statement.getPredicate())) continue;
                    DataSourceKind dataSourceKind = DataSourceKind.fromIsInternal(graph.equals(internalGraph));
                    collectedStatementsByPredicate.computeIfAbsent(statement.getPredicate(), absentPredicate -> new LinkedHashMap<>())
                            .putIfAbsent(statement.getSubject().stringValue() + "|" + dataSourceKind,
                                    new CollectedIncomingStatement(statement.getSubject(), dataSourceKind, dataSourceShortNameByGraph.get(graph)));
                }
            }

            List<IncomingPropertyDto> incomingProperties = new ArrayList<>();
            collectedStatementsByPredicate.forEach((predicate, collectedStatements) ->
                    incomingProperties.add(toIncomingProperty(connection, entity, predicate, collectedStatements.values(), dataSourceGraphs, offset, limit)));
            incomingProperties.sort(Comparator.comparing(IncomingStatementService::labelOf, String.CASE_INSENSITIVE_ORDER));
            return new IncomingStatementsDto(entityIri, incomingProperties);
        }
    }

    private boolean isLeftOut(IRI predicate) {
        return PREDICATES_LEFT_OUT.contains(predicate) || ontologyService.isRelationValuedProperty(predicate.stringValue());
    }

    private IncomingPropertyDto toIncomingProperty(RepositoryConnection connection, IRI entity, IRI predicate,
                                                   Collection<CollectedIncomingStatement> collectedStatements, Resource[] dataSourceGraphs,
                                                   int offset, int limit) {
        String predicateIri = predicate.stringValue();
        String inversePropertyIri = ontologyService.inversePropertyIriOf(predicateIri);
        // the predicate by which the entity would state the same link: its inverse, or itself when symmetric
        IRI predicateFromEntity = inversePropertyIri != null ? VALUE_FACTORY.createIRI(inversePropertyIri)
                : ontologyService.isSymmetricProperty(predicateIri) ? predicate : null;

        List<IncomingStatementDto> incomingStatements = new ArrayList<>();
        for (CollectedIncomingStatement collectedStatement : collectedStatements) {
            Resource subject = collectedStatement.subject();
            boolean isAlsoStatedFromEntity = predicateFromEntity != null && dataSourceGraphs.length > 0
                    && connection.hasStatement(entity, predicateFromEntity, subject, false, dataSourceGraphs);
            incomingStatements.add(new IncomingStatementDto(
                    subject instanceof IRI subjectIri ? subjectIri.stringValue() : null,
                    subject instanceof IRI subjectIri ? rdfEntityService.displayNameOf(connection, subjectIri) : null,
                    typeIrisOf(connection, subject),
                    collectedStatement.dataSourceKind(),
                    collectedStatement.dataSourceShortName(),
                    isAlsoStatedFromEntity));
        }
        incomingStatements.sort(Comparator
                .comparing((IncomingStatementDto incomingStatement) -> incomingStatement.dataSourceKind() != DataSourceKind.INTERNAL)
                .thenComparing(incomingStatement -> Objects.requireNonNullElse(incomingStatement.subjectDisplayName(), ""), String.CASE_INSENSITIVE_ORDER)
                .thenComparing(incomingStatement -> Objects.requireNonNullElse(incomingStatement.subjectIri(), "")));

        int internalStatementCount = (int) incomingStatements.stream().filter(incomingStatement -> incomingStatement.dataSourceKind() == DataSourceKind.INTERNAL).count();
        List<String> externalDataSourceShortNames = collectedStatements.stream()
                .filter(collectedStatement -> collectedStatement.dataSourceKind() == DataSourceKind.EXTERNAL)
                .map(CollectedIncomingStatement::dataSourceShortName).filter(Objects::nonNull).distinct().sorted().toList();
        int fromIndex = Math.min(offset, incomingStatements.size());
        int toIndex = Math.min(fromIndex + limit, incomingStatements.size());
        return new IncomingPropertyDto(predicateIri, ontologyService.getPropertyDefinition(predicateIri), inversePropertyIri,
                incomingStatements.size(), internalStatementCount, externalDataSourceShortNames,
                new ArrayList<>(incomingStatements.subList(fromIndex, toIndex)));
    }

    private static List<String> typeIrisOf(RepositoryConnection connection, Resource subject) {
        List<String> typeIris = new ArrayList<>();
        try (var statements = connection.getStatements(subject, RDF.TYPE, null, false)) {
            for (Statement statement : statements) {
                if (statement.getObject() instanceof IRI typeIri && !typeIris.contains(typeIri.stringValue())) typeIris.add(typeIri.stringValue());
            }
        }
        return typeIris;
    }

    private static String labelOf(IncomingPropertyDto incomingProperty) {
        OntologyPropertyDto propertyDefinition = incomingProperty.propertyDefinition();
        return propertyDefinition != null && propertyDefinition.getLabel() != null ? propertyDefinition.getLabel()
                : IriNames.localNameOf(incomingProperty.predicateIri());
    }
}
