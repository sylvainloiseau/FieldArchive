package fr.cnrs.lacito.fieldarchive.services.matching.profile;

import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConcept;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.ComparableValue;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.DateInterval;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.PartialDate;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.Literal;
import org.eclipse.rdf4j.model.Value;
import org.eclipse.rdf4j.model.vocabulary.XSD;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * Turns the RDF values of a concept into {@link ComparableValue}s according to its comparator:
 * a linked entity becomes its text for the string comparators and its date for the date
 * comparator, so that {@code rico:name "Jean"} can be compared with
 * {@code rico:hasOrHadName → rico:Name "Jean"}. Values that cannot be resolved are dropped.
 */
public final class ValueResolver {

    private static final Set<IRI> DATE_DATATYPES = Set.of(XSD.DATE, XSD.DATETIME, XSD.GYEAR, XSD.GYEARMONTH, XSD.DATETIMESTAMP);
    private static final Set<IRI> NUMBER_DATATYPES = Set.of(XSD.INTEGER, XSD.INT, XSD.LONG, XSD.SHORT, XSD.BYTE,
            XSD.DECIMAL, XSD.DOUBLE, XSD.FLOAT, XSD.NON_NEGATIVE_INTEGER, XSD.POSITIVE_INTEGER,
            XSD.NON_POSITIVE_INTEGER, XSD.NEGATIVE_INTEGER, XSD.UNSIGNED_INT, XSD.UNSIGNED_LONG,
            XSD.UNSIGNED_SHORT, XSD.UNSIGNED_BYTE);

    private final LinkedValueLookup linkedValueLookup;

    public ValueResolver(LinkedValueLookup linkedValueLookup) {
        this.linkedValueLookup = linkedValueLookup;
    }

    public List<ComparableValue> comparableValuesOf(EntityProfile profile, MatchingConcept concept) {
        return profile.comparableValuesByConcept.computeIfAbsent(concept, cachedConcept -> {
            List<ComparableValue> comparableValues = new ArrayList<>();
            for (Value value : profile.valuesOf(cachedConcept)) toComparableValue(value, cachedConcept).ifPresent(comparableValues::add);
            return comparableValues;
        });
    }

    public Optional<ComparableValue> toComparableValue(Value value, MatchingConcept concept) {
        return switch (concept.comparator()) {
            case STRING, NAME, TEXT, EXACT -> asTextValue(value);
            case DATE -> asDateValue(value);
            case NUMBER -> value instanceof Literal literal ? asNumberValue(literal) : Optional.empty();
            case LINKED_ENTITY -> value instanceof IRI iri
                    ? Optional.of(ComparableValue.entity(iri.stringValue(), linkedValueLookup.textOf(iri.stringValue()).orElse(null)))
                    : value instanceof Literal literal ? Optional.of(ComparableValue.entity(null, literal.getLabel())) : Optional.empty();
            case AUTO -> autoComparableValueOf(value);
        };
    }

    private Optional<ComparableValue> autoComparableValueOf(Value value) {
        if (value instanceof IRI iri) {
            return Optional.of(ComparableValue.entity(iri.stringValue(), linkedValueLookup.textOf(iri.stringValue()).orElse(null)));
        }
        if (!(value instanceof Literal literal)) return Optional.empty();
        if (DATE_DATATYPES.contains(literal.getDatatype())) return asDateValue(literal);
        if (NUMBER_DATATYPES.contains(literal.getDatatype())) return asNumberValue(literal);
        return Optional.of(ComparableValue.text(literal.getLabel()));
    }

    private Optional<ComparableValue> asTextValue(Value value) {
        if (value instanceof Literal literal) return Optional.of(ComparableValue.text(literal.getLabel()));
        if (value instanceof IRI iri) return linkedValueLookup.textOf(iri.stringValue()).map(ComparableValue::text);
        return Optional.empty();
    }

    private Optional<ComparableValue> asDateValue(Value value) {
        if (value instanceof Literal literal) {
            return PartialDate.parse(literal.getLabel()).map(date -> ComparableValue.date(date, literal.getLabel()));
        }
        if (value instanceof IRI iri) {
            Optional<DateInterval> date = linkedValueLookup.dateOf(iri.stringValue());
            return date.map(dateInterval -> ComparableValue.date(dateInterval, linkedValueLookup.textOf(iri.stringValue()).orElse(dateInterval.toString())));
        }
        return Optional.empty();
    }

    private Optional<ComparableValue> asNumberValue(Literal literal) {
        try {
            return Optional.of(ComparableValue.number(Double.parseDouble(literal.getLabel().trim()), literal.getLabel()));
        } catch (NumberFormatException notANumber) {
            return Optional.empty();
        }
    }
}
