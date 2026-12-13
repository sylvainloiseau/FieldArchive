# Literal datatypes in the entity editor (dates, numbers, language tags)

Status: decided (2026-12-13), applied on branch `literal-datatypes` (2026-12-13).
Decisions: EDTF dates are offered; "Other datatype…" is offered; the datatype hints are in
`configuration.json` (all projects). EDTF datatype IRI: `http://id.loc.gov/datatypes/edtf/EDTF` (the Library of
Congress EDTFScheme, which also declares `EDTF-level0/1/2`); the older `http://id.loc.gov/datatypes/edtf` is read
as EDTF too.
Deviations from the plan below:
- the datatype list is a native `select` laid over the chip, not Material's `mat-menu` (23 kB less);
- the calendar is the browser's own (`<input type="date">` / `datetime-local` and `showPicker()`, Chromium in
  Electron), not `MatDatepicker`: it gives `yyyy-mm-dd` directly, so there is no date adapter and no time-zone
  shift;
- a new value takes the fixed datatype **first**, then its siblings', then the hint (a sibling imported without
  the fixed datatype must not win);
- a language string being typed keeps `rdf:langString` until its tag is valid; Save is blocked until then;
- phase 2 item 10 (counting the non-conforming values per property) is not done; it belongs to the future SHACL
  verification;
- not tried in the running app (the frontend calls port 8080, held by the installed app during the work): checked
  with the backend tests and the Karma specs of `literal-datatypes` and `literal-value-input`.

The request: RiC-O gives almost no literal datatypes. Of its 54 datatype properties, 53 have the range
`rdfs:Literal` and one (`rico:quantity`) has `xsd:decimal`. So a date is entered as a plain string. The user's
sketch:
- a "type" button after Save / Delete on a literal field, opening a dialog to choose a datatype in the XSD
  hierarchy;
- the chosen datatype is written to the RDF (`"…"^^xsd:dateTime`) and shown as a badge;
- a dedicated input for the type (date picker, …);
- when the value does not fit the chosen type: clear the field, or stay a plain literal;
- for a property that the ontology already types: no button, the badge and the dedicated input only.

## 1. Verdict: a good direction, with five corrections

Typing a literal **optionally, per value**, is correct RDF:
- `rdfs:range rdfs:Literal` allows every literal, typed or not, so the typed value still conforms to RiC-O;
- in RDF the datatype belongs to each literal, not to the property, so the choice is per value;
- the editor already carries `datatype` and `languageTag` for every value (`EntityPropertyValue`), and the
  backend already writes them (`RdfEntityService`, `createLiteral(value, datatypeIri)`);
- the data matching already uses typed dates (`ValueResolver.DATE_DATATYPES`, `PartialDate`, `DateComparator`);
- the question agents see the datatypes in the usage profile (`UsageProfileService`).

So the sketch fits the code. What to change:

1. **`xsd:dateTime` is the wrong date type for archives.** It requires a time (`1948-03-08T00:00:00`), and
   most fieldwork and archival dates are a day, a month or a year, often approximate. RiC-O states it in
   `rico:normalizedDateValue`: ISO 8601, with **EDTF** for approximate dates, intervals and sets (`1948-03~`,
   `1948/..`, `{1550,1553}`). The fitting types are `xsd:date`, `xsd:gYearMonth` and `xsd:gYear`. For EDTF,
   use the Library of Congress datatype IRI (`http://id.loc.gov/datatypes/edtf/EDTF`, to be checked on
   id.loc.gov before use). **One "Date" choice should pick the precise type from what is typed**:
   - `1948` → `xsd:gYear`;
   - `1948-03` → `xsd:gYearMonth`;
   - `1948-03-08` → `xsd:date`;
   - `1948-03~` or `1948/1950` → EDTF.

   The user thinks "date", not "gYearMonth".
2. **No dialog over the XSD hierarchy.** It has about 45 types, and a fieldwork archive needs about 8. Show a
   short menu of named choices (§3.2), with the CURIE in a tooltip, plus an optional "Other datatype…" field for
   experts.
3. **One control: the badge is the button.** A small chip at the end of the field shows the datatype ("date",
   "year", "integer", "fr"). Clicking it opens the menu. An untyped value shows a faint "abc" chip on hover. This
   adds one element to the row instead of a button and a badge, and the action sits on what it changes.
4. **No "clear the field" offer.** Clearing destroys what the user typed. Validate as the user types, and keep
   the value and its datatype: an invalid value is shown in red with an example of the expected form
   (`1948, 1948-03 or 1948-03-08`) and cannot be saved. The row offers "Keep as text" (back to a plain literal).
   Where the conversion is unambiguous, propose it: `1948-3-8` → `1948-03-08`, `" 1948 "` → `1948`.
5. **Language tags belong to the same control.** `rdf:langString` (`"Paris"@fr`) is the other variety of
   literal, and the editor has no way to set a language today (it only keeps one from imported data). For a
   multilingual archive, "Text in a language…" is as useful as "Date".

Two further improvements:
- **Fixed datatypes.** The sketch's rule is right: when the property's range is a datatype other than
  `rdfs:Literal` (`rico:quantity` → `xsd:decimal`; many in FOAF, BIBO, BIBFRAME), the chip is read-only and
  the matching input is given. A value in the data that does not conform (e.g. an imported untyped
  `rico:quantity`) gets a warning chip with a "Convert" action.
- **Defaults.** In one project a property should be typed consistently (every `rico:birthDate` a date).
  So:
  - a new value takes the datatype of its sibling values;
  - else the property's ontology datatype;
  - else a project-level **datatype hint** (§4, phase 3: `rico:birthDate`, `rico:deathDate`,
    `rico:beginningDate`, `rico:endDate`, `rico:date`, `rico:normalizedDateValue` → Date).

  With the hints, the common date properties behave like typed properties, and the per-value menu stays
  for exceptions.

## 2. RDF consequences to keep in mind

- **A literal's datatype is part of its identity.** `"1948"^^xsd:gYear` and `"1948"` are different terms. So:
  - a SPARQL `FILTER(?d = "1948")` no longer matches; `STR(?d) = "1948"` does;
  - changing the datatype replaces the literal. The editor's save already replaces the internal part
    wholesale, so this needs nothing new.
- **`xsd:string` is the plain literal.** Since RDF 1.1, RDF4J reports `xsd:string` for an untyped literal, so
  the UI must show `xsd:string` as untyped (no chip).
- **`rdfs:Literal` is a class, not a datatype.** It must never be written as a value's datatype (bug in §5).
- **The backend is the authority.** It must reject an invalid lexical form for an XSD datatype (RDF4J's
  `XMLDatatypeUtil.isValidValue`), answering 400 with a `detail` ("“xxx” is not a valid xsd:date"). The
  frontend validation is only for comfort. EDTF is checked with a regular expression for EDTF level 1.
- **External data sources are untouched.** Their values are read-only, so their chips are read-only.
- **SHACL later:** the shapes will follow from the same choices. For example, `rico:birthDate` gets
  `sh:or ( [sh:datatype xsd:date] [sh:datatype xsd:gYearMonth] [sh:datatype xsd:gYear] [sh:datatype edtf:EDTF] )`,
  and the hints of phase 3 are the natural source of these shapes.
- **Turtle export and backups** keep the datatype (`"1948-03-08"^^xsd:date`) without any change.

## 3. Design

### 3.1 The value row (edit mode)

```
[ 1948-03         ] [year-month ▾] 📅  ✓  ×
                    ^ chip = menu      ^ only for dates and date-times
```

- **Text box first, always:** keyboard input, partial dates, EDTF. A picker cannot express `1948~` or
  `1948/1950`.
- **A picker as a helper**, for the types where one helps:
  - Date: a calendar button (Angular Material `MatDatepicker`) that writes `yyyy-mm-dd` into the text box;
  - Date-time: the same, plus a time field;
  - Boolean: a `true` / `false` select;
  - numbers: a text box with `inputmode="decimal"`. Not `type="number"`, which rewrites `1.50` and accepts `1e3`.
- **Validation as you type:** red border, and the expected form as a hint under the field. While the value is
  invalid, Save (✓) is disabled.
- **Display mode:** the chip stays visible after the value; external values have a read-only chip.

### 3.2 The datatype menu (`mat-menu` on the chip)

| Choice | Written as | Input |
|---|---|---|
| Text (default) | plain literal | text |
| Text in a language… | `"…"@tag` (`rdf:langString`) | text + language tag field (BCP 47: `fr`, `en`, `fr-CA`) |
| Date | `xsd:gYear` / `xsd:gYearMonth` / `xsd:date`, from the value | text + calendar |
| Approximate date or interval (EDTF) | `edtf:EDTF` | text, with examples |
| Date and time | `xsd:dateTime` | text + calendar + time |
| Whole number | `xsd:integer` | text, digits |
| Decimal number | `xsd:decimal` | text, `.` decimal separator |
| Yes / no | `xsd:boolean` | select |
| Web address | `xsd:anyURI` | text |
| Other datatype… (optional) | the IRI or CURIE typed | text |

- The **Date** choice covers four datatypes. The chip shows what was detected ("year", "year-month", "date",
  "EDTF").
- When a choice does not fit the value, the value is **kept** and shown invalid, as in §1.4.

### 3.3 One input component for all datatypes

The project has no input library beyond Angular Material, and the initial bundle is already 460 kB over its
budget. **No third-party picker.** Angular Material already provides `MatDatepicker` (with `NativeDateAdapter`),
`MatMenu`, `MatSelect` and `MatChips`.

One standalone component, **`literal-value-input`** (`components/entity-editor-dialog/literal-value-input/`):
- inputs: `value`, `datatypeIri`, `languageTag`, `isDatatypeFixed`, `isReadOnly`;
- outputs: `literalChanged` (`{ value, datatypeIri, languageTag }`), `editingFinished` (Enter / ✓) and
  `editingCancelled` (Escape).

It holds the text box, the chip and its menu, the picker, and the validation message. The editor's
`#valueListTemplate` replaces its `<input>` with it. The three sections (name, main properties, other
properties) then get it at once.

- **Date conversion trap:** with `NativeDateAdapter`, build `yyyy-mm-dd` from the local `getFullYear()` /
  `getMonth()` / `getDate()`. Never use `toISOString()`, which turns the date to UTC and can move it by one day.

## 4. Implementation plan

### Phase 0: fix what is wrong today (no new feature)
1. **Never write `^^rdfs:Literal`:**
   - `RdfEntityService` (the literal write): treat a datatype of `rdfs:Literal` or `xsd:string` as no
     datatype;
   - the editor: stop putting `propertyDefinition.datatypeIri` into new values when it is `rdfs:Literal`
     (`entity-editor-dialog.component.ts`, the three pushes after the property selector, about line 1038);
   - `addEmptyLiteralValue`: stop writing `xsd:string` explicitly (harmless, but noise).
2. **Repair the values already stored as `"…"^^rdfs:Literal`** in the internal graph: rewrite them as plain
   literals at project open, as `recoverProjectPropertyGraphLostByRename` does. Count them first on a real
   project.

### Phase 1: datatypes in the editor
3. **Backend validation:** in the literal write of `RdfEntityService`, an XSD datatype → `XMLDatatypeUtil.isValidValue`,
   else a `BadRequestException` with the value, the datatype CURIE and the expected form. EDTF gets a regular
   expression. A test in `RdfEntityService`'s tests: a valid and an invalid value for each choice of §3.2.
4. **`shared/utils/literal-datatypes.ts`** (pure, like the other helpers):
   - `LITERAL_DATATYPE_CHOICES` (§3.2: label, datatype IRI(s), chip label, input kind, example);
   - `dateDatatypeIriOfLexicalForm(value)` (the automatic precision);
   - `isValidLexicalForm(value, datatypeIri)` and `normalizedLexicalFormOf(value, datatypeIri)` (the proposed
     conversion);
   - `isUntypedLiteralDatatype(datatypeIri)` (null, `xsd:string`, `rdfs:Literal`);
   - `EDTF_DATATYPE_IRI`.
5. **`literal-value-input` component** (§3.3) with the chip and menu. Read-only for external values. When the
   datatype is fixed by the ontology (`propertyDefinition.datatypeIri` not untyped), it has a chip without menu
   and a tooltip ("Datatype required by the ontology").
6. **Entity editor:** use it in `#valueListTemplate`. A new value takes its siblings' datatype, else the
   ontology's (`addEmptyLiteralValue`, the property selector pushes). `saveDisplayedEntityToInternalSource`
   already sends `datatype` and `languageTag`, so it needs nothing.
7. **Language tags:** the menu choice "Text in a language…" sets `languageTag` and clears `datatype` (the
   backend already gives a language tag precedence). The chip shows the tag.
8. **Docs:** GLOSSARY.md (*literal datatype*, *datatype choice*, *automatic date precision*); CLAUDE.md (the
   entity editor paragraph; the backend's validation).

### Phase 2: values that do not conform
9. **Warning chip:** a value whose lexical form does not fit its datatype, or an untyped value of a property
   with a fixed datatype, gets a warning chip. The menu then offers "Convert to …" when
   `normalizedLexicalFormOf` gives a valid form.
10. **(Optional) Count them** per property in a project, for a later verification page. This is the part
   SHACL will take over.

### Phase 3: project datatype hints
11. **A `datatypeHints` block in `ontologies/configuration.json`**, next to `mainProperties`: a property → a
    datatype choice of §3.2. Example: `"birthDate": "date"`. It is read into `OntologyCatalogEntryDto` (e.g.
    `datatypeChoiceByPropertyIri`). A hinted property behaves like a typed property for its new values, but its
    chip keeps the menu (it is a hint, not a constraint).
12. **The same hints can generate the SHACL shapes** of the future verification tool.

### Verification
- Backend: `mvn test` with the new validation tests. A Turtle export of an entity with typed values shows
  `"1948-03"^^xsd:gYearMonth`, `"Paris"@fr` and `"12"^^xsd:integer`.
- Frontend: `ng build` and `ng test`, then in the app:
  - type `1948`, `1948-03`, `1948-03-08` and `1948~` in a `rico:birthDate`: the chip follows the value;
  - type `xxx` as a Date: red, Save disabled, "Keep as text" works;
  - `rico:quantity`: fixed chip "decimal", no menu;
  - an external value: read-only chip;
  - the calendar writes the chosen day, not the day before.
- The data matching compares the typed dates (`DateComparator`) as before.
- A question in natural language about birth dates still finds them (the usage profile shows the datatype).

## 5. Bugs found during the analysis

1. **Values added through "Add a property" are typed `rdfs:Literal`.** `OntologySchemaExtractor.applyDatatype`
   sets `datatypeIri = rdfs:Literal` for a range `rdfs:Literal` (every RiC-O datatype property but one). The
   editor copies it into the new value (`datatype: chosenPropertyDefinition.datatypeIri`), and
   `RdfEntityService` writes `createLiteral(value, rdfs:Literal)`. The store then holds `"…"^^rdfs:Literal`:
   - not a datatype;
   - different from the plain literal in SPARQL;
   - exported as such in Turtle.

   Fix and repair: phase 0.
2. **No way to set a language tag** in the editor, although the model and the backend support it (phase 1,
   item 7).

## 6. Decisions (2026-12-13)

- EDTF dates are offered.
- "Other datatype…" is offered, for experts.
- The datatype hints are in `configuration.json`, for all projects.
