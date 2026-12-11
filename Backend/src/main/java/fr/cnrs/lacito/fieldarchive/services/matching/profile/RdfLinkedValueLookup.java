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
        return textByIri.computeIfAbsent(iri, k -> {
            IRI subject = VALUE_FACTORY.createIRI(k);
            for (IRI p : TEXT_PREDICATES) {
                Optional<String> v = firstLiteral(subject, p);
                if (v.isPresent()) return v;
            }
            return Optional.empty();
        });
    }

    @Override
    public Optional<DateInterval> dateOf(String iri) {
        return dateByIri.computeIfAbsent(iri, k -> {
            IRI subject = VALUE_FACTORY.createIRI(k);
            Optional<DateInterval> d = firstLiteral(subject, NORMALIZED_DATE_VALUE).flatMap(PartialDate::parse);
            if (d.isEmpty()) d = firstLiteral(subject, EXPRESSED_DATE).flatMap(PartialDate::parse);
            if (d.isPresent()) return d;
            Optional<DateInterval> begin = boundaryDateOf(subject, BEGINNING_DATE, HAS_BEGINNING_DATE);
            Optional<DateInterval> end = boundaryDateOf(subject, END_DATE, HAS_END_DATE);
            if (begin.isPresent() && end.isPresent() && !begin.get().start().isAfter(end.get().end())) {
                return Optional.of(new DateInterval(begin.get().start(), end.get().end(), false));
            }
            return begin.or(() -> end);
        });
    }

    private Optional<DateInterval> boundaryDateOf(IRI subject, IRI literalPredicate, IRI entityPredicate) {
        Optional<DateInterval> d = firstLiteral(subject, literalPredicate).flatMap(PartialDate::parse);
        if (d.isPresent()) return d;
        try (RepositoryResult<Statement> st = connection.getStatements(subject, entityPredicate, null, false, dataGraphs)) {
            for (Statement s : st) {
                if (s.getObject() instanceof IRI date && !date.equals(subject)) {
                    Optional<DateInterval> nested = firstLiteral(date, NORMALIZED_DATE_VALUE).flatMap(PartialDate::parse);
                    if (nested.isEmpty()) nested = firstLiteral(date, EXPRESSED_DATE).flatMap(PartialDate::parse);
                    if (nested.isPresent()) return nested;
                }
            }
        }
        return Optional.empty();
    }

    private Optional<String> firstLiteral(IRI subject, IRI predicate) {
        try (RepositoryResult<Statement> st = connection.getStatements(subject, predicate, null, false, dataGraphs)) {
            for (Statement s : st) {
                if (s.getObject() instanceof Literal l && !l.getLabel().isBlank()) return Optional.of(l.getLabel());
            }
        }
        return Optional.empty();
    }
}
