# Entity editor: the triples having the entity as object (incoming statements section)

Status: implemented (2026-12-18). Differences with the proposal below: §4.1, the read of a closed project's
properties keeps `new NativeStore(dir)` (RDF4J keeps the indexes of a store opened without any), and
`IncomingPropertyDto` also has `internalStatementCount` and `externalDataSourceShortNames` (exact counts for the
delete confirmation of §5.5, whatever page is loaded).

## 1. The need

The entity editor shows, per ontology tab, the statements whose **subject** is the displayed entity. The
statements whose **object** is the displayed entity are invisible: on an Activity the agents of
`rico:isOrWasPerformedBy` are listed, but on the Agent nothing says in which activities it took part, short of a
SPARQL query. Only one case is covered today, and only in part: the relations of which the entity is the
*target* (read-only relation rows, in "Other properties").

The plan adds a read-only area under the existing white card of each ontology tab, before the *Delete entity*
button, titled **"Triples having the entity as object"**, listing those statements and the target-side relation
rows, which move there.

## 2. Name

The user's working name was *entity-object-of-property section*. Proposed instead: **incoming statements
section** (`incoming-statements-section`, `IncomingStatement…` in the code), because:

- "incoming" is the usual word of RDF tools and graph databases for the edges pointing to a node (TopBraid's
  "incoming references", Wikidata's "What links here"), and it pairs naturally with the existing outgoing view;
- "statement" is RDF4J's word (`Statement`, `getStatements(null, null, entity)`) and the glossary's synonym of
  *triple*; an *incoming statement* is exactly a triple whose object is the displayed entity, wherever it is
  displayed;
- it is short enough for every derived name (`IncomingStatementDto`, `incomingStatementsByNamespace`,
  `incoming-property-row`), where "entity-object-of-property" would give `EntityObjectOfPropertyStatementDto`.

The UI title stays the user's: "Triples having the entity as object". The glossary entry (added with this plan)
gives both names. If the original name is preferred, only the glossary entry and this plan change.

## 3. What is listed: the RDF rules

An incoming statement is a statement `?subject ?predicate <displayed entity>` that:

1. **is in a data source graph** — the internal graph or an external source graph, as listed by the data source
   descriptors of the metadata graph. This excludes, without a special case each, the same-as graph (already
   shown as *Same as* in the header), the metadata graph, the project property graph, the RiC-O graph (an entity
   is never the object of ontology axioms, but a type entity could be), and any stray graph or the default graph.
2. **has an IRI or a blank-node subject other than the displayed entity** — a self statement `A p A` is already
   shown among the outgoing statements. This also drops the reflexive role statements of relation classes
   (`rel rico:performanceRelation_role rel`).
3. **is not shown elsewhere in another form**:
   - `rdf:type`: the displayed entity used as a class is not a connection (and a class may have thousands of
     instances); the TypeNavigator is the place for that;
   - the relation wiring properties `rico:relationHasSource` / `relationHasTarget` / `relationConnects`: these are
     the relations, shown as relation rows (source and connected side in the main card, target side in the new
     section);
   - the inverse wiring properties `rico:thingIsSourceOfRelation` / `thingIsTargetOfRelation` /
     `thingIsConnectedToRelation`: when the displayed entity is a relation entity, they are already read as values
     of the forward property (`addRelationWiringAssertedFromLinkedEntities`);
   - more generally every *relation-valued property* (`OntologyService.isRelationValuedProperty`), which the editor
     never shows.

Everything else is listed, including statements in the inverse direction of an outgoing one
(`Activity rico:isOrWasPerformedBy Agent` and `Agent rico:performsOrPerformed Activity`) and both directions of
a symmetric property: they are distinct triples, possibly in different sources. Such a duplicate is **marked**
(§5), not hidden: hiding it would misrepresent what is stored, and the user needs to see it to clean it up.

The exclusions are one named set, `IncomingStatementFilter` (or constants in `RelationLinks` /
`RicoRelationTerms`), not a scatter of `if`s, so that the next excluded predicate is one line.

## 4. Backend

### 4.1 Performance first: an object index on the project store

The project stores are created with `new NativeStore(storeDirectory)`, i.e. the default triple indexes
`spoc,posc`. A pattern with only the object bound, `getStatements(null, null, entity)`, has no index and scans
the whole store. That pattern is already used (`RelationLinks.hasStatementOutsideInternalGraph`, and
`deleteEntityFromInternalSource`'s `remove(null, null, entity, internalGraph)`); this section would run it at
every entity shown.

- Add `ospc`: a constant `PROJECT_STORE_TRIPLE_INDEXES = "spoc,posc,ospc"` (in `ProjectService` or a small
  `core/ProjectStoreSettings`), passed to **every** `new NativeStore(...)` of a project store: 
  `createProjectStoreRepository` and the read of a closed project's properties (`ProjectService`, around line
  502), plus any store created by the backup restore. A site left with the default would make RDF4J drop the
  index again at the next open of that project.
- RDF4J rebuilds the indexes of an existing store when the index specification changes, once, at open. Log it
  at INFO ("Building the object index of project X") since it can take some seconds on a large store.
- Test: a store opened with the old specification, then with the new one, keeps its statements.

### 4.2 Service and endpoint

`services/IncomingStatementService` (new; `RdfEntityService` is already large), using `DataSourceService`
(data source graphs, graph → short name), `OntologyService` (property definitions, inverses, symmetry,
relation-valued properties) and the display name of `RdfEntityService` (`displayNameOf`, made accessible, or moved
into a small `EntityNames` helper shared by both).

```
GET /entities/by-iri/incoming-statements?iri=<entity IRI>[&predicateIri=<IRI>&offset=0&limit=20]
```

- Without `predicateIri`: every incoming property, each with its first `limit` statements (default 20) and its
  total count. With `predicateIri`: that property only, from `offset` (the "Show more" of a long list).
- 404 when the entity has no statement as subject **or** as object (an entity known only as an object, e.g. a
  place imported as a bare IRI, must be openable: see §8).
- Read-only, no transaction, no event.

DTOs (records, per the HTTP contract):

```java
/** The statements whose object is one entity, grouped by predicate. */
record IncomingStatementsDto(String entityIri, List<IncomingPropertyDto> incomingProperties) {}

/**
 * @param propertyDefinition the definition of the predicate (null outside the DefinedOntologies)
 * @param inversePropertyIri the owl:inverseOf of the predicate in its ontology, null when none
 * @param statementCount     every incoming statement of this predicate, even those not in this page
 */
record IncomingPropertyDto(String predicateIri, OntologyPropertyDto propertyDefinition, String inversePropertyIri,
                           int statementCount, List<IncomingStatementDto> statements) {}

/**
 * @param subjectIri            the subject's IRI; null for a blank node
 * @param subjectDisplayName    displayNameOf the subject (name, relation display name, fallbacks)
 * @param isAlsoStatedFromEntity the store also has <entity> <inverse or symmetric predicate> <subject>
 */
record IncomingStatementDto(String subjectIri, String subjectDisplayName, List<String> subjectTypeIris,
                            DataSourceKind dataSourceKind, String dataSourceShortName, boolean isAlsoStatedFromEntity) {}
```

- One `IncomingStatementDto` per (subject, data source kind), as the outgoing values are deduplicated: the same
  statement in two external sources is listed once per kind, with the first source's short name (as
  `readEntity` does).
- `subjectTypeIris` lets the frontend show a discreet type hint ("Activity") next to the subject, useful when one
  predicate gathers subjects of several types (`rico:isAssociatedWith`).
- Order: properties by label (the frontend reorders per tab anyway); statements internal first, then by display
  name. Names are computed for every subject of a property before paging, so that pages are stable; this costs
  one `spoc` lookup per subject and stays well under the page load for thousands of subjects (to be checked on
  the matching fixture).

### 4.3 Inverse properties in the ontology model

`OntologySchemaExtractor` does not read `owl:inverseOf` (only `RicoDigestService` does, for the agents). Add it
once: `OntologyService.inversePropertyIriOf(propertyIri)` (both directions of `owl:inverseOf`, for every
DefinedOntology), and an `inversePropertyIri` field on `OntologyPropertyDto` so that the catalog carries it too.
It is what lets the section read in the direction of the displayed entity (§5) and computes
`isAlsoStatedFromEntity`. RiC-O declares an inverse for nearly every object property.

### 4.4 Unchanged

`EntityDto.relations` keeps the target-side relations: the frontend moves their rows, the backend reads them as
today. Keeping the incoming statements out of `EntityDto` is deliberate: `PUT /entities/by-iri` answers a fresh
`getEntity` after every save, and a save of the displayed entity never changes its incoming statements.

## 5. Frontend

### 5.1 Layout (per ontology tab)

```
┌ white card (unchanged): Name, Main properties, Other properties, + Add property ┐
└─────────────────────────────────────────────────────────────────────────────────┘
┌ Triples having the entity as object                                         12  ┐
│ performs or performed      ● Recording session 3          Activity              │
│ ← is or was performed by   ● Elicitation, 1998-03-02 ↔   Activity   [corpusA]  │
│                            Show 18 more                                         │
│ ────────────────────────────────────────────────────────────────────────────── │
│ is creator of              ● Photo 001                    Record                │
│ ← has creator                                                                   │
│ ────────────────────────────────────────────────────────────────────────────── │
│ performs or performed      ● Elicitation → Abigael Kelele                  ↗    │
│ relation                                                                        │
└─────────────────────────────────────────────────────────────────────────────────┘
                                                                  [Delete entity]
```

- Same container as the card above (`bg-white rounded-xl border border-gray-200 px-4 pt-2 pb-4`, `mt-4`), the
  same two-column grid as `property-row` (`grid-cols-[12rem_1fr]`, rows separated by `border-t border-gray-100`),
  so that both areas read as one family. Title as a `section-label`-styled heading with the count on the right.
- **Reading direction.** The outgoing rows read from the displayed entity ("has creator: X"); the incoming rows
  do too: the label column shows the **inverse property's label** when the ontology has one
  ("performs or performed"), with the predicate actually stored under it in grey, prefixed by ←
  ("← is or was performed by"), and the predicate IRI as tooltip. Without an inverse, the stored predicate's label
  alone with ← ("← has subject"). This is how the target-side relation rows are already labelled (inverse
  equivalent property), so the whole section reads consistently, and it never pretends a triple exists in the
  other direction: the grey line names what is stored.
- **Values**: one bullet per subject, its display name as a link (`text-blue-700 hover:underline`, as the linked
  entities of the outgoing rows) that calls the editor's `navigateToEntity` (so pending literal edits are saved
  first, and *Back* returns), a discreet type hint (local name of its main type, `text-xs text-gray-400`), and the
  `source-badge` when the statement is external. A blank-node subject is shown as an italic, non-clickable
  "anonymous node".
- **↔ marker** on a statement also stated from the displayed entity, tooltip "Also stated on this entity as
  «performs or performed»".
- **No edit control** of any kind: no datatype chip, no delete, no ⇄, no "Add a value…".
- **Long lists**: the first 20 subjects, then "Show N more" (next page of that property, appended).
- **Relation rows of the target side** come last in the section, reusing `relation-row` in its existing read-only
  mode, unchanged (label after the inverse equivalent property, "relation" tag, sources as links, ↗ to open the
  relation entity).
- **States**: the section is fetched separately from the entity; while it loads, a one-line "Loading…" in the
  section (the card above is already usable); on error, the message of `backendErrorMessageOf` in the section;
  when empty, the section stays, with one italic line "No other entity points to this one in this ontology." (it
  tells the user the feature exists and that the absence is real, not a missing query).
- **Tab label**: next to the existing count of properties with a value, a grey `←N` when the tab has incoming
  statements, so that a connection in a non-selected tab is not missed.

### 5.2 Which tab

As for the outgoing properties, an incoming statement goes to the tab of the ontology of its **predicate**
(`isIriInNamespace`); a target-side relation row goes to the tab of its relation class, as today. A predicate of
no DefinedOntology goes to the *Unknown ontologies* tab (§5.4), in both directions.

### 5.3 Code

- `models/entity.model.ts`: `IncomingStatements`, `IncomingProperty`, `IncomingStatement` (DTO field names).
- `EntityHttpService.getIncomingStatementsOfEntity(entityIri, page?: { predicateIri, offset, limit })`.
- `components/entity-editor-dialog/incoming-statement-rows.ts` (pure functions, with a spec), like
  `relation-rows.ts`: `buildIncomingStatementRowsByNamespace(incomingStatements, ontologyCatalog)` →
  `Record<namespace or UNKNOWN_ONTOLOGIES_TAB_KEY, IncomingPropertyRow[]>` with, per row, the label, the stored
  predicate's label, the statements and the remaining count; the label rules of §5.1
  (`incomingPropertyLabelOf`, next to `relationRowLabelOf` in `shared/utils/relation-classes.ts` or in a new
  `shared/utils/property-labels.ts` if the label helpers deserve their own file).
- `relation-rows.ts`: `RelationRowsOfTab` gets `targetRelationRows`; `buildRelationRows` puts the `TARGET`
  rows there instead of `otherRelationRows`, and the sort by `isReadOnly` goes away. The "No other property."
  test of the template no longer counts them.
- `components/entity-editor-dialog/incoming-property-row/` (`IncomingPropertyRowComponent`, part of a page, no
  suffix rule): label column, bullets, ↔, badges, "Show N more" (emits `morePageRequested`), emits
  `entityNavigationRequested`. A separate component rather than a read-only mode of `property-row`, which is
  editing logic through and through.
- `entity-editor-dialog.component`: `incomingStatementRowsByNamespace`, loaded with the displayed entity
  (initial load, `navigateToEntity`, *Back*, `reloadDisplayedEntity` — so after a relation creation, deletion or
  switch, and after a SPARQL update), **not** after `saveDisplayedEntityToInternalSource`. Responses for an
  entity no longer displayed are discarded (`switchMap` on the displayed IRI, or a comparison of the IRI). The
  template block goes between the card and the danger zone.

### 5.4 The *Unknown ontologies* tab

Today an outgoing statement whose predicate belongs to no DefinedOntology (`rdfs:label`, `dcterms:title`,
`owl:sameAs` stated in a source, a UsedOnlyOntology of an import) is shown in no tab at all. With this plan:

- **When.** The editor shows a last tab, **"Unknown ontologies"**, when the displayed entity has at least one
  outgoing or incoming statement whose predicate is in no DefinedOntology namespace (excluding the statements left
  out in §3). Otherwise the tab is absent. Since the bookkeeping triples are included (see below), every
  internal entity has this tab.
- **Content**, laid out like the other tabs:
  1. the white card with the **outgoing** statements, one row per predicate, sorted by CURIE; no name field, no
     main properties, no "+ Add property" (nothing is known of these properties: neither domain, range nor
     cardinality);
  2. the incoming statements section, as in §5.1, for the incoming statements of these predicates;
  3. the *Delete entity* button, as in every tab.
- **Labels.** No ontology gives a label: the row label is the predicate's CURIE when its namespace has a standard
  prefix (`compactIri`: `rdfs:label`, `dcterms:title`), else its local name, with the full IRI as tooltip and, in
  grey under it, the namespace. For an incoming row, ← and the CURIE; no inverse is known.
- **Delete only.** Each value of an outgoing row is shown as it is shown elsewhere (a linked entity as a link that
  opens it; a literal with its datatype chip, read-only) and, when it is internal, with the usual × at its right,
  which deletes it after the usual confirmation (`confirmAndDeleteValue`) and saves the entity. No edit in place,
  no datatype choice, no "Add a value…", no "Create", no ⇄. An external value has its source badge and no ×.
- **Bookkeeping triples** (`dcterms:created`, `dcterms:modified`) are **included**, for now, like every other
  triple whose predicate is in no DefinedOntology: listed, and internal values deletable with ×. No filtering
  of them in this tab. What a deletion does, given the current backend (`InternalDataBookkeeping`,
  `replaceInternalPartOfEntity`):
  - deleting `dcterms:modified` saves the entity, and that save writes a new `dcterms:modified` (the time of the
    deletion): the row shows the new date after the reload;
  - deleting `dcterms:created` removes it for good: the backend only writes it when an entity first gets
    statements in the internal graph.
  This plan only records these effects; it does not change them.
- **Tab label**: "Unknown ontologies", with the same counts as the other tabs (properties with a value, `←N`).

Code:

- `property-sheet.ts`: `buildPropertySheets` puts every property of no catalog namespace (bookkeeping included) in
  a sheet under the key `UNKNOWN_ONTOLOGIES_TAB_KEY` (a constant that cannot collide with a namespace, e.g.
  `'urn:fieldarchive:unknown-ontologies'`), in `otherProperties` only.
- `property-row`: a new input `isDeleteOnly` (the values are shown, internal ones with their ×; every edit
  and add control hidden; a literal is not put in edit mode by a click). If the flags of `property-row` grow
  further, a small `delete-only-property-row` component is the alternative; to decide on reading the component.
- `entity-editor-dialog`: the tabs are the catalog's, RiC-O first, then the unknown-ontologies tab when it has
  rows (a list of tab keys built with the sheets, replacing the `ontologyCatalog | keyvalue` of the template, and
  used by `onOntologyTabSelected` to map an index to a tab — no range candidates to preload for that tab).
- Deletion goes through the existing PUT: `EditableEntity.replaceInternalPartRequest` already sends every
  property of the entity, whatever its namespace, so the remaining internal values of the predicate are written
  back and the deleted one is gone. `replaceInternalPartOfEntity` accepts any predicate IRI.

### 5.5 Delete confirmation

The *Delete entity* confirmation (`confirmAndDeleteDisplayedEntity`) says what happens to the incoming
statements, from the counts already loaded for the section (all tabs, with their data source):

- internal ones: "3 statements of other entities pointing to it in the internal data source are deleted with it."
- external ones: "2 statements of the external data sources (corpusA) still point to it: they are not changed."
- and, when the entity has outgoing statements in external sources, "Its statements in the external data sources
  (corpusA) are kept." (deleting only ever removes the internal part).

The details list the internal subjects (first five names, then "and N more"). When the incoming statements are
not loaded yet (or failed), the confirmation says nothing about them rather than a wrong count; the backend
behaviour is unchanged.

## 6. Tests and documentation

- Backend `IncomingStatementServiceTest` (`OpenProjectTestBase`): an incoming statement in the internal graph and
  in an external one (kind, short name); same-as, metadata and RiC-O graphs ignored; `rdf:type`, wiring,
  inverse wiring, relation-valued and self statements ignored; `isAlsoStatedFromEntity` for an inverse pair and a
  symmetric property; blank-node subject; paging (`statementCount`, `offset`); an entity known only as an object
  is found. `OntologyServiceTest`: `inversePropertyIriOf` both ways. The store index test of §4.1.
- Frontend: `incoming-statement-rows.spec.ts` (tab assignment, unknown ontologies, labels with and without
  inverse); `property-sheet.spec.ts` (properties of no namespace in the unknown-ontologies sheet, `dcterms:created`
  and `dcterms:modified` included); `relation-rows.spec.ts` updated for `targetRelationRows`.
- Backend: a test that `PUT /entities/by-iri` with a `dcterms:title` property of fewer values deletes the missing
  internal one (the deletion of §5.4).
- Manual check: an Agent of a lameta import shows its sessions; a target of a PerformanceRelation shows the
  relation in the new section only; clicking a subject opens it and *Back* returns; an entity with an
  `rdfs:label` shows the *Unknown ontologies* tab, its internal value can be deleted with ×, an external one cannot;
  an internal entity shows its `dcterms:created` and `dcterms:modified` there; an external entity with only RiC-O
  values has no such tab; the delete confirmation gives the incoming counts.
- Docs: `GLOSSARY.md` (*Incoming statements section* and *Unknown ontologies tab*, added with this plan;
  *Relation row* and *Ontology tab* updated), `CLAUDE.md` (endpoint table, `entity-editor-dialog` paragraph, the
  store indexes), `Doc/Manual.md` (the entity editor section).

## 7. Improvements left for later

The delete confirmation (§5.5) and the *Unknown ontologies* tab (§5.4), first suggested here, are now part of
the delivery. The others are **for later**:

1. **Later — "Open in the SPARQL editor"** on a property with many subjects: the SPARQL hand-off
   (`sparqlHandOffToSparqlPage$`) of `SELECT ?subject ?graph WHERE { GRAPH ?graph { ?subject <p> <iri> } }`, to
   sort, filter or export the list.
2. **Later — adding an incoming link from the object side** ("+ Add an activity performed by this agent"):
   writes `activity rico:isOrWasPerformedBy agent` in the internal graph (the forward direction, as stored by the
   activity's page); only for an internal subject. Same for ⇄ on target-side relations.
3. **Later — the statements of the *same as* entities.** The editor shows one IRI (stated in any number of
   sources), never the statements of the IRIs matched with it, in either direction: the *Same as* chips only
   navigate to them. Showing the cluster (outgoing and incoming statements of every matched IRI, badged by source)
   is a change of what "the displayed entity" means, to be decided for both directions at once, not for the
   incoming statements alone.

## 8. Open points

- An entity that is only ever an object (a place IRI imported without description) is refused by
  `GET /entities/by-iri` (404, no statement as subject), so its incoming statements cannot be reached through the
  editor. Accepting it in `getEntity` (an empty entity whose `isEditable` is false) would make every link
  clickable; to decide with this plan or separately.
- Phasing: (1) store index + `inversePropertyIriOf`; (2) service, endpoint, tests; (3) frontend section and the
  move of the target relation rows; (4) the *Unknown ontologies* tab; (5) the delete confirmation; (6) docs.
  Phases 1 and 2 are independent of the UI and can be merged first; phase 4 only needs phase 3 for its incoming
  part.
