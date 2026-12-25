# Plan: adding the DCMI vocabularies to FieldArchive

Three DCMI vocabularies become *DefinedOntologies*: the 15 core elements, the DCMI Metadata Terms and the DCMI Type
Vocabulary. Sources (checked 2026-12-21):

- https://www.dublincore.org/specifications/dublin-core/dcmi-terms/dublin_core_elements.rdf
- https://www.dublincore.org/specifications/dublin-core/dcmi-terms/dublin_core_terms.rdf
- https://www.dublincore.org/specifications/dublin-core/dcmi-terms/dublin_core_type.rdf

Adding them leads to two changes that are not specific to DC: the *text or link properties*, and the *term picker* in
place of a long drop-down of entities.

## What was checked

**Downloading.** All three URLs return HTTP 200 as `application/rdf+xml` with no redirect, so plain `curl` works.
`OntologyService.parseOntologyModel` reads a `.rdf` file as RDF/XML, so the files are used as they are, with no
conversion.

**The three files are three separate namespaces**, so they need three entries in `configuration.json`:

| File | Namespace | Content |
|---|---|---|
| `dublin_core_elements.rdf` | `http://purl.org/dc/elements/1.1/` (`dc`) | 15 properties. No classes, and no domain or range on any property. |
| `dublin_core_terms.rdf` | `http://purl.org/dc/terms/` (`dcterms`) | 55 properties and 22 classes (Agent, LicenseDocument, Location…), plus 12 datatypes (W3CDTF, ISO639-2…). 13 properties have the range `rdfs:Literal`; the other ranges are only suggested, with `http://purl.org/dc/dcam/rangeIncludes`. Only 3 properties have a domain (`dcmitype:Collection`). |
| `dublin_core_type.rdf` | `http://purl.org/dc/dcmitype/` (`dcmitype`) | 12 classes only: Sound, MovingImage, Text, Collection, Dataset… |

## Copying the files and listing them in `configuration.json` is not enough

1. **No DC property could be added to an entity.** `addablePropertyDefinitionsOf` in `property-sheet.ts` only offers
   properties whose `domainIri` is one of the entity's types. Almost every DC property has no domain, so none of them
   would be offered. Also, the editor only lets you add a property in an ontology's tab if the entity has a type from
   that ontology. `dc` has no classes, so its tab could never offer anything.
2. **Properties with no range get the wrong kind.** `OntologySchemaExtractor` turns a bare `rdf:Property` with no
   `rdfs:range` into an object property with no range. `dc:title`, `dc:creator`, `dcterms:subject` would all get a
   drop-down of entities. The SKOS labels and notes (`prefLabel`, `altLabel`, `definition`, `note`…, declared
   `rdf:Property` + `owl:AnnotationProperty` without range) already have this problem today.
3. **The value kind is one per property, not per value.** `RdfEntityService.readEntity` builds one
   `EntityPropertyDto` per predicate whose `valueKind` is the kind of the first value read; `PUT /entities/by-iri`
   writes one `valueKind` per predicate (`addValue`); `property-row` chooses its whole template on
   `property.valueKind`. A property holding a literal and an IRI is shown with one kind, and saving the entity writes
   the values of the other kind with the wrong kind, or fails (an IRI made from a plain text). This is an existing
   bug; mixed values are common in DC data (`dc:creator "Jean Dupont"` and `dc:creator <…/person/12>`).
4. **The app's own date stamps would become editable.** The app writes `dcterms:created` and `dcterms:modified` itself
   (`InternalDataBookkeeping`). Today they show in the *Unknown ontologies* tab. Once `dcterms` is a defined ontology,
   they would show as normal rows in a `dcterms` tab. Deleting one there would remove it, since saving replaces the
   entity's internal data (`modified` is rewritten on every save, `created` is not).
5. **Three new tabs** appear in the entity editor.

## Decisions

### `dcam` is not included

`dublin_core_abstract_model.rdf` is not downloaded and has no entry in `configuration.json`. The `dcam` predicates used
inside the other files (`rangeIncludes`, `domainIncludes`, `memberOf`) are ignored by the extractor.

### Text or link properties

A **text or link property** is a property declared without a range (no `rdfs:range`) and not declared
`owl:ObjectProperty` nor `owl:DatatypeProperty`: nothing is known about its values, so each of its values is a literal
or an IRI. This is a third kind, `TEXT_OR_LINK_PROPERTY`, next to `OBJECT_PROPERTY` and `DATA_PROPERTY`, in every
ontology.

- It covers the 15 `dc` properties and the `dcterms` properties without `rdfs:range` (`creator`, `subject`, `license`,
  `spatial`…: a `rangeIncludes` is only a suggestion, it is not read), the SKOS labels and notes (`prefLabel`,
  `altLabel`, `hiddenLabel`, `definition`, `note`, `scopeNote`…: the comment of `skos.rdf` on the range of `prefLabel`
  is not something the application can rely on) and `foaf:membershipClass`.
- Unchanged: `owl:DatatypeProperty` without range (FOAF `givenName`, `nick`, `title`…) stays a data property,
  `owl:ObjectProperty` without range (`foaf:phone`) stays an object property, a property with a `rdfs:range` keeps the
  kind of its range.
- `owl:AnnotationProperty` is not used to infer the kind: in OWL an annotation value may be a literal or an IRI.
- **Property selector dialog**: a text or link property is listed under every value-kind filter ("literal", "entity",
  each range type), except "relation", with a chip "text or link".
- **Property row**: a new value of a text or link property starts as a literal. A button at the end of the value line
  flips it between literal (the `literal-value-input` and its buttons) and link. The button is offered **only for text
  or link properties, and only on a new value or a value being edited**; an existing value is deleted and added again.
  A link value is chosen like the value of an object property (below), among all the entities whatever their type.

### The term picker in place of a long drop-down

The drop-down of *range candidates* (a native `select`) is not usable when it has many items. The
`sparql-term-picker-dialog` is renamed **`term-picker-dialog`** (`TermPickerDialogComponent`, `TermPickerDialogData`,
`PickedTerm`; `sparqlTerms` and `prefixDeclarations` optional, needed only for types and properties) and is used by the
entity editor too:

- A link value (of an object property, or of a text or link property) is chosen in the drop-down as today when it has
  at most the *maximum drop-down size* items, and **with the term picker when it has more**: the row shows a "Choose…"
  button that opens the picker; a click on an entity closes the picker and puts its IRI in the editor. *Create* stays
  next to it.
- For an object property, the picker searches among the range candidates only (the range types and their subtypes).
  For a text or link property, among all the entities.
- Like the drop-down, the picker finds entities by their name (`NAME_PREDICATES`). For a text or link property only, a
  line "Use this IRI" is offered when the text typed is an IRI or a CURIE, so that a value can be a resource outside the
  project (a Creative Commons licence for `dcterms:license`, a LCSH or Wikidata subject for `dcterms:subject`).
- The **maximum drop-down size** is an *application preference*, 30 by default.

### Application preferences

There is no preference mechanism today. The *application preferences* are the settings of the application (not of a
project), in `$FIELD_ARCHIVE_DATA/settings/application-preferences.json` next to `llm-keys.json`, read and written by an
`ApplicationPreferencesService`, through `GET` / `PUT /preferences` (`ApplicationPreferencesDto`, a record:
`maximumDropDownSize`, default 30, at least 1). The frontend reads them once through an `ApplicationPreferencesHttpService`
and edits them in a `preferences-dialog` opened from the `nav-bar`. A missing or unreadable file gives the defaults.

## Steps

**1. The value kind per value** (fixes the existing bug; nothing changes for the user).

- Backend: `valueKind` on `EntityPropertyValueDto`, read per statement in `RdfEntityService.readEntity`, written per
  value by `addPropertyValues` / `addValue`. `EntityPropertyDto.valueKind` is removed if no client reads it any more,
  else kept as the kind of the property's new values. The contract is internal to the bundle and not stored on disk:
  no `@JsonAlias`. Tests in the entity service tests: a property with a literal and an IRI is read and saved unchanged.
- Frontend: `models/entity.model.ts`, `EditableEntity` (`literalPartsToSave`, `replaceInternalPartRequest`, the
  new-value helpers) and its spec, `property-row` (its template switches per value instead of per row: the range
  label, the link picker, the IRI and literal value lines, "Add a value…"). The relation sub-forms reuse the rows and
  follow.

**2. The application preferences**: `ApplicationPreferencesService`, `PreferencesController` (`/preferences`),
`ApplicationPreferencesDto`, a unit test (defaults, missing file, round trip); `ApplicationPreferencesHttpService`,
`preferences-dialog`, its entry in the `nav-bar`.

**3. The term picker in place of a long drop-down.**

- Rename `sparql-term-picker-dialog` to `term-picker-dialog` and update its user in `sparql-editor`.
- `GET /entities/search` takes several `typeIri` (a range may have several types) and their subtypes, like
  `GET /entities`.
- `RangeCandidatesService` loads at most *maximum drop-down size* + 1 candidates per set of ranges, so that the row
  knows whether to show the drop-down or the "Choose…" button (`GET /entities` gets a `limit`).
- `property-row`: the "Choose…" button and the opening of the picker with the range types.

**4. The text or link properties.**

- `OntologySchemaExtractor`: the `PropertyKind.UNKNOWN` branch (bare `rdf:Property`) gives `TEXT_OR_LINK_PROPERTY`
  when there is no range. The kind is in the frontend models as a string-literal union.
- `GET /entities` (or the candidates call of step 3) can list the entities of any type, for the link values of these
  properties.
- `property-selector-dialog`: the new kind under every filter but "relation", and its chip.
- `property-row`: the flip button (text or link properties, new or edited values only); the link value chosen with the
  drop-down or the picker among all the entities; "Use this IRI" in the picker.
- `editable-entity.ts` and the editor: a new value of a text or link property starts as a literal.
- Unit test in `OntologyServiceTest`: `dc:creator`, `dcterms:subject`, `dcterms:creator`, `skos:prefLabel` and
  `foaf:membershipClass` are text or link properties; `dcterms:title` (range `rdfs:Literal`) is a data property;
  `foaf:nick` stays a data property and `foaf:phone` an object property. Frontend specs: `property-sheet.spec.ts`, the
  property selector filter.

**5. Get the DC files** into `Backend/src/main/resources/ontologies/`, with short names like the existing `foaf.ttl`
and `skos.rdf`:

```bash
cd Backend/src/main/resources/ontologies
base=https://www.dublincore.org/specifications/dublin-core/dcmi-terms
curl -fsSL -o dcelements.rdf $base/dublin_core_elements.rdf
curl -fsSL -o dcterms.rdf    $base/dublin_core_terms.rdf
curl -fsSL -o dcmitype.rdf   $base/dublin_core_type.rdf
```

Check that each file starts with `<rdf:RDF` and commit them unchanged. Record the download date in the commit message.

**6. Add three entries to `configuration.json`.** Each has `name`, `description`, `url` and `file`. Suggested starting
lists:

- `dcmitype`: `mainTypes` = Sound, MovingImage, StillImage, Text, Collection (suited to fieldwork recordings).
- `dcterms`: `mainProperties` for a few types; `datatypeHints` setting `created`, `issued`, `date`, `available` and
  `modified` to `"date"`; `hiddenPropertyLocalNames` containing `created` and `modified`.
- `dc`: empty lists.
- `dc` and `dcterms`: the key of step 7.

**7. Let DC properties apply to any entity.** Add a new opt-in key to `configuration.json`, for example
`"arePropertiesApplicableToAnyType": true`, set for `dc` and `dcterms`. The backend passes it through
`OntologyCatalogEntryDto`. Then:

- `addablePropertyDefinitionsOf` also offers the properties with no domain of those ontologies.
- Their tab accepts new properties even when the entity has no type from that ontology.
- Add frontend tests in `property-sheet.spec.ts`.

**8. Protect `created` and `modified`.** Either show them read-only in the `dcterms` tab, or have the backend keep the
existing internal `dcterms:created` when an entity is saved.

**9. Prefixes:** add `dc` and `dcmitype` next to `dcterms` in `RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX` and in
`Frontend/src/app/shared/utils/curies.ts`.

**10. Documentation.**

- `GLOSSARY.md`:
  - *Ontologies*: next to **Object property / data property**, a new entry **Text or link property** — a property
    declared without a range and not declared `owl:ObjectProperty` nor `owl:DatatypeProperty`: nothing is known about
    its values, each of them is a literal or an IRI (code: `TEXT_OR_LINK_PROPERTY`). The flip button of its new
    values; the DC elements, most DC terms, the SKOS labels and notes.
  - *Entities and editing*: **Range candidates** (at most the *maximum drop-down size* in the drop-down, else the
    *term picker*), new entries **Maximum drop-down size** and **Application preferences**.
  - *Dialogs*: **Term picker** (`term-picker-dialog`), **Preferences** (`preferences-dialog`); the **Entity editor**
    and **PropertySelectorDialog** entries updated.
  - *Ontology parameters*: `arePropertiesApplicableToAnyType`.
- `CLAUDE.md`: the *DefinedOntologies* list; the `kind` of `OntologyPropertyDto` in *Ontology handling* (replace
  "inferred from the range for bare `rdf:Property` as in FOAF" by the text or link rule); the `configuration.json` key;
  the `/preferences` endpoint and `settings/application-preferences.json`; the entity editor (value kind per value,
  flip button, term picker); `sparql-term-picker-dialog` renamed.
- `README.md` / `Doc/Manual.md`: the new ontologies, the text or link properties, the term picker, the preferences.

**11. Check it works:** `mvn test -Dtest='*Test'` and `npm test`. Restart the backend (ontologies are cached at
startup), call `curl localhost:8080/ontologies/catalog` and look at the three new entries. In the editor:

- open a `rico:Record`, add a `dc:creator` as text, then another `dc:creator` flipped to a link to a `rico:Person`;
  save, close, open again: both values are there with their kind;
- add a `dcterms:license` with "Use this IRI" (a Creative Commons IRI);
- with the maximum drop-down size set to a small number in the preferences, check that an object property shows
  "Choose…" and that the picker only offers its range types;
- open a `skos:Concept`: `prefLabel` is a text or link property and starts as a literal.

Steps 1 to 4 are useful by themselves and can be merged before the DC files (steps 5 to 9).

## Aside

The `bibo` entry in `configuration.json` uses the key `"desc"` instead of `"description"`, so its description is
probably never shown. Easy fix while editing that file.
