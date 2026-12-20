# SPARQL page: restyle, saved queries, demo queries, result table

Status: implemented (2026-12-19). Differences with the proposal below: the row cap is the constant
`SparqlService.SPARQL_PAGE_MAX_RESULT_ROWS` (10 000), not a property; the backend tests are in the `services`
package (`SavedQueryServiceTest`, `DemoQueriesTest`, `SparqlServiceTest`), for `OpenProjectTestBase`; #1 and #12
use the six RiC-O wiring properties (`relationHasSource`, `relationHasTarget`, `relationConnects` and their inverses
`thingIs…Relation`) rather than `rdfs:subPropertyOf*` (RiC-O has no subproperty of them used by the application);
a relation's two ends are two triple patterns (RDF4J returns wrong rows for an object list after an alternative
path); a demo `named-graphs-with-triple-counts` was added; the helper pickers are one `sparql-term-picker-dialog`;
the SELECT/UPDATE toggle is removed, the operation being read from the text (§8.2); the parse error keeps the first line
of RDF4J's message. The other suggestions of §8 are not done. Every question of §9 answered on 2026-12-19. The user-facing rules of
saved queries (names, replacement, run statistics) are written in `Doc/Manual.md`, *SPARQL page* → *Saved
queries*: the implementation follows that text.

## 1. The need

The SPARQL page (`sparql-page` + `sparql-editor`) is a textarea, a SELECT/UPDATE switch, three hard-coded
example buttons and a table of plain strings. The user wants:

1. a **query name** next to the editor and a *Save* button, the query then kept in a project file and listed in
   a *saved queries page* (names unique, overwriting asks for confirmation);
2. a **result table** with exports (CSV, JSON) and **clickable IRIs** opening the entity editor dialog;
3. **helpers** for writing a query (PREFIX declarations of the project's ontologies…);
4. **demo queries** from a backend JSON file, with **placeholders** for the values the user gives;
5. a **saved queries page**: sortable, searchable table; delete, run, edit, duplicate; the file is in the backup;
6. the look of the `data-matching` page.

## 2. Names (to add to `GLOSSARY.md`, *SPARQL* section)

| Concept | Code | Meaning |
|---|---|---|
| **Saved query** | `SavedQuery`, `SavedQueryDto`, `SavedQueryService` | A SPARQL text with a unique name, a description and its run statistics, kept in the project file `saved_sparql_queries.json` |
| **Demo query** | `DemoQuery`, `DemoQueryDto`, `DemoQueryService` | A sample query shipped with the application (`resources/sparql/demo-queries.json`), read-only, never saved under its own name |
| **Query placeholder** | `QueryPlaceholder`, `QueryPlaceholderDto` | A value left for the user in a demo or saved query, written `{{entity}}` in the text and declared with its kind (entity, type, property, data source, text) |
| **Query run statistics** | `firstRunAt`, `lastRunAt`, `runCount` | Recorded by the backend for every run made while the name field holds the saved query's name (`savedQueryName` in `SparqlRunRequest`, like `questionContext`) |
| **SPARQL result table** | `sparql-result-table`, `SparqlSelectResultDto` | The typed result of a SELECT: columns, and per cell its value kind, datatype, language and, for an IRI, its display name |
| **Prefix declarations** | `GET /sparql/prefix-declarations` | The `PREFIX` lines of the namespaces of the project (standard, configured, used in the data), from `NamespacePrefixes` |

File names (decided, Q1): `saved_sparql_queries.json` in the project directory (like
`natural_language_query_history.json` / `data_matching.json`), `resources/sparql/demo-queries.json` in the backend.

## 3. Page layout (data-matching style)

Same frame as `data-matching-page`: `flex flex-col h-full bg-gray-50`, a header row, an optional
`mat-progress-bar`, the alert boxes (`p-3 rounded-lg bg-red-50 border border-red-200 …`), then an `aside` and a
white `section` card (`bg-white rounded-xl border border-gray-200 p-4`).

```
┌──────────────────────────────────────────────────────────────────────────────────────┐
│ SPARQL                                          [☰ Saved queries]  [Demo queries ▾]  │  header row (h1 text-xl font-semibold, mat-stroked-button)
├────────────────────┬─────────────────────────────────────────────────────────────────┤
│ DEMO QUERIES       │ Name [______________________]  Description [_______________]   │
│  · Named graphs    │ [SELECT|UPDATE]   Editing "Persons by activity" · 12 runs     │  ← state line (text-xs text-gray-500)
│  · Triples by src  │ ┌─────────────────────────────────────────────────────────────┐ │
│  · …               │ │ PREFIX rico: <…>                                            │ │  editor
│ SAVED QUERIES      │ │ SELECT …                                                    │ │
│  · recent 5        │ └─────────────────────────────────────────────────────────────┘ │
│  [All saved…]      │ helpers: [+ PREFIX] [+ Entity…] [+ Property…] [+ GRAPH] [+ LIMIT]│
│                    │ placeholders: entity [Abigael Kelele ▾]  property [rico:name ▾] │  (only when the text has {{…}})
│ ⌘↵ run · ⌘S save   │ [Clear]                         [💾 Save]  [▶ Run query]          │
│                    ├─────────────────────────────────────────────────────────────────┤
│                    │ Table | JSON   [Search ____]   124 rows · 38 ms  [CSV][JSON][TSV]│  tabs border-b-2 blue
│                    │ ┌ ?person ▲      ┌ ?name        ┌ ?count ┐                      │  sticky grid header, sortable
│                    │ │ Abigael Kelele │ "Abigael"@fr │ 3^^int │                      │  IRI = blue link + CURIE underneath
└────────────────────┴─────────────────────────────────────────────────────────────────┘
```

- **Header**: `h1` "SPARQL", `flex-1` spacer, `mat-stroked-button routerLink="/sparql/saved-queries"`
  "☰ Saved queries", and a `mat-menu` "Demo queries ▾" (also listed in the aside; the menu stays for narrow
  windows and a folded aside).
- **Aside** (`w-72`, `h2 text-xs uppercase tracking-wide text-gray-500`): the demo queries, then the 5 most
  recently run saved queries and a link to the saved queries page, then the keyboard hint line like the
  data-matching legend. **Collapsible** (decided, Q5): a `«` / `»` `.icon-action-button` at its top folds it to a
  narrow strip (`w-8`, the icon only), giving wide result tables the full width; the state is kept in
  `localStorage` (`fieldarchive.sparql.isAsideCollapsed`). The header's "Demo queries ▾" menu stays, for a folded
  aside.
- **Card, top**: name field and description as `mat-form-field appearance="outline" subscriptSizing="dynamic"`;
  the SELECT/UPDATE switch becomes a `mat-button-toggle-group` (or disappears, the kind being detected — §8.2);
  the editor is **CodeMirror 6** (decided, Q2, see §3.1);
  the *state line* says what the editor holds: "New query", "Editing saved query *X*" (text changed: "· modified"),
  "Duplicate of *X*", "From demo *Y*", "From question: …" (the existing indigo banner, restyled as this line).
- **Actions**: `mat-button` Clear, `mat-stroked-button` 💾 Save (disabled while the name is empty or nothing
  changed since the last save), `mat-flat-button color="primary"` ▶ Run query; `mat-progress-bar` under the
  card header while running, as in `matching-review-panel`.
- **Results**: the tab strip of `matching-review-panel` (`px-3 py-1.5 text-sm -mb-px border-b-2`, active
  `border-blue-600 text-blue-700 font-medium`) for *Table* / *JSON*; a search field filtering the rows client
  side; the row count and duration; export buttons. The table is the data-matching list: a CSS grid with a
  sticky `bg-white` header row, `border-b border-gray-100` rows, `hover:underline` buttons for entities with the
  IRI in `text-xs text-gray-400 truncate` beneath. UPDATE success and errors go to the snackbar
  (`snackbar-success` / `snackbar-error`); a parse error stays in a red box above the results, since it must be
  read while fixing the query.
- The slide-in animation of `SparqlPageComponent` goes (no other page has it); the template moves out of the
  inline string into `sparql-page.component.html` if it grows past ~80 lines.

### 3.1 The editor: CodeMirror 6

Decided (Q2). Packages: `@codemirror/state`, `@codemirror/view`, `@codemirror/commands`,
`@codemirror/language`, `@codemirror/autocomplete`, `@codemirror/lint`, and a SPARQL grammar
(`codemirror-lang-sparql` if it is maintained and fits Angular 19's build; otherwise a `StreamLanguage` legacy mode,
`@codemirror/legacy-modes/mode/sparql`, which exists and is enough for highlighting). Wrapped in a small
standalone component `sparql-code-editor` (`ControlValueAccessor`, so the editor keeps `[(ngModel)]="sparqlText"`),
with no CodeMirror type leaking out of it.

- Highlighting, line numbers, bracket matching, undo history, ⌘/Ctrl+Enter (run) and ⌘/Ctrl+S (save) keymaps
  emitted as outputs (`runRequested`, `saveRequested`).
- **Placeholders** `{{…}}` highlighted with a decoration (`MatchDecorator`), as chips in the text.
- **Completion**: the project's prefixes (`PREFIX` lines), CURIEs of the ontology catalog after `prefix:`
  (classes after `a`, properties elsewhere), the variables already in the text after `?`, the placeholder names
  after `{{`.
- **Errors**: RDF4J's parse error carries a line and column (`MalformedQueryException`'s message, "line 3, column
  12"): the backend adds them to the Problem Details as `line` / `column` (as `ImportException` does) and the editor
  shows a lint marker there.
- The helpers of §6 insert at the cursor through the component's `insertTextAtCursor(text)` and
  `insertPrefixDeclarations(lines)` methods.
- Dark mode is not used elsewhere: one light theme matching Tailwind's grays.
- The hand-off from the question dialog keeps setting `sparqlText`.

### 3.2 Component split

| Component | Role |
|---|---|
| `sparql-page` | Layout, aside, header, query parameters (`?savedQueryId=&mode=run|edit|duplicate`, `?demoQueryId=`) |
| `sparql-editor` | Name, description, editor, helpers, placeholders form, Save / Run; emits `selectResultReceived`, `updateApplied` |
| `sparql-code-editor` (new) | The CodeMirror 6 wrapper of §3.1 |
| `sparql-result-table` (new) | Typed rows, sort, filter, export, IRI clicks → `EntityEditorDialogService.loadOntologyCatalogThenOpenEntityEditor` |
| `query-placeholder-form` (new) | One input per placeholder: entity search (autocomplete), type / property select (ontology catalog), data source select, free text |
| `saved-queries-page` (new) | Route `/sparql/saved-queries` |
| `saved-query-overwrite-dialog` | Not needed: the shared `confirm-dialog` with `isDestructive` and the details (name, last run, run count) |

The SPARQL hand-off of the question dialog keeps working unchanged (`sparqlHandOffToSparqlPage$`), the name
field then empty and the state line "From question".

## 4. Saved queries

### 4.1 File and DTO

`<project dir>/saved_sparql_queries.json`, through `ProjectJsonFile` as `QuestionHistoryService` does:

```json
{
  "formatVersion": 1,
  "savedQueries": [
    {
      "id": "6f1c…",                      // UUID, stable across renames: the page URL and the run statistics use it
      "name": "Persons sharing an activity with Abigael",
      "description": "…",
      "sparql": "PREFIX rico: <…> SELECT …",
      "operation": "SELECT",              // SparqlOperation; UPDATE operations are saved too (Q3), the page's "Kind" column
      "placeholders": [ { "name": "entity", "kind": "ENTITY", "label": "Person", "typeIri": "…rico#Person" } ],
      "createdAt": "2026-12-19T10:12:00Z",
      "modifiedAt": "…",
      "firstRunAt": "…", "lastRunAt": "…", "runCount": 12,
      "demoQueryId": "persons-sharing-an-activity"   // origin, when duplicated from a demo; informative only
    }
  ]
}
```

`SavedQueryDto` is a record, also written to disk: it goes into `StoredShapesCompatibilityTest`.

### 4.2 Backend

`services/sparql/SavedQueryService implements BackedUpProjectFile` — so the backup and *Create a project from
backup* carry it with no change to `BackupService` (it collects every `BackedUpProjectFile` bean). Methods:
`listSavedQueries()`, `createSavedQuery(SaveQueryRequest)`, `updateSavedQuery(id, SaveQueryRequest)`,
`deleteSavedQuery(id)`, `recordSavedQueryRun(id)`; one `synchronized` lock like the question history.

Endpoints (on `SparqlController`, or a new `SavedQueryController` at `/sparql/saved-queries`):

| Method | Path | Body / answer |
|---|---|---|
| GET | `/sparql/saved-queries` | `SavedQueryDto[]` |
| POST | `/sparql/saved-queries?replaceExisting=` | `SaveQueryRequest {name, description, sparql, operation, placeholders, demoQueryId?}` → `SavedQueryDto`; **409** with extension `existingSavedQueryId` when the name is taken and `replaceExisting` is not true |
| PUT | `/sparql/saved-queries/{savedQueryId}?replaceExisting=` | same body → `SavedQueryDto`; 409 when the new name belongs to *another* saved query |
| DELETE | `/sparql/saved-queries/{savedQueryId}` | 204 |

Names are compared trimmed and ignoring case (`"Named graphs"` and `"named graphs "` are the same name). With
`replaceExisting=true` (decided, Q4, as written in the manual):

- `POST` (a new query, a demo query, a duplicate, a question hand-off) onto an existing name: the existing saved
  query is **updated in place** — same `id`, `createdAt`, `firstRunAt`, `lastRunAt`, `runCount` — with the new
  name spelling, description, text, operation and placeholders; `modifiedAt` is now. ("The same query, corrected.")
- `PUT /{S}` renaming S onto the name of another saved query T: T is deleted with its statistics, S keeps its
  own.
- Editing a saved query (name, description, text) never resets its run statistics.

`SavedQueryServiceTest` covers the three cases.

**Run statistics** (decided, Q8): a run counts for a saved query **whenever the name field holds its name**, even
with a modified, unsaved text. `SparqlRunRequest` gets an optional `savedQueryName`; `SparqlController` calls
`savedQueryService.recordRunOfSavedQueryNamed(name)` after a successful run, exactly like `questionContext`; the
service looks the name up with the same comparison as for uniqueness and does nothing when no saved query has it.
Sending the name (not an id) keeps the rule in one place, the backend, and makes it hold for a name typed by hand.
The editor sends the name field whenever it is not empty.

### 4.3 Save flow (frontend)

```
Save pressed
  ├─ editor holds saved query S (edit mode) → PUT /S
  │     └─ 409 (name of another query T) → confirm "Replace T?" → PUT /S?replaceExisting=true
  └─ otherwise (new, demo, duplicate, question) → POST
        └─ 409 → confirm-dialog "A saved query named X already exists (12 runs, last 3 Dec). Replace it?"
              → POST ?replaceExisting=true
then: the editor switches to edit mode on the answer's id, snackbar "Saved", the aside list reloads.
```

The text is saved **with its placeholders** (`{{entity}}`), not with the values filled in: a saved query
stays reusable. (A *Save with these values* option is in §8.)

### 4.4 Saved queries page

Route `/sparql/saved-queries` (`saved-queries-page`), same frame: header `← SPARQL` (`mat-button`), `h1` "Saved
queries", search field; then the white card with a `mat-table` + `matSort` (Angular Material is already there)
or the data-matching grid, columns:

| Name | Description | Kind | Runs | First run | Last run | Modified | Actions |
|---|---|---|---|---|---|---|---|

- Sort on every column but Actions; default *Last run* descending.
- Search over name, description **and the SPARQL text**; a matching text shows a one-line excerpt under the name
  with the match highlighted.
- A row click expands it (as a link's evidence in `matching-review-panel`): the full SPARQL, read-only, monospace.
- Actions (`.icon-action-button`, with tooltips): **▶ Run**, **✎ Edit**, **⧉ Duplicate**, **🗑 Delete**
  (confirm-dialog, `isDestructive`). Run / Edit / Duplicate navigate to
  `/sparql?savedQueryId=<id>&mode=run|edit|duplicate`:
  - `run`: name + text in the editor, edit mode, run at once; an UPDATE first asks for confirmation
    (`confirm-dialog`, `isDestructive`, the operation's text in the details); with placeholders the form is shown
    and the run waits for the values (decided, Q9);
  - `edit`: name + text, not run; Save updates (name and/or text);
  - `duplicate`: text only, name empty, not run; Save creates a new saved query once a name is typed.
- Footer: count, *Export all* / *Import…* (§8).

## 5. Demo queries

### 5.1 File and endpoint

`Backend/src/main/resources/sparql/demo-queries.json`, loaded once by `DemoQueryService`; `GET
/sparql/demo-queries` → `DemoQueryDto[]` (no project needed). Each entry:

```json
{
  "id": "named-graphs",
  "name": "List named graphs",
  "description": "Every graph of the project store: data sources, metadata, RiC-O, same-as.",
  "operation": "SELECT",
  "placeholders": [],
  "sparql": "SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }"
}
```

Selecting one fills the editor, sets the state line to "From demo *name*", **leaves the name field empty**
(so Save stays disabled until the user names it) and clears the results. The 3 hard-coded examples of
`SparqlEditorComponent` go.

### 5.2 Placeholders

The user's proposal is `'<entity>'`. Proposed instead **`{{entity}}`**, declared in the entry:

```json
"placeholders": [
  { "name": "entity",   "kind": "ENTITY",      "label": "Person",   "typeIri": "https://www.ica.org/standards/RiC/ontology#Person" },
  { "name": "property", "kind": "PROPERTY",    "label": "Property" },
  { "name": "source",   "kind": "DATA_SOURCE", "label": "Data source" },
  { "name": "type",     "kind": "TYPE",        "label": "Type",     "defaultIri": "https://www.ica.org/standards/RiC/ontology#Person" },
  { "name": "text",     "kind": "TEXT",        "label": "Name contains" }
]
```

Why `{{…}}`: `<entity>` is a valid relative IRI and `'<entity>'` a valid literal, so a query run with an unfilled
placeholder would silently return nothing; `{{entity}}` is a parse error, so it can never run by accident, and it
is easy to find with a regular expression. `QueryPlaceholderKind` is an enum (`ENTITY`, `TYPE`, `PROPERTY`,
`DATA_SOURCE`, `TEXT`). The substitution is done in the frontend (`shared/utils/query-placeholders.ts`, pure):
IRIs become `<…>`, a data source becomes its graph IRI `<urn:datasource:…>`, text becomes an escaped literal.
**Placeholders in the user's own queries** (decided, Q6): a user may write `{{name}}` in any query, and a saved
query stores its placeholder declarations. A placeholder found in the text (`/\{\{([A-Za-z][A-Za-z0-9_]*)\}\}/g`)
but not declared yet gets a kind from its name (`entity`, `person`, `agent`… → `ENTITY`; `property`, `predicate`
→ `PROPERTY`; `type`, `class` → `TYPE`; `source`, `dataSource`, `graph` → `DATA_SOURCE`; else `TEXT`), shown in the
placeholder form with a small kind select to correct it; the declarations saved are those of the placeholders
present in the text at save time (removed ones are dropped). Several occurrences of one name take one value.

The ENTITY input needs a search: new `GET /entities/search?searchText=&typeIri=&limit=` over
`RdfEntityService.searchEntitiesByName` (`EntitySummaryDto[]`). It also serves the *+ Entity…* helper (§6).

### 5.3 Demo queries to write

Constants used below: same-as graph `<http://cnrs.lacito/app#/context/matching>`, metadata graph
`<http://cnrs.lacito/app#/context/metadata>`, `app: <http://cnrs.lacito/app#>`. The "entity and its same-as
entities" block, used by several queries:

```sparql
{ BIND({{entity}} AS ?member) }
UNION
{ GRAPH <http://cnrs.lacito/app#/context/matching> { {{entity}} owl:sameAs ?member } }
```

The same-as entities are those of **confirmed matches only** (decided, Q10): the same-as graph holds every two IRIs
of a cluster of ACCEPTED / MANUAL (and the INFERRED they imply) links and identical IRIs, in both directions, so
this one hop finds the whole cluster. Proposed and rejected links are not used. Without any confirmed match the
second branch adds nothing and the queries work on the entity alone. `DemoQueriesTest` checks one query on a
fixture with a cluster of three IRIs, to make sure all three are found.

"Data source graphs" block (keeps out RiC-O, metadata and same-as graphs):

```sparql
GRAPH <http://cnrs.lacito/app#/context/metadata> { ?descriptor app:graph ?g ; app:shortName ?dataSourceShortName ; app:sourceType ?dataSourceKind }
```

| # | id | Name | Placeholders | Shape of the query |
|---|---|---|---|---|
| 1 | `persons-sharing-an-activity` | Persons connected to a person (and its same-as entities) through a common activity | entity (Person) | same-as block → `?member`; activities `?activity a rico:Activity` linked to `?member` by a direct property (`rico:isOrWasPerformedBy` or its inverse `rico:performsOrPerformed`, `rico:hasOrHadParticipant` / `rico:isOrWasParticipantIn`) **or** a relation (`?relation ?sourceRole ?activity ; ?targetRole ?member`, `?sourceRole rdfs:subPropertyOf* rico:relationHasSource`, same for target / `relationConnects`, through the RiC-O graph since there is no inference); same two-way pattern from `?activity` to `?otherPerson a rico:Person`; `FILTER NOT EXISTS` on `?otherPerson` being `?member` or same-as of it; `SELECT ?otherPerson ?otherPersonName (GROUP_CONCAT(DISTINCT ?activityName) AS ?commonActivities) (COUNT(DISTINCT ?activity) AS ?activityCount)` |
| 2 | `outgoing-statements-of-property-with-same-as` | Outgoing statements of an entity (and its same-as entities) for a property | entity, property | same-as block; `GRAPH ?g { ?member {{property}} ?object }` + data source block; columns `?member ?object ?dataSourceShortName` |
| 3 | `incoming-statements-of-property-with-same-as` | Incoming statements … | entity, property | idem with `?subject {{property}} ?member` |
| 4 | `outgoing-statements-of-source-property-entity` | Outgoing statements of an entity in a data source for a property | source, entity, property | `GRAPH {{source}} { {{entity}} {{property}} ?object }` |
| 5 | `incoming-statements-of-source-property-entity` | Incoming statements … | source, entity, property | `GRAPH {{source}} { ?subject {{property}} {{entity}} }` |
| 6 | `outgoing-properties-with-same-as` | Outgoing properties of an entity (and its same-as entities) | entity | same-as block; `?member ?property ?object` in data source graphs; `GROUP BY ?property` with `COUNT(*) AS ?statementCount` and `GROUP_CONCAT(DISTINCT ?dataSourceShortName)` |
| 7 | `incoming-properties-with-same-as` | Incoming properties … | entity | idem, `?subject ?property ?member` |
| 8 | `count-entities-with-property` | Count the entities having a property in an outgoing statement | property | `SELECT (COUNT(DISTINCT ?subject) AS ?entityCount) WHERE { data source block . GRAPH ?g { ?subject {{property}} ?object } }`: one total over every data source (decided, Q7) |
| 9 | `count-triples-with-property` | Count the triples having a property | property | `SELECT (COUNT(*) AS ?tripleCount)`, same pattern, one total |
| 10 | `triples-of-data-sources` | Triples of the internal and external data sources | — | data source block; `GRAPH ?g { ?s ?p ?o }`; columns `?dataSourceShortName ?dataSourceKind ?s ?p ?o`; `LIMIT 1000` |
| 11 | `named-graphs` | Named graphs | — | `SELECT DISTINCT ?g WHERE { GRAPH ?g { ?s ?p ?o } }` (as given), plus `(COUNT(*) AS ?tripleCount) … GROUP BY ?g` as a second, optional variant |
| 12 | `entities-of-type` | Entities of a type and its subtypes, with counts | type | `?subtype rdfs:subClassOf* {{type}}` (RiC-O graph) ; `?entity a ?subtype` in data source graphs; `OPTIONAL rico:name`; subqueries for `?outgoingCount` (`?entity ?p ?o`, `?p != rdf:type`), `?incomingCount` (`?s ?p ?entity`), `?relationCount` (relations whose source/target/connected is `?entity`, both forms); `ORDER BY ?name` |

Each query will be checked against the test fixtures (a `DemoQueriesTest` running every demo query with its
placeholders filled on `OpenProjectTestBase`, asserting it parses and runs) — the subproperty names of RiC-O
relations in #1 and #12 are to be verified against `rico.rdf` while writing them.

## 6. Writing helpers

A row of small `mat-stroked-button`s under the editor (or a `mat-menu` "Insert ▾" if it gets crowded):

| Helper | What it inserts |
|---|---|
| **+ PREFIX** | The missing `PREFIX` lines of the project's namespaces at the top (`GET /sparql/prefix-declarations`, `NamespacePrefixes.withGeneratedPrefixesFor` over the used namespaces + standard + configured); only those used in the text, or all (a toggle) |
| **+ Entity…** | An entity IRI at the cursor, chosen with the entity search |
| **+ Property…** / **+ Type…** | A CURIE from the ontology catalog (reusing the lists of the property selector), adding its PREFIX |
| **+ GRAPH** | `GRAPH <internal graph> { }` or the data source block of §5.3, from a small menu of data sources |
| **+ Same-as** | The same-as block of §5.3 for a chosen entity |
| **+ LIMIT 100** | Appended when absent |
| **Compact IRIs** | Rewrites full IRIs of known namespaces as CURIEs and adds their PREFIX (`shared/utils/curies.ts`) |

Keyboard: ⌘/Ctrl+Enter runs, ⌘/Ctrl+S saves (the hint goes in the aside).

## 7. Typed SELECT results, table and exports

Today `/sparql/select` answers `List<Map<String,String>>`: an IRI and a literal look the same, so no cell can
be made clickable reliably. New answer (only `sparql-editor` reads it today):

```java
record SparqlSelectResultDto(List<String> columnNames, List<Map<String, SparqlResultCellDto>> rows,
                             boolean isTruncated, long durationInMilliseconds) {}
record SparqlResultCellDto(ValueKind valueKind,      // IRI / LITERAL / OTHER (blank node), the existing enum
                           String value,
                           String datatypeIri,        // literals, null for plain strings
                           String language,
                           String displayName) {}     // IRIs: RdfEntityService.nameOrEmptyOf, one query for all distinct IRIs
```

- Row cap: 10 000 rows (`fieldarchive.sparql.max-result-rows`), `isTruncated` shown as in data-matching ("10 000
  of more shown — add a LIMIT").
- Cells: IRI → `hover:underline` button with the display name (or the CURIE when none), the CURIE in grey under
  it; a click opens the entity editor dialog; IRIs of the ontology (classes, properties) are not entities: they
  show as CURIEs, not clickable (an IRI is clickable when it has a statement as subject in a data source graph —
  computed with the display names). Literals: value + datatype chip (`xsd:int`, `@fr`) in grey.
- Sort by column (numbers sorted as numbers when the datatype is numeric), filter text over every cell.
- **Exports**: CSV (RFC 4180, one column per variable, the raw value), TSV, JSON (W3C SPARQL 1.1 Query Results
  JSON, `application/sparql-results+json`, so it opens in other tools), through `window.electronAPI.saveFile`
  with a `SavedFileType`, else a Blob download in a plain browser. The file name: the saved query name, else
  `sparql-results`, plus the date. The export is built in the frontend from the rows received (a truncated result
  says so in the confirmation).
- *Copy* in a cell's context (copy the IRI).

## 8. Suggested additions

Ranked by usefulness for the effort, to accept or drop:

1. ~~Syntax-highlighted editor~~ — accepted, now §3.1.
2. **Detect SELECT/UPDATE** from the text (`SparqlService.parseSparqlOperation` already classifies; a
   `/sparql/run` endpoint, or a cheap regex in the frontend), removing the switch.
3. **UPDATE report**: `runSparqlUpdate` already listens to the added/removed statements; answer
   `SparqlUpdateResultDto {addedStatementCount, removedStatementCount, touchedSubjectIris}` and show it in the
   snackbar, with the touched entities clickable. An UPDATE in a saved query asks for confirmation before *Run*
   from the saved queries page.
4. **Recent runs** (unsaved): the last 20 texts run, kept in `localStorage`, in the aside, so a query is never
   lost before being named.
5. **Unsaved changes guard**: leaving the page (or loading a demo / saved query) with a modified named query asks
   first (`canDeactivate`, as `/data-matching/settings`).
6. **Export / import of saved queries** as JSON, to share them between projects or colleagues (import: merge,
   a name clash asks as Save does).
7. **Save from the question dialog**: "Save as query" in `nl-query-dialog`, the question as description.
8. **Saved queries as placeholders' presets**: *Save with these values* stores the filled text as a separate
   saved query (e.g. "Persons sharing an activity with Abigael").
9. **Result as entity list**: when a column holds only entity IRIs, *Open as list* shows them in the entities
   page `entity-list` (selection by IRI set).
10. **Timing and limits**: the duration in the result header, a *Cancel* button for a long query (the backend
    has a time limit, `SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS`; a cancel needs a request id, as translations do).
11. **Tags or folders** on saved queries, a filter by tag on the page — only if the lists grow long.

## 9. Decisions (2026-12-19)

| # | Question | Decision |
|---|---|---|
| 1 | File names | `saved_sparql_queries.json` (project directory), `resources/sparql/demo-queries.json` (backend) |
| 2 | Editor | CodeMirror 6 (§3.1) |
| 3 | UPDATE queries | Saved and listed with the SELECTs, a *Kind* column; *Run* from the saved queries page asks for confirmation |
| 4 | Replacing a same-name query / run statistics | As proposed (§4.2); user-facing rules written in `Doc/Manual.md`, *Saved queries* |
| 5 | Layout | Two columns, collapsible aside (§3) |
| 6 | Placeholders | `{{name}}`; also in the user's own saved queries (§5.2) |
| 7 | Counts by data source | One total (§5.3, #8 and #9) |
| 8 | Which run counts | Every run while the name field holds the saved query's name (§4.2) |
| 9 | Run with placeholders from the saved queries page | Show the form and wait |
| 10 | "Same as" scope | Confirmed matches only: the same-as graph, one hop (below) |

### Q10: which matches count as "same as" in the demo queries — decided: (a)

Several demo queries say "a given entity **and all its 'same as' entities**". The plan reads those from the
**same-as graph** (`<http://cnrs.lacito/app#/context/matching>`), with one triple pattern:
`{{entity}} owl:sameAs ?member`. That graph is not written by the user: the data matching rewrites it from
`data_matching.json` after every link change. It contains `owl:sameAs`, in both directions, between every two
IRIs of a *cluster*, and a cluster is built only from **confirmed** links (status ACCEPTED or MANUAL, plus the
INFERRED ones they imply) and identical IRIs met in two sources.

So the question is: when you ask for "Abigael and her same-as entities", which matches should be included?

- **(a) Confirmed matches only** — what the same-as graph holds. A *proposed* match (found by a matching run,
  not reviewed yet) is ignored, and so is a *rejected* one. Simple and fast (one triple pattern, pure SPARQL),
  and the result agrees with the "Same as" chips of the entity editor. This is the plan's current choice.
- **(b) Confirmed and proposed matches** — would also show what the matching *suggests*. But proposed links are
  not in the store at all (only in `data_matching.json`), so the queries could not see them without a new graph of
  proposals, written like the same-as graph; and results would mix certain and uncertain identities.

Note also: because the same-as graph links *every* two members of a cluster (not only the matched pairs), a
single hop finds all of them; the queries need no `owl:sameAs+` path. And the graph exists only once a matching
has been confirmed: in a project without any data matching, the "same as" part simply adds nothing.

**Decided: (a)**, confirmed matches only. The demo queries read the same-as graph with the block of §5.3 and
nothing else: no `owl:sameAs+` path, no read of `data_matching.json`, no graph of proposals. Each demo query
whose name says "and all its 'same as' entities" says in its description: "Same-as entities are those of
confirmed matches (data matching page)."

## 10. Steps

1. Backend: `SparqlSelectResultDto` (typed cells, display names, cap) + frontend table component; exports.
2. Backend: `DemoQueryService`, `demo-queries.json`, `DemoQueriesTest`; `GET /entities/search`; frontend demo
   menu, placeholders utils and form.
3. Backend: `SavedQueryService` (`BackedUpProjectFile`), endpoints, `savedQueryName` in `SparqlRunRequest`,
   `SavedQueryServiceTest` (replacement and statistics rules of the manual), `StoredShapesCompatibilityTest` case,
   backup round-trip test; frontend save flow, state line.
4. Frontend: `saved-queries-page`, route, run/edit/duplicate through query parameters.
5. `sparql-code-editor` (CodeMirror 6, §3.1; parse error `line` / `column` in the Problem Details), helpers
   (`/sparql/prefix-declarations`, insert menu), collapsible aside, restyle pass, removal of the slide-in and the
   hard-coded examples.
6. Docs: `GLOSSARY.md` (§2), `CLAUDE.md` (endpoints, routes, backed-up files), `Doc/Manual.md` (the *Saved queries*
   and *Demo queries* sections are already written; add the result table, exports and helpers).
