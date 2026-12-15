package fr.cnrs.lacito.fieldarchive.core;

import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.datatypes.XMLDatatypeUtil;
import org.eclipse.rdf4j.model.impl.SimpleValueFactory;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.model.vocabulary.XSD;

import java.util.Optional;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * The datatypes of literals (the <i>literal datatype</i> of the glossary): which ones mean "no datatype",
 * the EDTF datatype, and the check of a lexical form against its datatype. The frontend mirrors it in
 * {@code shared/utils/literal-datatypes.ts}.
 */
public final class LiteralDatatypes {

    /** The EDTF datatype of the Library of Congress (EDTFScheme), written for an EDTF date. */
    public static final String EDTF_DATATYPE_IRI = "http://id.loc.gov/datatypes/edtf/EDTF";

    /** Every IRI read as the EDTF datatype: the one written, its levels, and the older scheme IRI. */
    public static final Set<String> EDTF_DATATYPE_IRIS = Set.of(
            EDTF_DATATYPE_IRI,
            "http://id.loc.gov/datatypes/edtf/EDTF-level0",
            "http://id.loc.gov/datatypes/edtf/EDTF-level1",
            "http://id.loc.gov/datatypes/edtf/EDTF-level2",
            "http://id.loc.gov/datatypes/edtf");

    // One EDTF date: year (4 digits, or "Y" + more digits; "X" for an unspecified digit), then month
    // (or season 21-24) and day, each optionally qualified with ? (uncertain), ~ (approximate) or % (both).
    private static final String EDTF_QUALIFIER = "[?~%]?";
    private static final String EDTF_DATE = "[?~%]?(?:Y-?\\d{5,}|-?[0-9X]{4})" + EDTF_QUALIFIER
            + "(?:-[?~%]?[0-9X]{2}" + EDTF_QUALIFIER + "(?:-[?~%]?[0-9X]{2}" + EDTF_QUALIFIER + ")?)?";
    private static final String EDTF_DATE_TIME = "-?\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:Z|[+-]\\d{2}(?::\\d{2})?)?";
    private static final String EDTF_DATE_OR_DATE_TIME = "(?:" + EDTF_DATE_TIME + "|" + EDTF_DATE + ")";
    /** start/end, either side may be open ("..") or unknown (empty), but not both. */
    private static final String EDTF_INTERVAL = "(?:" + EDTF_DATE + "|\\.\\.)?/(?:" + EDTF_DATE + "|\\.\\.)?";
    private static final String EDTF_SET_ELEMENT = "(?:" + EDTF_DATE + "\\.\\." + EDTF_DATE + "|\\.\\." + EDTF_DATE
            + "|" + EDTF_DATE + "\\.\\.|" + EDTF_DATE + ")";
    /** [a,b] (one of) or {a,b} (all of), elements being dates or ranges "a..b". */
    private static final String EDTF_SET = "(?:\\[" + EDTF_SET_ELEMENT + "(?:," + EDTF_SET_ELEMENT + ")*\\]"
            + "|\\{" + EDTF_SET_ELEMENT + "(?:," + EDTF_SET_ELEMENT + ")*\\})";
    private static final Pattern EDTF = Pattern.compile("^(?:" + EDTF_DATE_OR_DATE_TIME + "|" + EDTF_INTERVAL + "|" + EDTF_SET + ")$");

    private LiteralDatatypes() {}

    /** True for a datatype that means "a plain literal": none, xsd:string, or rdfs:Literal (a class, never a datatype to write). */
    public static boolean isUntypedDatatypeIri(String datatypeIri) {
        return datatypeIri == null || datatypeIri.isBlank()
                || datatypeIri.equals(XSD.STRING.stringValue())
                || datatypeIri.equals(RDFS.LITERAL.stringValue());
    }

    public static boolean isEdtfDatatypeIri(String datatypeIri) {
        return datatypeIri != null && EDTF_DATATYPE_IRIS.contains(datatypeIri);
    }

    /** True for a lexical form of EDTF levels 0 and 1, plus the sets of level 2 ({@code [a,b]}, {@code {a,b}}). */
    public static boolean isValidEdtf(String lexicalForm) {
        return lexicalForm != null && !lexicalForm.equals("/") && EDTF.matcher(lexicalForm).matches();
    }

    /**
     * Why a lexical form does not fit its datatype, or empty when it fits or the datatype is not checked.
     * Checked: the XSD built-in datatypes (RDF4J) and EDTF. Other datatypes are accepted as they are.
     */
    public static Optional<String> problemOfLexicalForm(String lexicalForm, String datatypeIri) {
        if (isUntypedDatatypeIri(datatypeIri) || datatypeIri.equals(RDF.LANGSTRING.stringValue())) return Optional.empty();
        if (isEdtfDatatypeIri(datatypeIri)) {
            return isValidEdtf(lexicalForm) ? Optional.empty()
                    : Optional.of("\"" + lexicalForm + "\" is not a valid EDTF date (e.g. 1948, 1948-03~, 1948/1950, 194X).");
        }
        IRI datatype = SimpleValueFactory.getInstance().createIRI(datatypeIri);
        if (!XMLDatatypeUtil.isBuiltInDatatype(datatype)) return Optional.empty();
        if (XMLDatatypeUtil.isValidValue(lexicalForm, datatype)) return Optional.empty();
        return Optional.of("\"" + lexicalForm + "\" is not a valid xsd:" + datatype.getLocalName() + ".");
    }
}
