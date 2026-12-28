package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.core.DateInterval;
/**
 * A value ready to be compared: an RDF value resolved according to the concept's comparator
 * (a linked entity replaced by its text or its date, a literal parsed…).
 */
public record ComparableValue(ComparableValueKind kind, String text, DateInterval date, Double number, String iri, String displayText) {

    public enum ComparableValueKind { TEXT, DATE, NUMBER, ENTITY }

    public static ComparableValue text(String text) {
        return new ComparableValue(ComparableValueKind.TEXT, text, null, null, null, text);
    }

    public static ComparableValue date(DateInterval date, String displayText) {
        return new ComparableValue(ComparableValueKind.DATE, null, date, null, null, displayText);
    }

    public static ComparableValue number(double number, String displayText) {
        return new ComparableValue(ComparableValueKind.NUMBER, null, null, number, null, displayText);
    }

    /** A linked entity: its IRI and its text (label), either of which may be null. */
    public static ComparableValue entity(String iri, String text) {
        return new ComparableValue(ComparableValueKind.ENTITY, text, null, null, iri, text != null ? text : iri);
    }
}
