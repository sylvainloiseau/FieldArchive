import {
  calendarStartValueOf, correctedLexicalFormOf, datatypeChipLabelOf, datatypeIriOfChoice, dateDatatypeIriOfLexicalForm, EDTF_DATATYPE_IRI,
  isUntypedDatatypeIri, isValidEdtf, isValidLanguageTag, literalDatatypeChoiceIdOf, problemOfLexicalForm, XSD_NAMESPACE
} from './literal-datatypes';

// The same cases as the backend's LiteralDatatypesTest: both tiers must agree.
describe('literal-datatypes', () => {
  it('accepts the EDTF forms of rico:normalizedDateValue and of level 1', () => {
    for (const edtf of ['1948', '1948-03', '1948-03-08', '1948-03~', '1948?', '1948%', '194X', '19XX',
      '1948-03-08T10:30:00Z', '1948/1950', '1948/..', '../1950', '1948/', '/1950', '2012/2015-03',
      '1948-21', '-0500', 'Y170000002', '[1550,1551,1553]', '{1550,1151,1553,1555}', '{1805,1815..1820}', '?2004-06-11']) {
      expect(isValidEdtf(edtf)).withContext(edtf).toBeTrue();
    }
  });

  it('rejects what is not an EDTF date', () => {
    for (const notEdtf of ['', 'xxx', '48', '1948-3', '1948/1950/1952', '/', '08/03/1948', '1550,1551', '1948 ']) {
      expect(isValidEdtf(notEdtf)).withContext(notEdtf).toBeFalse();
    }
  });

  it('reads none, xsd:string and rdfs:Literal as a plain literal', () => {
    expect(isUntypedDatatypeIri(null)).toBeTrue();
    expect(isUntypedDatatypeIri(XSD_NAMESPACE + 'string')).toBeTrue();
    expect(isUntypedDatatypeIri('http://www.w3.org/2000/01/rdf-schema#Literal')).toBeTrue();
    expect(isUntypedDatatypeIri(XSD_NAMESPACE + 'date')).toBeFalse();
  });

  it('gives the Date choice the datatype of the precision typed', () => {
    expect(dateDatatypeIriOfLexicalForm('1948')).toBe(XSD_NAMESPACE + 'gYear');
    expect(dateDatatypeIriOfLexicalForm('1948-03')).toBe(XSD_NAMESPACE + 'gYearMonth');
    expect(dateDatatypeIriOfLexicalForm('1948-03-08')).toBe(XSD_NAMESPACE + 'date');
    expect(dateDatatypeIriOfLexicalForm('1948~')).toBeNull();
    expect(datatypeIriOfChoice('date', 'xxx')).toBe(XSD_NAMESPACE + 'date');
    expect(literalDatatypeChoiceIdOf(XSD_NAMESPACE + 'gYearMonth')).toBe('date');
    expect(literalDatatypeChoiceIdOf(null, 'fr')).toBe('languageText');
    expect(literalDatatypeChoiceIdOf('http://id.loc.gov/datatypes/edtf')).toBe('edtfDate');
    expect(literalDatatypeChoiceIdOf('http://example.org/myDatatype')).toBe('other');
  });

  it('checks the lexical form as the backend does', () => {
    expect(problemOfLexicalForm('1948-03-08', XSD_NAMESPACE + 'date')).toBeNull();
    expect(problemOfLexicalForm('1948-02-31', XSD_NAMESPACE + 'date')).not.toBeNull();
    expect(problemOfLexicalForm('2000-02-29', XSD_NAMESPACE + 'date')).toBeNull();
    expect(problemOfLexicalForm('1900-02-29', XSD_NAMESPACE + 'date')).not.toBeNull();
    expect(problemOfLexicalForm('1.5', XSD_NAMESPACE + 'integer')).not.toBeNull();
    expect(problemOfLexicalForm('yes', XSD_NAMESPACE + 'boolean')).not.toBeNull();
    expect(problemOfLexicalForm('not a uri', XSD_NAMESPACE + 'anyURI')).not.toBeNull();
    expect(problemOfLexicalForm('xxx', EDTF_DATATYPE_IRI)).not.toBeNull();
    expect(problemOfLexicalForm('anything', 'http://example.org/myDatatype')).toBeNull();
  });

  it('proposes a correction only when it is unambiguous', () => {
    expect(correctedLexicalFormOf('1948-3-8', XSD_NAMESPACE + 'date')).toBe('1948-03-08');
    expect(correctedLexicalFormOf(' 1948 ', XSD_NAMESPACE + 'gYear')).toBe('1948');
    expect(correctedLexicalFormOf('12,5', XSD_NAMESPACE + 'decimal')).toBe('12.5');
    expect(correctedLexicalFormOf('True', XSD_NAMESPACE + 'boolean')).toBe('true');
    expect(correctedLexicalFormOf('08/03/1948', XSD_NAMESPACE + 'date')).toBeNull();
    expect(correctedLexicalFormOf('1948-03-08', XSD_NAMESPACE + 'date')).toBeNull();
  });

  it('labels the chip and checks language tags', () => {
    expect(datatypeChipLabelOf(XSD_NAMESPACE + 'gYear')).toBe('year');
    expect(datatypeChipLabelOf(EDTF_DATATYPE_IRI)).toBe('EDTF');
    expect(datatypeChipLabelOf(null, 'fr')).toBe('fr');
    expect(datatypeChipLabelOf(XSD_NAMESPACE + 'string')).toBe('');
    expect(isValidLanguageTag('fr-CA')).toBeTrue();
    expect(isValidLanguageTag('f r')).toBeFalse();
  });
  it('opens the calendar on the year, month or day already typed', () => {
    expect(calendarStartValueOf('1950', 'date')).toBe('1950-01-01');
    expect(calendarStartValueOf('1950-03', 'date')).toBe('1950-03-01');
    expect(calendarStartValueOf(' 1950-03-08 ', 'date')).toBe('1950-03-08');
    expect(calendarStartValueOf('1950-03-08T10:30:00', 'date')).toBe('1950-03-08');
    expect(calendarStartValueOf('1950-03-08T10:30:00', 'dateTime')).toBe('1950-03-08T10:30');
    expect(calendarStartValueOf('1950-03', 'dateTime')).toBe('1950-03-01T00:00');
    for (const notADate of ['', 'xxx', '1950-13', '1950-02-30', '1948~', '-0500', '12345', '0000']) {
      expect(calendarStartValueOf(notADate, 'date')).withContext(notADate).toBe('');
    }
  });
});
