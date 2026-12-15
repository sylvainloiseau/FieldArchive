// Literal datatypes of the entity editor: the datatype choices, their check and normalisation.
// Mirrors the backend's core/LiteralDatatypes (which has the last word: it refuses an invalid value).

export const XSD_NAMESPACE = 'http://www.w3.org/2001/XMLSchema#';
export const XSD_STRING_IRI = XSD_NAMESPACE + 'string';
export const RDFS_LITERAL_IRI = 'http://www.w3.org/2000/01/rdf-schema#Literal';
export const RDF_LANG_STRING_IRI = 'http://www.w3.org/1999/02/22-rdf-syntax-ns#langString';

/** The EDTF datatype of the Library of Congress (EDTFScheme), written for an EDTF date. */
export const EDTF_DATATYPE_IRI = 'http://id.loc.gov/datatypes/edtf/EDTF';
/** Every IRI read as the EDTF datatype: the one written, its levels, and the older scheme IRI. */
export const EDTF_DATATYPE_IRIS: readonly string[] = [
  EDTF_DATATYPE_IRI,
  'http://id.loc.gov/datatypes/edtf/EDTF-level0',
  'http://id.loc.gov/datatypes/edtf/EDTF-level1',
  'http://id.loc.gov/datatypes/edtf/EDTF-level2',
  'http://id.loc.gov/datatypes/edtf'
];

/** The datatypes of the "Date" choice, from the least to the most precise. */
export const DATE_DATATYPE_IRIS: readonly string[] = [XSD_NAMESPACE + 'gYear', XSD_NAMESPACE + 'gYearMonth', XSD_NAMESPACE + 'date'];

/** A choice of the datatype menu; also the values of the `datatypeHints` of configuration.json. */
export type LiteralDatatypeChoiceId =
  'text' | 'languageText' | 'date' | 'edtfDate' | 'dateTime' | 'integer' | 'decimal' | 'boolean' | 'uri' | 'other';

/** How a value of the choice is typed in: a text box, plus a calendar or a yes/no list. */
export type LiteralInputKind = 'text' | 'date' | 'dateTime' | 'boolean' | 'number';

export interface LiteralDatatypeChoice {
  id: LiteralDatatypeChoiceId;
  /** The menu entry. */
  label: string;
  /** The datatype written; null for a plain literal and for the choices whose datatype depends on the value. */
  datatypeIri: string | null;
  inputKind: LiteralInputKind;
  /** Example values, shown in the menu and in the message of an invalid value. */
  example: string;
}

export const LITERAL_DATATYPE_CHOICES: readonly LiteralDatatypeChoice[] = [
  { id: 'text', label: 'Text', datatypeIri: null, inputKind: 'text', example: 'any text' },
  { id: 'languageText', label: 'Text in a language…', datatypeIri: RDF_LANG_STRING_IRI, inputKind: 'text', example: 'Paris @fr' },
  { id: 'date', label: 'Date', datatypeIri: null, inputKind: 'date', example: '1948, 1948-03 or 1948-03-08' },
  { id: 'edtfDate', label: 'Approximate date or interval (EDTF)', datatypeIri: EDTF_DATATYPE_IRI, inputKind: 'text', example: '1948~, 194X, 1948/1950, 1948/..' },
  { id: 'dateTime', label: 'Date and time', datatypeIri: XSD_NAMESPACE + 'dateTime', inputKind: 'dateTime', example: '1948-03-08T10:30:00' },
  { id: 'integer', label: 'Whole number', datatypeIri: XSD_NAMESPACE + 'integer', inputKind: 'number', example: '12, -3' },
  { id: 'decimal', label: 'Decimal number', datatypeIri: XSD_NAMESPACE + 'decimal', inputKind: 'number', example: '12.5' },
  { id: 'boolean', label: 'Yes / no', datatypeIri: XSD_NAMESPACE + 'boolean', inputKind: 'boolean', example: 'true or false' },
  { id: 'uri', label: 'Web address', datatypeIri: XSD_NAMESPACE + 'anyURI', inputKind: 'text', example: 'https://example.org/page' },
  { id: 'other', label: 'Other datatype…', datatypeIri: null, inputKind: 'text', example: 'an IRI or a CURIE, e.g. xsd:gYear' }
];

export function literalDatatypeChoiceById(choiceId: LiteralDatatypeChoiceId): LiteralDatatypeChoice {
  return LITERAL_DATATYPE_CHOICES.find(choice => choice.id === choiceId)!;
}

export function isLiteralDatatypeChoiceId(text: string | null | undefined): text is LiteralDatatypeChoiceId {
  return LITERAL_DATATYPE_CHOICES.some(choice => choice.id === text);
}

/** True for a datatype that means "a plain literal": none, xsd:string, or rdfs:Literal (a class, never a datatype to write). */
export function isUntypedDatatypeIri(datatypeIri: string | null | undefined): boolean {
  return !datatypeIri || datatypeIri === XSD_STRING_IRI || datatypeIri === RDFS_LITERAL_IRI;
}

export function isEdtfDatatypeIri(datatypeIri: string | null | undefined): boolean {
  return !!datatypeIri && EDTF_DATATYPE_IRIS.includes(datatypeIri);
}

/** The menu choice that a value's datatype and language tag stand for. */
export function literalDatatypeChoiceIdOf(datatypeIri: string | null | undefined, languageTag?: string | null): LiteralDatatypeChoiceId {
  if (languageTag || datatypeIri === RDF_LANG_STRING_IRI) return 'languageText';
  if (isUntypedDatatypeIri(datatypeIri)) return 'text';
  if (isEdtfDatatypeIri(datatypeIri)) return 'edtfDate';
  if (DATE_DATATYPE_IRIS.includes(datatypeIri!)) return 'date';
  return LITERAL_DATATYPE_CHOICES.find(choice => choice.datatypeIri === datatypeIri)?.id ?? 'other';
}

/** The datatype of the "Date" choice that fits a lexical form (1948 → xsd:gYear…), or null when none fits. */
export function dateDatatypeIriOfLexicalForm(lexicalForm: string | null | undefined): string | null {
  const trimmedForm = (lexicalForm ?? '').trim();
  return DATE_DATATYPE_IRIS.find(dateDatatypeIri => problemOfLexicalForm(trimmedForm, dateDatatypeIri) === null) ?? null;
}

/**
 * The datatype to write for a choice and a value. The "Date" choice follows the value (xsd:date when the value
 * fits no date datatype, so that it is shown as invalid); "Other datatype…" writes the datatype typed by the user.
 */
export function datatypeIriOfChoice(choiceId: LiteralDatatypeChoiceId, lexicalForm: string | null | undefined, otherDatatypeIri?: string | null): string | null {
  if (choiceId === 'date') return dateDatatypeIriOfLexicalForm(lexicalForm) ?? XSD_NAMESPACE + 'date';
  if (choiceId === 'other') return otherDatatypeIri?.trim() || null;
  if (choiceId === 'languageText' || choiceId === 'text') return null;
  return literalDatatypeChoiceById(choiceId).datatypeIri;
}

// --- checks (the same as the backend for these datatypes) ---

const TIMEZONE = '(?:Z|[+-](?:0\\d|1[0-4]):[0-5]\\d)?';
const YEAR = '-?\\d{4,}';
const MONTH = '(?:0[1-9]|1[0-2])';
const DAY = '(?:0[1-9]|[12]\\d|3[01])';
const DATE_PATTERN_BY_DATATYPE_IRI: Record<string, RegExp> = {
  [XSD_NAMESPACE + 'gYear']: new RegExp(`^${YEAR}${TIMEZONE}$`),
  [XSD_NAMESPACE + 'gYearMonth']: new RegExp(`^${YEAR}-${MONTH}${TIMEZONE}$`),
  [XSD_NAMESPACE + 'date']: new RegExp(`^(${YEAR})-(${MONTH})-(${DAY})${TIMEZONE}$`),
  [XSD_NAMESPACE + 'dateTime']: new RegExp(`^(${YEAR})-(${MONTH})-(${DAY})T(?:[01]\\d|2[0-3]):[0-5]\\d:[0-5]\\d(?:\\.\\d+)?${TIMEZONE}$`)
};
const OTHER_PATTERN_BY_DATATYPE_IRI: Record<string, RegExp> = {
  [XSD_NAMESPACE + 'integer']: /^[+-]?\d+$/,
  [XSD_NAMESPACE + 'decimal']: /^[+-]?(?:\d+(?:\.\d*)?|\.\d+)$/,
  [XSD_NAMESPACE + 'boolean']: /^(?:true|false|1|0)$/,
  [XSD_NAMESPACE + 'anyURI']: /^\S+$/
};

// EDTF levels 0 and 1, plus the sets of level 2 ([a,b] one of, {a,b} all of), as the backend checks it.
const EDTF_QUALIFIER = '[?~%]?';
const EDTF_DATE = `[?~%]?(?:Y-?\\d{5,}|-?[0-9X]{4})${EDTF_QUALIFIER}(?:-[?~%]?[0-9X]{2}${EDTF_QUALIFIER}(?:-[?~%]?[0-9X]{2}${EDTF_QUALIFIER})?)?`;
const EDTF_DATE_TIME = '-?\\d{4}-\\d{2}-\\d{2}T\\d{2}:\\d{2}:\\d{2}(?:Z|[+-]\\d{2}(?::\\d{2})?)?';
const EDTF_INTERVAL = `(?:${EDTF_DATE}|\\.\\.)?/(?:${EDTF_DATE}|\\.\\.)?`;
const EDTF_SET_ELEMENT = `(?:${EDTF_DATE}\\.\\.${EDTF_DATE}|\\.\\.${EDTF_DATE}|${EDTF_DATE}\\.\\.|${EDTF_DATE})`;
const EDTF_SET = `(?:\\[${EDTF_SET_ELEMENT}(?:,${EDTF_SET_ELEMENT})*\\]|\\{${EDTF_SET_ELEMENT}(?:,${EDTF_SET_ELEMENT})*\\})`;
const EDTF_PATTERN = new RegExp(`^(?:${EDTF_DATE_TIME}|${EDTF_DATE}|${EDTF_INTERVAL}|${EDTF_SET})$`);

export function isValidEdtf(lexicalForm: string): boolean {
  return lexicalForm !== '/' && EDTF_PATTERN.test(lexicalForm);
}

function isExistingDay(yearText: string, monthText: string, dayText: string): boolean {
  const year = Number(yearText), month = Number(monthText), day = Number(dayText);
  const isLeapYear = (year % 4 === 0 && year % 100 !== 0) || year % 400 === 0;
  const dayCountOfMonth = [31, isLeapYear ? 29 : 28, 31, 30, 31, 30, 31, 31, 30, 31, 30, 31][month - 1];
  return day <= dayCountOfMonth;
}

/**
 * Why a lexical form does not fit its datatype ("not a valid date: 1948, 1948-03 or 1948-03-08"), or null when
 * it fits or the datatype is not checked here (a datatype of "Other datatype…": the backend checks the XSD ones).
 */
export function problemOfLexicalForm(lexicalForm: string | null | undefined, datatypeIri: string | null | undefined): string | null {
  if (isUntypedDatatypeIri(datatypeIri) || datatypeIri === RDF_LANG_STRING_IRI) return null;
  const value = lexicalForm ?? '';
  if (isEdtfDatatypeIri(datatypeIri)) {
    return isValidEdtf(value) ? null : `Not a valid EDTF date (e.g. ${literalDatatypeChoiceById('edtfDate').example}).`;
  }
  const datePattern = DATE_PATTERN_BY_DATATYPE_IRI[datatypeIri!];
  if (datePattern) {
    const dateMatch = datePattern.exec(value);
    const fitsTheCalendar = dateMatch && (dateMatch.length < 4 || isExistingDay(dateMatch[1], dateMatch[2], dateMatch[3]));
    if (fitsTheCalendar) return null;
    const choiceId = literalDatatypeChoiceIdOf(datatypeIri);
    return choiceId === 'date'
      ? `Not a valid date (e.g. ${literalDatatypeChoiceById('date').example}).`
      : `Not a valid ${compactDatatypeIri(datatypeIri!)} (e.g. ${literalDatatypeChoiceById(choiceId).example}).`;
  }
  const otherPattern = OTHER_PATTERN_BY_DATATYPE_IRI[datatypeIri!];
  if (otherPattern && !otherPattern.test(value)) {
    return `Not a valid ${literalDatatypeChoiceById(literalDatatypeChoiceIdOf(datatypeIri)).label.toLowerCase()} (e.g. ${literalDatatypeChoiceById(literalDatatypeChoiceIdOf(datatypeIri)).example}).`;
  }
  return null;
}

/**
 * A corrected form of an invalid value, when the correction is unambiguous: spaces trimmed, a date's month and
 * day padded (1948-3-8 → 1948-03-08), a decimal comma (12,5 → 12.5), True/FALSE in lower case. Null when no
 * corrected form fits the datatype.
 */
export function correctedLexicalFormOf(lexicalForm: string | null | undefined, datatypeIri: string | null | undefined): string | null {
  if (lexicalForm == null || problemOfLexicalForm(lexicalForm, datatypeIri) === null) return null;
  let correctedForm = lexicalForm.trim();
  const choiceId = literalDatatypeChoiceIdOf(datatypeIri);
  if (choiceId === 'date' || choiceId === 'dateTime') {
    correctedForm = correctedForm.replace(/^(-?\d{4})-(\d{1,2})(?:-(\d{1,2}))?/, (_whole, year: string, month: string, day?: string) =>
      `${year}-${month.padStart(2, '0')}${day ? '-' + day.padStart(2, '0') : ''}`);
  }
  if (choiceId === 'decimal') correctedForm = correctedForm.replace(/^([+-]?\d*),(\d+)$/, '$1.$2');
  if (choiceId === 'boolean') correctedForm = correctedForm.toLowerCase();
  const correctedDatatypeIri = choiceId === 'date' ? dateDatatypeIriOfLexicalForm(correctedForm) : datatypeIri;
  return correctedDatatypeIri && problemOfLexicalForm(correctedForm, correctedDatatypeIri) === null && correctedForm !== lexicalForm
    ? correctedForm : null;
}

/**
 * Why a value cannot be saved as it is: an invalid language tag, or a lexical form that does not fit its datatype;
 * null when it can (a blank value too: it is removed rather than saved).
 */
export function problemOfLiteralValue(lexicalForm: string | null | undefined, datatypeIri: string | null | undefined,
                                      languageTag: string | null | undefined): string | null {
  if (lexicalForm == null || lexicalForm.trim() === '') return null;
  if (languageTag != null || datatypeIri === RDF_LANG_STRING_IRI) {
    return isValidLanguageTag(languageTag) ? null : 'Give the language tag (e.g. fr, en, fr-CA).';
  }
  return problemOfLexicalForm(lexicalForm, datatypeIri);
}

/**
 * The value to give the browser's calendar so that it opens on what is already typed, when it is a valid date:
 * 1950 → 1950-01-01 (January 1950), 1950-03 → 1950-03-01, 1950-03-08 → itself; for a date-time calendar
 * (`datetime-local`), the same at midnight, or the date-time without its seconds. "" (the current month) for
 * anything else, a year outside 0001-9999 included (the browser's calendar cannot show it).
 */
export function calendarStartValueOf(lexicalForm: string | null | undefined, calendarKind: 'date' | 'dateTime'): string {
  const trimmedForm = (lexicalForm ?? '').trim();
  const dateTimeMatch = /^(\d{4}-\d{2}-\d{2})T(\d{2}:\d{2})/.exec(trimmedForm);
  if (dateTimeMatch && problemOfLexicalForm(trimmedForm, XSD_NAMESPACE + 'dateTime') === null) {
    return calendarKind === 'dateTime' ? `${dateTimeMatch[1]}T${dateTimeMatch[2]}` : dateTimeMatch[1];
  }
  const dateDatatypeIri = dateDatatypeIriOfLexicalForm(trimmedForm);
  // exactly four digits: a longer year (12345, valid xsd:gYear) is beyond the browser's calendar
  const dayMatch = /^(\d{4})(?!\d)(?:-(\d{2}))?(?:-(\d{2}))?/.exec(trimmedForm);
  if (!dateDatatypeIri || !dayMatch || dayMatch[1] === '0000') return '';
  const day = `${dayMatch[1]}-${dayMatch[2] ?? '01'}-${dayMatch[3] ?? '01'}`;
  return calendarKind === 'dateTime' ? `${day}T00:00` : day;
}

/** A BCP 47 language tag, as RDF accepts it (fr, en-GB, fr-CA). */
export function isValidLanguageTag(languageTag: string | null | undefined): boolean {
  return !!languageTag && /^[A-Za-z]{1,8}(?:-[A-Za-z0-9]{1,8})*$/.test(languageTag);
}

/** xsd:date, edtf:EDTF, else the IRI itself. */
export function compactDatatypeIri(datatypeIri: string): string {
  if (datatypeIri.startsWith(XSD_NAMESPACE)) return 'xsd:' + datatypeIri.substring(XSD_NAMESPACE.length);
  if (isEdtfDatatypeIri(datatypeIri)) return 'edtf:EDTF';
  if (datatypeIri === RDF_LANG_STRING_IRI) return 'rdf:langString';
  return datatypeIri;
}

/** The short text of a value's datatype chip: "year", "date", "EDTF", "integer", the language tag…; "" for plain text. */
export function datatypeChipLabelOf(datatypeIri: string | null | undefined, languageTag?: string | null): string {
  if (languageTag) return languageTag;
  if (isUntypedDatatypeIri(datatypeIri)) return '';
  const chipLabelByXsdLocalName: Record<string, string> = {
    gYear: 'year', gYearMonth: 'year-month', date: 'date', dateTime: 'date-time', integer: 'integer',
    decimal: 'decimal', boolean: 'yes/no', anyURI: 'URI'
  };
  if (isEdtfDatatypeIri(datatypeIri)) return 'EDTF';
  if (datatypeIri!.startsWith(XSD_NAMESPACE)) {
    const xsdLocalName = datatypeIri!.substring(XSD_NAMESPACE.length);
    return chipLabelByXsdLocalName[xsdLocalName] ?? xsdLocalName;
  }
  return compactDatatypeIri(datatypeIri!).replace(/^.*[#/]/, '');
}
