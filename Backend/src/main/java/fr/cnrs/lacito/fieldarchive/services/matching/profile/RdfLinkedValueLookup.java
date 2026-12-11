package fr.cnrs.lacito.fieldarchive.services.matching.profile;

import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.services.RdfEntityService;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.DateInterval;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PartialDate;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Resource;
import org.eclipse.rdf4j.model.Statement;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.RepositoryResult;

import java.util.*;

/**
 * {@link LinkedValueLookup} reading the data graphs of the open project, with a cache for the
 * duration of one run. Text: the label predicates, then {@code rico:textualValue} (a
 * {@code rico:Name}, {@code rico:Title}…), then {@code rico:expressedDate}. Date: a
 * {@code rico:Date}'s normalized value, else its expressed date, else its beginning/end dates.
 */
public final class RdfLinkedValueLookup implements LinkedValueLookup {

    private static final ValueFactory VALUE_FACTORY = SimpleValueFactory.getInstance();
    private static final List<IRI> TEXT_PREDICATES;
    static {
        List<IRI> l = new ArrayList<>();
        for (String p : RdfEntityService.NAME_PREDICATES) l.add(VALUE_FACTORY.createIRI(p));
        l.add(VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "textualValue"));
        l.add(VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "expressedDate"));
        TEXT_PREDICATES = List.copyOf(l);
    }
    private static final IRI NORMALIZED_DATE_VALUE = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "normalizedDateValue");
    private static final IRI EXPRESSED_DATE = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "expressedDate");
    private static final IRI HAS_BEGINNING_DATE = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "hasBeginningDate");
    private static final IRI HAS_END_DATE = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "hasEndDate");
    private static final IRI BEGINNING_DATE = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "beginningDate");
    private static final IRI END_DATE = VALUE_FACTORY.createIRI(RdfNamespaces.RICO_NAMESPACE, "endDate");

    private final RepositoryConnection connection;
    private final Resource[] dataGraphs;
    private final Map<String, Optional<String>> textByIri = new HashMap<>();
    private final Map<String, Optional<DateInterval>> dateByIri = new HashMap<>();

    public RdfLinkedValueLookup(RepositoryConnection connection, Collection<IRI> dataGraphs) {
        this.connection = connection;
        this.dataGraphs = dataGraphs.toArray(new Resource[0]);
    }

    @Override
    public Optional<String> textOf(String iri) {
        return textByIri.computeIfAbsent(iri, uncachedIri -> {
            IRI entity = VALUE_FACTORY.createIRI(uncachedIri);
            for (IRI textPredicate : TEXT_PREDICATES) {
                Optional<String> text = firstLiteral(entity, textPredicate);
                if (text.isPresent()) return text;
            }
            return Optional.empty();
        });
    }

    @Override
    public Optional<DateInterval> dateOf(String iri) {
        return dateByIri.computeIfAbsent(iri, uncachedIri -> {
            IRI entity = VALUE_FACTORY.createIRI(uncachedIri);
            Optional<DateInterval> date = firstLiteral(entity, NORMALIZED_DATE_VALUE).flatMap(PartialDate::parse);
            if (date.isEmpty()) date = firstLiteral(entity, EXPRESSED_DATE).flatMap(PartialDate::parse);
            if (date.isPresent()) return date;
            Optional<DateInterval> beginningDate = boundaryDateOf(entity, BEGINNING_DATE, HAS_BEGINNING_DATE);
            Optional<DateInterval> endDate = boundaryDateOf(entity, END_DATE, HAS_END_DATE);
            if (beginningDate.isPresent() && endDate.isPresent() && !beginningDate.get().start().isAfter(endDate.get().end())) {
                return Optional.of(new DateInterval(beginningDate.get().start(), endDate.get().end(), false));
            }
            return beginningDate.or(() -> endDate);
        });
    }

    private Optional<DateInterval> boundaryDateOf(IRI entity, IRI literalDatePredicate, IRI dateEntityPredicate) {
        Optional<DateInterval> date = firstLiteral(entity, literalDatePredicate).flatMap(PartialDate::parse);
        if (date.isPresent()) return date;
        try (RepositoryResult<Statement> statements = connection.getStatements(entity, dateEntityPredicate, null, false, dataGraphs)) {
            for (Statement statement : statements) {
                if (statement.getObject() instanceof IRI dateEntity && !dateEntity.equals(entity)) {
                    Optional<DateInterval> dateOfDateEntity = firstLiteral(dateEntity, NORMALIZED_DATE_VALUE).flatMap(PartialDate::parse);
                    if (dateOfDateEntity.isEmpty()) dateOfDateEntity = firstLiteral(dateEntity, EXPRESSED_DATE).flatMap(PartialDate::parse);
                    if (dateOfDateEntity.isPresent()) return dateOfDateEntity;
                }
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstLiteral(IRI entity, IRI predicate) {
        try (RepositoryResult<Statement> statements = connection.getStatements(entity, predicate, null, false, dataGraphs)) {
            for (Statement statement : statements) {
                if (statement.getObject() instanceof Literal literal && !literal.getLabel().isBlank()) return Optional.of(literal.getLabel());
            }
        }
        return Optional.empty();
    }
}
