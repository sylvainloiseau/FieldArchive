package fr.cnrs.lacito.fieldarchive.core;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LiteralDatatypesTest {

    private static final String XSD = "http://www.w3.org/2001/XMLSchema#";

    @Test
    void edtfAcceptsTheFormsOfRicoNormalizedDateValueAndLevelOne() {
        for (String edtf : List.of("1948", "1948-03", "1948-03-08", "1948-03~", "1948?", "1948%", "194X", "19XX",
                "1948-03-08T10:30:00Z", "1948/1950", "1948/..", "../1950", "1948/", "/1950", "2012/2015-03",
                "1948-21", "-0500", "Y170000002", "[1550,1551,1553]", "{1550,1151,1553,1555}", "{1805,1815..1820}",
                "?2004-06-11")) {
            assertThat(LiteralDatatypes.isValidEdtf(edtf)).as(edtf).isTrue();
        }
    }

    @Test
    void edtfRejectsWhatIsNotADate() {
        for (String notEdtf : List.of("", "xxx", "48", "1948-3", "1948/1950/1952", "/", "08/03/1948", "1550,1551", "1948 ")) {
            assertThat(LiteralDatatypes.isValidEdtf(notEdtf)).as(notEdtf).isFalse();
        }
    }

    @Test
    void untypedDatatypesAreNoneStringAndRdfsLiteral() {
        assertThat(LiteralDatatypes.isUntypedDatatypeIri(null)).isTrue();
        assertThat(LiteralDatatypes.isUntypedDatatypeIri(XSD + "string")).isTrue();
        assertThat(LiteralDatatypes.isUntypedDatatypeIri("http://www.w3.org/2000/01/rdf-schema#Literal")).isTrue();
        assertThat(LiteralDatatypes.isUntypedDatatypeIri(XSD + "date")).isFalse();
    }

    @Test
    void theLexicalFormIsCheckedForXsdAndEdtfOnly() {
        assertThat(LiteralDatatypes.problemOfLexicalForm("1948-03-08", XSD + "date")).isEmpty();
        assertThat(LiteralDatatypes.problemOfLexicalForm("1948-02-31", XSD + "date")).contains("\"1948-02-31\" is not a valid xsd:date.");
        assertThat(LiteralDatatypes.problemOfLexicalForm("1948", XSD + "gYear")).isEmpty();
        assertThat(LiteralDatatypes.problemOfLexicalForm("1.5", XSD + "integer")).isPresent();
        assertThat(LiteralDatatypes.problemOfLexicalForm("yes", XSD + "boolean")).isPresent();
        assertThat(LiteralDatatypes.problemOfLexicalForm("xxx", LiteralDatatypes.EDTF_DATATYPE_IRI)).isPresent();
        assertThat(LiteralDatatypes.problemOfLexicalForm("1948~", "http://id.loc.gov/datatypes/edtf")).isEmpty();
        assertThat(LiteralDatatypes.problemOfLexicalForm("anything", "http://example.org/myDatatype")).isEmpty();
    }
}
