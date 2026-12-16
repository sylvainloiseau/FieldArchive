# Relation entities in the entity editor

RiC-O lets two entities be linked either by a direct object property (`rico:isOrWasPerformedBy`
from an Activity to an Agent) or through an entity of a *relation class* (`rico:PerformanceRelation`,
with `rico:relationHasSource` the Activity and `rico:relationHasTarget` the Agent). The relation entity
can carry more statements (a role, dates, a context, a certainty), like an RDF-star annotation.

Today the editor offers no help for that: a user must create an unnamed entity of the relation class,
then wire it by hand from the relation's side. This plan makes a relation look and behave like an
*enhanced property* of the entity: the relation class's name replaces the property name, and each
relation entity is a small sub-form under its own bullet.

## 0. Decisions (2026-12-15)

| Question | Decision |
|---|---|
| What the **target** entity's page shows | A **read-only list**, named after the inverse direction (RiC-O's inverse property label, e.g. "performs or performed"), one bullet per relation: its source as a link, and a link to open the relation. |
| **Connecting relations** (`rico:relationConnects`: KnowingRelation, SiblingRelation, SpouseRelation…) | **Included from the start**, with the same sub-form; "connected with" instead of "target", shown and editable on every connected entity's page. |
| The **direct property** equivalent to a relation class (`isOrWasPerformedBy` ↔ `PerformanceRelation`) | **Both rows are shown**, the relation row right after its direct property. |
| **Configuration keys** | **Normalised**: `mainRelations` → `{ "PerformanceRelation": { "mainProperties": [...], "label": "…" } }`. `label` is optional; `domain` / `range` are dropped (read from RiC-O). |
| TypeNavigator *Relation types* section (2026-12-15) | Also lists the **used** relation classes that are not configured (§3.6). |
| Deleting an entity (2026-12-15) | Also deletes the **internal relation entities** it is the source or target of (§3.7). |

**Switching between a direct link and a relation (2026-12-16), §3.2:**

| Question | Decision |
|---|---|
| Buttons | Two, both ways: **turn a direct link into a relation**, and **turn a relation into direct links**. |
| Inverse direct properties (`Agent performsOrPerformed Activity`) | They get the button too. The **object becomes the source** (the Activity), so the relation keeps the orientation RiC-O requires. |
| Connecting relation → direct links | **One triple per pair** of connected entities when the direct property is symmetric (3 for three siblings), two (one each way) when it is not. |
| Losing the relation's other values | A confirmation lists them. Cancelling changes nothing. |
| Symmetry | Extracted at startup for **every property** (`owl:SymmetricProperty`), in every ontology, and not for relation classes. |

## Status (2026-12-16): implemented, phases 0 to 8

On branch `relation-entities`. Backend: 116 unit tests (`RelationClassExtractorTest`, `OntologyServiceTest`,
`RelationEntityServiceTest` new or extended); frontend: 33 specs (`editable-entity`, `property-sheet`, `relation-rows`,
`relation-classes` new). Checked in the Electron harness on a scratch backend (port 8090): every scenario of §7, plus
the inverse switch and an imported relation.

Deviations from the plan below:

- **A fifth catalog field**, `relationValuedPropertyIris`: the backend says which properties are relation-valued (it
  knows `rico:Relation` and its subclasses), rather than each client working it out.
- **`isSymmetric` came in phase 0**, with the other schema reading.
- **`to-direct-links` answers `directLinks`**, each with `isAlreadyPresent`, rather than `directLinksToWrite` without
  the links already present: the confirmation can then name the link even when it already exists.
- **Definitions for the entity's types**: a row takes the (property, domain) definition of the entity's own types
  first (`propertyDefinitionForEntity`), which is what gives the target line its range. Main property rows of ordinary
  entities may get a narrower range or cardinality than before, when the ontology restricts it for their type.
- **Target line**: choosing an entity *replaces* the target ("Change the target…"); on a relation with external
  statements the target line has no drop-down. On a relation entity's own page, the source and target rows replace too.
- **`mainRelations` content**: PerformanceRelation (`relationCertainty`, `relationHasContext`), CreationRelation
  (`creationWithRole`), SiblingRelation and SpouseRelation (none). Open point 8.1 (the properties wanted) is still open.
- **Bundle**: +29 kB (the plan guessed 10–15 kB); the budget warning goes from ~483 kB to ~513 kB over.
- **The editor** went from ~1360 to ~600 lines (the plan guessed ~700).

## 1. What RiC-O 1.0.1 says (read in `rico.rdf`)

**48 classes** are subclasses of `rico:Relation`, transitively. A script read them all; the facts below
hold for every one of them.

- **Source and target types** are `owl:Restriction`s in `rdfs:subClassOf`. Each has `owl:onProperty`
  `relationHasSource` or `relationHasTarget`, `owl:minQualifiedCardinality 1`, and an `owl:onClass`:
  ```
  PerformanceRelation ⊑ relationHasSource min 1 Activity
                      ⊑ relationHasTarget min 1 Agent
  ```
  - `owl:onClass` is sometimes an `owl:unionOf`. For example, CreationRelation's source is Record Resource ∪ Instantiation.
  - Every class that has a source or target restriction declares it **itself**, so in RiC-O 1.0.1 no lookup through superclasses is needed. The extractor still does that lookup, so that a later RiC-O version which leaves the restriction to a superclass keeps working.
- **There are three shapes:**
  - **36 directed classes** have a source and a target.
  - **11 connecting classes** have neither. They have `relationConnects min 2 <Class>` instead: AgentToAgent, Correspondence, Family, FunctionalEquivalence, InstantiationToInstantiation, Knowing, RecordResourceGenetic, RecordResourceToRecordResource, Sibling, Spouse and Work relations.
  - **`rico:Relation` itself** has no restriction at all. It is never offered, but it can be opened as an ordinary entity.
- `relationHasSource` and `relationHasTarget` are `rdfs:subPropertyOf relationConnects`. Their inverses are `thingIsSourceOfRelation`, `thingIsTargetOfRelation` and `thingIsConnectedToRelation`.
- **Role properties** ("rolification"):
  - Each class is `owl:equivalentClass` to `[ owl:onProperty X_role ; owl:hasSelf true ]`, where `X_role` is an `owl:ReflexiveProperty` whose domain and range are the class itself.
  - These properties are reasoning machinery; a user should never see them.
- **The equivalent direct property** is given by an `owl:propertyChainAxiom` on the direct property:
  ```
  isOrWasPerformedBy ≡ thingIsSourceOfRelation ∘ performanceRelation_role ∘ relationHasTarget
  performsOrPerformed ≡ thingIsTargetOfRelation ∘ performanceRelation_role ∘ relationHasSource
  ```
  - The first chain gives the *equivalent property* (source → target). The second gives the *inverse equivalent property* (target → source), whose label names the read-only rows of §3.3.
  - Connecting classes have one chain: for example `knows`, through `thingIsConnectedToRelation` and `relationConnects`.
- **Every relation class has a direct property**, and each direct property belongs to exactly one class (one chain):
  - the 36 directed classes have two each, a forward one and its inverse (`owl:inverseOf`). **None is symmetric**; `hasDescendant` / `hasAncestor` and `precedesInTime` / `followsInTime` are transitive;
  - the 11 connecting classes have one each, and **all 11 are `owl:SymmetricProperty`**: `isAgentAssociatedWithAgent`, `hasOrHadCorrespondent`, `hasFamilyAssociationWith`, `isFunctionallyEquivalentTo`, `isInstantiationAssociatedWithInstantiation`, `knows`, `hasGeneticLinkToRecordResource`, `isRecordResourceAssociatedWithRecordResource`, `hasSibling`, `hasOrHadSpouse`, `hasOrHadWorkRelationWith`;
  - so **no connecting class has a non-symmetric direct property**, and **no relation class lacks a direct property**. (`rico:Relation` itself has `isRelatedTo`, symmetric, but it is never offered.)

  The code still handles both cases (a later RiC-O version, or another ontology), but in RiC-O 1.0.1 the switching buttons are offered on every relation class, and turning a connecting relation into direct links never writes two triples per pair.
- **Properties whose range is a relation class:**
  - the inverses above;
  - `thingIsContextOfRelation`, `evidences`, `activityIsContextOfRelation`, `positionIsContextOf…Relation`, `roleIsContextOfCreationRelation` and `isAuthorizingAgentInMandateRelation`;
  - all the `_role` properties.

  None of them should be offered on an entity's page: the relation rows replace them.
- **Properties of the relation entity itself:**
  - for every relation: `relationCertainty`, `relationState`, `relationSource`, `relationHasContext` and `isEvidencedBy`, and the Thing properties (dates, description…);
  - specific ones: `creationWithRole` (CreationRelation → RoleType), `leadershipWithPosition`, `membershipWithPosition`, `authorizingAgent` and `asConcernsActivity`.
- **Relations already exist in real data.** The bundled lameta importer writes CreationRelation entities (source Record, target Agent, `creationWithRole` RoleType) and PerformanceRelation entities. These relations are in *external* sources, so they are read-only (§3.7).

**Problems in the current `configuration.json`** (your uncommitted edit included):

- `performanceWithRole` and `hasOrHadType` exist in neither RiC-O 1.0.1 nor 1.0.2 (the version the lameta jar bundles). The only `…WithRole` property is `creationWithRole`.
- `hasType` and `documents` (TypeRelation, ActivityDocumentationRelation) are not properties *of the relation*: they are direct properties.
- The FOAF `contextProperty` section lists MembershipRelation and SocialRelation, which FOAF does not define.
- Nothing reads `contextProperty` today. GLOSSARY.md says so.

Phase 0 replaces all of this with the `mainRelations` form (§4.2).

## 2. Concepts (to add to GLOSSARY.md)

- **Relation class**: a subclass of `rico:Relation` whose shape is known (directed or connecting).
  - *Directed*: it has a **source type** and a **target type**.
  - *Connecting*: it has **connected types**.
- **Relation entity**: an instance of a relation class. It has no name of its own.
  - Its **source** is the value of `rico:relationHasSource`; its **target** is the value of `rico:relationHasTarget`.
  - For a connecting relation, its **connected entities** are the values of `rico:relationConnects`.
- **Side of an entity in a relation**: `SOURCE`, `TARGET` or `CONNECTED`.
- **Equivalent property** of a relation class: the direct property that its property chain axiom says is equivalent (`isOrWasPerformedBy` for PerformanceRelation). The **inverse equivalent property** is the one in the other direction (`performsOrPerformed`).
- **Relation row**: in the entity editor, the row of one relation class on an entity's page. It has the class label in the label column and **one bullet per relation entity**.
- **Relation sub-form**: the lines after one bullet. These are the relation entity's property rows: the target (or connected entities), then its main properties, its other properties, and "+ Add property".
- **Main relations** (`mainRelations` in `configuration.json`): the relation classes shown on every page whose entity can be their source (or connected entity), even with no relation entity yet. For each one, the **main properties of the relation** are listed.
- **Direct link**: a triple whose predicate is the equivalent property (or inverse equivalent property) of a relation class, such as `Activity isOrWasPerformedBy Agent`.
- **Turning a direct link into a relation**: replacing a direct link by a relation entity of its class, linking the same entities.
- **Turning a relation into direct links**: the reverse. It writes one direct link per pair of linked entities and deletes the relation entity.
- **Symmetric property**: a property declared `owl:SymmetricProperty` (`hasSibling`): `A P B` means `B P A`. Every property definition carries this flag.

## 3. What the user sees

### 3.1 On the source's page (directed relations)

```
is or was performed by   • Bodis                                     ⇄  ×
(Agent)                  • Abigael Kelele                            ⇄  ×
                         [Add a value…            ▾] [Create]

Performance relation     • target           [Abigael Kelele ▾]  ⇄       ↗  ×
(relation)                 (Agent)
                           relation certainty  "probable"          ✎ ×
                           has beginning date  2019                ✎ ×
                                               [+ Add property]
                         • target           [Choose the target… ▾] [Create]
```

**The row and its bullets:**
- The **label column** shows the relation class's label (`label` from `mainRelations`, else the class's `rdfs:label`), with a small grey "relation" underneath.
- **One bullet per relation entity** whose source is the displayed entity.
- A **main relation** with no relation entity shows one *new-relation bullet*: only the target line, whose drop-down says "Choose the target…".
- A relation row that has entities ends with "+ Add a relation", which adds a new-relation bullet.

**The lines after a bullet:**
- **Target line**: a property row on `relationHasTarget`, built exactly like the existing object property rows.
  - The label is "target", and the target type ("Agent") is under it in small grey text.
  - It has the drop-down of range candidates (the target types, subtypes included), "Create" and the link to the target.
  - The last target cannot be deleted from this line: "×" on the bullet deletes the relation instead.
- **Then the relation entity's properties**, built and edited by the same code as the entity's own rows:
  - the configured main properties of the relation (`mainRelations.<Class>.mainProperties`), even when they have no value;
  - then the properties it has, literal or object, with the datatype chip, ✎ / ×, "Add a value…" and "Create";
  - then "+ Add property", which opens the property selector on the relation class (it offers the relation's own properties and the Thing ones).
- Nothing is created until a target is chosen: a relation is never left in the store without its target. Until then, the target line is the only line after the bullet.

**Actions on a bullet:**
- **↗** opens the relation entity in the editor (navigation, with Back).
- **×** deletes the relation entity, after a confirmation that names the source, the target and the number of other values.

**Where the row goes:**
- A main relation goes in *Main properties*: right after its equivalent property's row if that row is shown, else after the main property rows.
- Any other relation of the entity goes in *Other properties*.

### 3.2 Switching between a direct link and a relation

Two small icon buttons (**⇄**, the same glyph both ways, as in the sketch of §3.1), with tooltips that name what the click will produce. Each one is shown only when the property or the relation class has a counterpart, which in RiC-O 1.0.1 is always the case (§1).

**Naming (suggestion).** "Turn into a relation class" would be misleading: the click creates a relation *entity*; the class already exists. The tooltips therefore read:
- on a direct link: "Turn into a Performance relation, to describe it further (role, dates, context…)";
- on a relation: "Turn into a direct link: is or was performed by".

#### Direct link → relation

**Where:** after the linked entity of every direct link (§2), before ×, on any page. This includes inverse direct properties (`performsOrPerformed` on an Agent's page) and symmetric ones (`hasSibling`).

**What it creates**, in one backend transaction (§4.5):

| The direct link's property | The relation created |
|---|---|
| Forward (`Session 3 isOrWasPerformedBy Abigael`) | Source = the subject (Session 3), target = the object (Abigael) |
| Inverse (`Abigael performsOrPerformed Session 3`) | Source = the **object** (Session 3), target = the subject (Abigael): the orientation RiC-O requires |
| Symmetric, of a connecting class (`Cleo hasSibling Hugo`) | `relationConnects` Cleo and Hugo |

**What it removes:** the direct link, and for a symmetric property also the reverse link (`Hugo hasSibling Cleo`) when the data has it. Nothing is left that says the same thing twice.

**Suggested refinement:** if a relation of the same class already links the same entities, no second relation is created. The direct link is removed and the existing relation is shown.

**Afterwards:**
- On the source's page (or for a connecting relation, on every page), the new relation appears under its row with its sub-form, ready for a role or a date.
- After an inverse link, the displayed entity is the relation's **target**, so the relation shows in the read-only rows of §3.3. The snackbar says so: "Turned into a Performance relation. ↗ opens it to describe it."

**When the button is not shown:** on an **external** direct link (an imported triple cannot be removed).

#### Relation → direct links

**Where:**
- after the target line of a directed relation's sub-form (the user's request);
- after the "connected with" line of a connecting relation's sub-form;
- after the target row, or the "connected with" row, when the relation entity is opened by itself (§3.6).

It is not shown on the read-only rows of the target's page (§3.3).

**What it writes**, P being the relation class's equivalent property:

| Relation | Direct links written |
|---|---|
| Directed | `source P target`, one per (source, target) pair. Normally one triple; more if the data gave a relation several targets. |
| Connecting, P symmetric (all 11 in RiC-O) | One triple per **pair** of connected entities: three siblings A, B, C give `A hasSibling B`, `A hasSibling C`, `B hasSibling C`, n·(n−1)/2 in general. The entity whose page the click came from is the subject of its pairs, so its own links stay visible on its page; the others follow in name order. |
| Connecting, P not symmetric (none in RiC-O 1.0.1) | Both directions of every pair, n·(n−1). |

A direct link that already exists is not written twice.

**What it deletes:** the relation entity, meaning every internal statement with the relation as **subject or object**. That includes, for example, `Record 12 evidences <relation>`.

**What counts as "other values" lost by the conversion** (the confirmation below):
- every statement of the relation except: its `rdf:type`, its source / target / connected entities, its role property, and the bookkeeping dates (`dcterms:created` / `modified`);
- every statement that has the relation as object, except the inverse wiring (`thingIsSourceOfRelation` and the like). For example `Record 12 evidences` it.

**The confirmation** is shown only when there are such values. With none, the conversion is done at once, and the snackbar offers no undo (the reverse button does that).

> **Turn this relation into a direct link?**
> This Performance relation holds more than its source and target. A direct link can only say that
> *Session 3 is or was performed by Abigael Kelele*: the values below will be deleted with the relation.
>
> | | |
> |---|---|
> | relation certainty | probable |
> | has beginning date | 2019 |
> | evidenced by | Record 12 |
>
> [Cancel]  [Turn into a direct link] (red, as the confirmations that delete)

For a connecting relation, the italic sentence lists the links to be written ("Cleo has sibling Hugo, Cleo has sibling Ines, Hugo has sibling Ines").

The list comes from the backend's dry run (§4.5), because the frontend does not know the statements that have the relation as object. **Cancel** changes nothing.

**When the button is not shown:** on a relation entity that has statements in an **external** source (the lameta CreationRelations), since those cannot be deleted.

**Note: one triple per pair.** The editor shows an entity's outgoing statements only, and the app has no reasoner. So after the conversion, `A hasSibling B` is shown on A's page but not on B's. A later feature can show the incoming links of a symmetric property, using the `isSymmetric` flag (§4.1).

### 3.3 On the target's page (read-only)

```
performs or performed    • Recording session 3                          ↗
(relation)               • Elicitation 2019-07                          ↗
```

- The row is labelled with the inverse equivalent property's label, or "<Class label> (as target)" when RiC-O gives none.
- Each bullet links to the relation's source. ↗ opens the relation entity itself.
- Rows sit in *Other properties*. The row is not offered by "+ Add property".

### 3.4 Connecting relations

- They work like directed relations, with two differences:
  - the first line is **"connected with"**, a property row on `relationConnects` that hides the displayed entity itself;
  - the row is shown, **editable**, on the page of **every** connected entity, since no side is privileged.
- A configured connecting relation (for example `SiblingRelation`) shows a new-relation bullet on every page whose entity has one of its connected types.
- Choosing the other entity creates the relation with `relationConnects` set to both entities.

### 3.5 "+ Add property" (property-selector-dialog)

**What it offers:**
- The relation classes whose **source type** (or connected type) is one of the entity's types or their superclasses (the *range* side of `relationHasSource`, not a domain). They are shown with a purple "relation" badge, next to the "entity" and "literal" badges.
- A new filter chip, "a relation".
- Choosing a relation class adds its row, with a new-relation bullet, in *Other properties*.

**What it no longer offers:**
- main relations (they are already shown);
- relation classes that already have a row on the page;
- every property whose range is a relation class (the list in §1).

Those properties are also hidden from the *Other properties* list. When the data has them (for example `thingIsSourceOfRelation` written by an importer), the relation row already shows the same relation. They are hidden only from the display: saving still sends them back unchanged.

**Classes with a source type of `rico:Thing`:** SequentialRelation, TemporalRelation, WholePartRelation and the like are offered on every page. They come last, after the relation classes with a more specific source type.

### 3.6 TypeNavigator and a relation entity opened by itself

**The TypeNavigator:**
- A new section, **Relation types**, comes after *Main Terminologies*.
- It lists the classes of `mainRelations`, plus the relation classes *used* in the project that are not configured, such as the lameta CreationRelation.
- Those classes no longer appear in *Used Types*.

**The entity list:** relation entities have no name, so their *display name* becomes "Recording session 3 → Abigael Kelele" (for a connecting relation, "Cleo — Hugo"). See §4.4.

**The editor, opened on a relation entity:**
- No *Name* field, and no "Required" badge.
- *Main properties*: **source** and **target** come first, as ordinary editable object rows with their range from the class's restriction (or **connected with**). The relation's main properties follow.
- `mainRelations.<Class>.mainProperties` **replace** the `mainProperties` of its types: the relation's configured list is the whole "Main properties" block.
- *Other properties* and "+ Add property" are as for any entity.

### 3.7 Life cycle

**Creating:**
- A relation entity is created when its target is chosen (or its other connected entity). It is created with its type, its source, its target and `dcterms:created`.
- It gets an IRI of the form `<prefix>/PerformanceRelation/<uuid>`, like any other entity.

**Saving:**
- An edit inside a sub-form saves **that relation entity** (PUT of its internal part). The displayed entity is not rewritten.
- Leaving the editor saves the pending literal edits of the displayed entity **and of its relation sub-forms** (`savePendingLiteralEditsThen`). Invalid values from both go into one confirmation.

**Deleting:**
- Deleting an entity also deletes the internal relation entities of which it is the source or the target.
- For a connecting relation, the entity is removed from it, and the relation is deleted if fewer than two entities are left.
- The delete confirmation says "and its 3 relations". Without this, deleting an entity would leave relation entities without a source.

**External relations** (imported):
- Their values are shown with the source badge and cannot be edited, exactly as on an entity's page. They have no × on the bullet.
- Adding internal values to them follows today's rule for external entities.

## 4. Backend design

### 4.1 `RelationClassExtractor`: the relation classes, read once from RiC-O

The extractor is a stateless class next to `OntologySchemaExtractor`, with `extractRelationClasses(Model ricoModel) → List<RelationClassDto>`. It runs once in `OntologyService`'s constructor, on `RicoOntologyModel.model()` (the existing single parse), and the result is cached (as immutable as the schemas).

**Algorithm:**
1. Compute the closure of `rdfs:subClassOf` over named classes, and find the subclasses of `rico:Relation`.
2. For each relation class C, find its source types:
   - the `owl:onClass` of a restriction of C on `relationHasSource`, with `owl:unionOf` flattened;
   - if C has none, take the source types of the nearest superclass that has some (breadth-first, the first level that has any).
3. Find the target types and the connected types the same way, on `relationHasTarget` and `relationConnects`.
4. Decide the shape:
   - `DIRECTED` when C has both a source and a target;
   - else `CONNECTING` when C has connected types;
   - else C is not a relation class for the UI (`rico:Relation` itself).
5. Read the role property: the `owl:onProperty` of the `owl:equivalentClass` restriction that has `owl:hasSelf true`.
6. Find the equivalent property: the property P with a chain `(thingIsSourceOfRelation | thingIsConnectedToRelation, role(C), relationHasTarget | relationConnects)`. Find the inverse equivalent property, whose chain is `(thingIsTargetOfRelation, role(C), relationHasSource)`.
7. Read the label: the English `rdfs:label`, as in `OntologySchemaExtractor.firstEnglishOrFrenchLabel`.

**Shared helpers:** `resolveRangeIris` and `readRdfCollection` (union flattening) move into a small package-private `OwlClassExpressions`, which both extractors use. This avoids a copy.

**`dtos/RelationClassDto` (record):**
- `iri`, `localName`, `label`;
- `RelationShape shape`, an enum serialised as `DIRECTED` / `CONNECTING`;
- `sourceTypeIris`, `targetTypeIris` and `connectedTypeIris` (the unused ones are empty lists);
- `equivalentPropertyIri` and `inverseEquivalentPropertyIri` (nullable);
- `rolePropertyIri`.

**`OntologyService`** gets four methods:
- `getRelationClasses()`;
- `relationClassOfTypes(Collection<String> typeIris)`, which returns the most specific relation class among an entity's types;
- `isRelationValuedProperty(String propertyIri)` (its range is a relation class, or it is a role property);
- `directLinkKindOf(String propertyIri)` → `Optional<DirectLinkKind>`, a record of `relationClassIri` and `DirectLinkDirection`: `FORWARD` (source → target), `INVERSE` (target → source) or `CONNECTING`. It is a map built once from the relation classes, so the switching buttons and endpoints of §3.2 cost one lookup.

**Symmetry of every property.** `OntologySchemaExtractor` reads `rdf:type owl:SymmetricProperty` for **every property** of every defined ontology, not only RiC-O, and not only the direct properties of relations:
- `OntologyPropertyDto` gets `isSymmetric` (a boolean, `false` when not declared). It is set on each (property, domain) definition, since symmetry belongs to the property and not to the domain;
- `OntologyService.isSymmetricProperty(String propertyIri)` answers from the existing `propertyDefinitionByPropertyIri` index, in constant time, with no new cache;
- the frontend gets the flag with the property definitions of the catalog, and `RdfEntityService.getEntity` with the `propertyDefinition` it already attaches to each property;
- the RiC-O file declares 12 symmetric properties (the 11 of §1 plus `isRelatedTo`); FOAF, SKOS and the others are read the same way.

The relation classes carry no symmetry flag: the conversions of §3.2 look up the symmetry of their equivalent property.

### 4.2 Configuration: `mainRelations`

```json
"mainRelations": {
  "PerformanceRelation": {
    "mainProperties": ["https://www.ica.org/standards/RiC/ontology#relationCertainty"],
    "label": "Performance (with context)"
  },
  "CreationRelation": {
    "mainProperties": ["https://www.ica.org/standards/RiC/ontology#creationWithRole"]
  }
}
```

**The format:**
- Keys are a local name or a full IRI, as in `mainProperties`.
- `mainProperties` holds IRIs or local names; `label` is optional.
- The insertion order of the keys is kept; it is the display order.

**What `OntologyService` checks when it reads the file** (each failure logs a WARN and skips the entry, like the other sections):
- the class must be a relation class;
- each main property must be defined, with the relation class (or a superclass) as domain.

**The cleanup:**
- The old RiC-O `Relations` block and the FOAF `contextProperty` block are removed.
- GLOSSARY's **contextProperty** entry is replaced by **mainRelations**.
- The plan proposes, as starting content:
  - PerformanceRelation, with `relationCertainty` and `relationHasContext`;
  - CreationRelation, with `creationWithRole`;
  - SiblingRelation and SpouseRelation, connecting relations, relevant for speakers' families.

### 4.3 Catalog (`OntologyCatalogEntryDto`): four new fields

| Field | Content |
|---|---|
| `relationClasses` | `List<RelationClassDto>`: every relation class of the ontology, with `label` already replaced by the configured one. RiC-O only; `[]` for the other ontologies. |
| `mainRelationClassIris` | The configured main relations, full IRIs, in configuration order; `null` when the section is absent. |
| `mainPropertiesByRelationClassLocalName` | The configured main properties of each main relation; `null` when absent. |
| `relationTypeIris` | The TypeNavigator's *Relation types* section: `mainRelationClassIris` ∪ the relation classes used in the project. These are removed from `usedTypeIris` (and, like main types, from `otherDefinedTypes`). |

The payload grows by about 48 small records, a few kB. Nothing more is read per request.

### 4.4 Reading an entity: `EntityDto.relations`

**The new field** is `List<RelationOfEntityDto> relations`. `RelationOfEntityDto` is a record with three fields:
- `RelationSide sideOfEntity`: `SOURCE`, `TARGET` or `CONNECTED`;
- `String relationClassIri`;
- `EntityDto relationEntity`, read by the same `getEntity` code. Its own `relations` is left empty: relations are read one level deep only.

**How `RdfEntityService.getEntity` finds the relations:**
- It makes one `getStatements` call per linking predicate, in every graph except the same-as graph:
  - `(?, relationHasSource, entity)`, `(?, relationHasTarget, entity)` and `(?, relationConnects, entity)`;
  - and the inverse forms that data may assert instead: `(entity, thingIsSourceOfRelation, ?)`, and so on.
- It keeps the subjects (or objects) whose types include a relation class (`OntologyService.relationClassOfTypes`), without duplicates.
- On a connecting relation, a `relationHasSource` / `relationHasTarget` statement makes the side `SOURCE` / `TARGET`, since these are subproperties of `relationConnects`.
- The cost is a handful of index lookups plus one entity read per relation, all in one connection. The frontend makes no extra request per relation.

**Display name of a relation entity**, a new step in `displayNameOf`: after `NAME_PREDICATES` and before the "any literal" fallback.
- An entity with a `relationHasSource` and a `relationHasTarget` gets "source name → target name".
- One with `relationConnects` values gets the names joined by " — ".
- Names are read with `nameOrEmptyOf`, so this costs no recursion.

The entity list, the editor's header, the agents' prompts and the matching all get a readable name. NAME_PREDICATES keeps its single definition; CLAUDE.md gains a line about this step.

### 4.5 Writing: `POST /entities/relations` (`CreateRelationRequest`)

**The request** (a record):
- `relationClassIri`;
- `sourceIri` and `targetIri` (DIRECTED), or `connectedIris` (CONNECTING).

**The answer** is the `EntityDto` of the new relation.

**Checks** (400 otherwise):
- the class is a relation class and its shape matches the fields given;
- the linked entities exist.

Type compatibility is **not** enforced: RiC-O allows subtypes, and imported data may have unexpected types. The editor offers only compatible candidates anyway.

**Why an endpoint rather than the existing `POST /entities` followed by a `PUT`:**
- the shape checks belong on the server;
- the frontend does not need to know which predicates wire a relation.

### 4.5b Switching: `POST /entities/relations/from-direct-link` and `POST /entities/relations/to-direct-links`

Both are actions, hence sub-paths, and both run in **one transaction**, so that a failure leaves the data as it was.

**`POST /entities/relations/from-direct-link`**, body `DirectLinkToRelationRequest` (`subjectIri`, `propertyIri`, `objectIri`):
- `directLinkKindOf(propertyIri)` gives the class and the direction. The server works out the source and target (or the connected entities) as in the table of §3.2, so the frontend holds no orientation logic.
- It removes the internal triple, and for a symmetric property its internal reverse. Then it creates the relation, or reuses an existing one of the same class that links the same entities.
- **Answer:** the `EntityDto` of the relation.
- **400** when the property has no relation class, or when the triple is not in the internal graph.

**`POST /entities/relations/to-direct-links?iri=<relation IRI>&fromEntityIri=<page entity>&dryRun=true|false`**, no body:
- `fromEntityIri` decides which entity is the subject in a connecting relation (§3.2).
- `dryRun=true` computes everything and writes nothing, as the matching endpoints do.
- **Answer:** `RelationToDirectLinksResultDto`, a record of:
  - `directLinksToWrite`: `DirectLinkDto (subjectIri, subjectName, propertyIri, objectIri, objectName)`, the links already present excluded;
  - `valuesToLose`: `LostValueDto (propertyIri, propertyLabel, value, linkedEntityName, isRelationTheObject)`, the "other values" of §3.2.

  The frontend shows the confirmation only when `valuesToLose` is not empty, then calls again with `dryRun=false`.
- Without the dry run, it writes the direct links and deletes every internal statement with the relation as subject or object.
- **409** when the relation has statements in an external source, since they cannot be deleted. The button is not shown then (§3.2), but the server checks again.
- **400** when the relation class has no direct property.

Bookkeeping comes from `InternalDataBookkeeping` and a `ProjectDataChangedEvent` is published, as for every write.

Editing an existing relation entity (its target, its other values) goes through the existing `PUT /entities/by-iri` of the relation entity. Nothing new is needed.

**The cascade** is added to `deleteEntityFromInternalSource`, in the same transaction:
- before the existing removals, the **internal** relation entities whose source or target is the deleted entity are deleted, all their statements in the internal graph included;
- for a connecting relation, the entity's `relationConnects` value is removed, and the whole relation is deleted when fewer than two entities are left;
- the answer stays `204`.

### 4.6 Backend tests

- **`RelationClassExtractorTest`**, on the real `rico.rdf` through `RicoOntologyModel`:
  - PerformanceRelation is DIRECTED (Activity → Agent) with equivalent `isOrWasPerformedBy` and inverse `performsOrPerformed`;
  - CreationRelation's source is the union {RecordResource, Instantiation};
  - KnowingRelation is CONNECTING with Person;
  - `rico:Relation` is absent;
  - every class has a role property;
  - a synthetic model checks that a restriction is inherited from a superclass.
- **`OntologySchemaExtractorTest`** (or the existing schema tests): `hasSibling` and `knows` are symmetric, `isOrWasPerformedBy` is not; a FOAF property is read the same way.
- **`OntologyServiceTest`:**
  - `mainRelations` is read;
  - an unknown class and an unknown property are skipped;
  - relation classes move from `usedTypeIris` to `relationTypeIris`.
- **`RdfEntityServiceTest`:**
  - relations come back on each side (source, target, connected, and the inverse-asserted form);
  - the display name of a relation;
  - creation of a relation, and the checks of the request;
  - direct link → relation, for a forward, an inverse and a symmetric property (the reverse link removed too), with an existing relation reused; nothing written when the triple is external;
  - relation → direct links: one link for a directed relation, three for three siblings with the page entity as subject, the dry run listing the lost values (including a statement with the relation as object) and writing nothing, 409 for a relation with external statements;
  - the cascade on delete, including a connecting relation left with one entity;
  - an external relation is never deleted.

## 5. Frontend design

The core of the work is to make the editor's property rows work for **an entity other than the displayed entity**. Today every method writes into `this.displayedEntity` and calls `saveDisplayedEntityToInternalSource()`. Copying those rows for relations would double ~600 lines. Phase 1 extracts them first, **without changing what the user sees**.

### 5.1 Refactor: rows for any entity

| New piece | Role | Taken from |
|---|---|---|
| `entity-editor-dialog/editable-entity.ts`: `EditableEntity` (class, no Angular) | One entity being edited: its `Entity`, its internal type IRIs, and the operations on its values (`addLinkedEntityValue`, `addEmptyLiteralValue`, `removeValue`, `changedLiteralValuesBeingEdited`, `replaceInternalPartRequest()`, which builds the PUT body with the one-entry-per-predicate merge). | `addLinkedEntityValue`, `addEmptyValueForChosenProperty`, `saveDisplayedEntityToInternalSource` (body), `changedLiteralValuesBeingEdited` |
| `entity-editor-dialog/property-sheet.ts` (pure functions) | `buildPropertySheet(entity, ontologyNamespace, ontologyCatalog, mainPropertyIdentifiersByType)` → `{ nameProperty, mainPropertyRowsByType, otherProperties, relationRows }`. It attaches definitions, builds the main property rows and placeholders, and pulls out `rico:name`. The editor calls it for the displayed entity, and each relation sub-form for its relation entity (with the relation's main properties). | `distributeEntityPropertiesIntoOntologyTabs`, `attachOntologyDefinitionsAndBuildMainPropertyRows`, `buildMainPropertyRowsOfDisplayedEntity`, `moveRicoNamePropertyToNameField` |
| `entity-editor-dialog/range-candidates.service.ts`, provided in the editor's `providers` (one instance per open editor, shared by its children) | The cache of range candidates per set of ranges, loading and grouping. | `rangeCandidatesByCacheKey`, `loadRangeCandidatesOnce`, `groupRangeCandidatesByMatchedType` |
| `entity-editor-dialog/property-row/` (`PropertyRowComponent`) | One property row: the label column (name, range, cardinality) and its values (links, `literal-value-input`, ✎ / ✓ / ×, the eye of a file path, "Add a value…", "Create"). Inputs: `property`, `editableEntity`, `propertyLabel`, `rangeLabel`, `showLinkPickerWithoutValue`, `canDeleteLastValue`. Outputs: `valuesChanged` (the owner saves its entity) and `entityNavigationRequested`. It opens its own dialogs (confirmation, type selector, range type choice, file viewer). | `#propertyRowTemplate`, `#valueListTemplate` and their methods |

**Effects of the refactor:**
- `entity-editor-dialog` keeps the header, the type chips, the tabs, navigation, saving the displayed entity, and leaving.
- It should drop from ~1360 to ~700 lines.
- The `any`s of these paths become the typed models (`EntityProperty`, `EntityPropertyValue`), which CLAUDE.md asks for.
- `savePendingLiteralEditsThen` asks every live `EditableEntity` (the displayed one and those of the relation sub-forms) for its changed values. It saves each changed entity, then leaves.

### 5.2 New pieces for relations

- **Models.**
  - `models/ontology-catalog.model.ts` gets `RelationShape`, `RelationClass` and the four catalog fields.
  - `models/entity.model.ts` gets `RelationSide`, `RelationOfEntity`, `Entity.relations` and `CreateRelationRequest`.
- **`EntityHttpService`:** `createRelation(request)`, `turnDirectLinkIntoRelation(request)` and `turnRelationIntoDirectLinks(relationIri, fromEntityIri, isDryRun)`. The models get `DirectLinkToRelationRequest`, `RelationToDirectLinksResult`, `DirectLink` and `LostValue`, and `PropertyDefinition` gets `isSymmetric`.
- **`shared/utils/relation-classes.ts`**, pure and with a spec:
  - `relationClassOfEntityTypes`;
  - `relationClassesOfferedForTypes(typeIrisWithSuperclasses, catalog)` (the source or connected types intersect; classes with a Thing source come last);
  - `isRelationValuedPropertyDefinition` (its range is a relation class, or it is a role property);
  - `relationClassWithEquivalentProperty(propertyIri)`;
  - `relationRowLabelOf(relationClass, side)`.
- **`entity-editor-dialog/relation-row/` (`RelationRowComponent`):**
  - Inputs: `relationClass`, `relationsOfEntity` (the `RelationOfEntity` of this class and side), `displayedEntityIri`, `isMainRelation` and `isReadOnly` (the target side).
  - It shows the label column and the bullets. Each bullet holds one `EditableEntity` and a sub-form, built with `buildPropertySheet` and rendered with `PropertyRowComponent`s: the target or "connected with" row first, then the main and other properties, then "+ Add property".
  - A new-relation bullet calls `createRelation` when the target is chosen.
  - × calls the confirmation, then `deleteEntity`.
  - ↗ and the links emit `entityNavigationRequested`.
  - It saves its relation entities itself, and tells the editor (`relationsChanged`) so that the counts of the tab labels are refreshed.
- **Editor:**
  - The rows of a tab come from `buildPropertySheet`, plus the relation rows: main relations and existing relations, placed as in §3.1 and §3.3.
  - For a relation entity, the editor hides the name field and uses `mainPropertiesByRelationClassLocalName`. The source and target rows come first, with ranges overridden from the `RelationClass`, so the row building stays the same.
  - The ⇄ buttons of §3.2. `PropertyRowComponent` shows ⇄ on an internal IRI value whose property is a direct link (`relationClassWithEquivalentProperty`, from the catalog's relation classes) and calls `EntityHttpService.turnDirectLinkIntoRelation`. The relation sub-form shows ⇄ after its target or "connected with" line and calls `turnRelationIntoDirectLinks`: first a dry run, then the confirmation only when values would be lost, then the real call. Both reload the displayed entity afterwards.
- **property-selector-dialog:**
  - `PropertySelectorDialogData` gets `addableRelationClasses`.
  - The dialog now closes with a typed result: `{ chosenPropertyDefinition } | { chosenRelationClass }`.
  - Its list merges the two, with the "relation" badge and filter chip.
  - It drops `isRelationValuedPropertyDefinition` properties.
- **entities-page:** the *Relation types* section of `typeNavigatorSectionsOf`, from `relationTypeIris`, is sorted like the other sections and counted in `typeCountInTypeNavigator`.

### 5.3 Performance

- An entity and all its relations come in **one** GET.
- The range candidates of the target lines share the editor's cache: all PerformanceRelation targets (Agent) load once, like the "Add a value…" lists today.
- The candidates of the active tab, sub-forms included, are preloaded as they are now.
- Sub-forms are built once per load or save of their relation, not on every change detection. `buildPropertySheet` results are stored, never computed from the template.
- The bundle should grow by ~10–15 kB, since no new library is needed.

### 5.4 Frontend tests

- `editable-entity.spec.ts`: the PUT body (predicate merge, empty literals dropped, external values left out).
- `property-sheet.spec.ts`:
  - main rows and placeholders;
  - `rico:name` pulled out;
  - the main properties of a relation replace the type ones.
- `relation-classes.spec.ts`.
- A `relation-row` component spec:
  - a new-relation bullet creates on choice;
  - read-only on the target side;
  - "connected with" hides the displayed entity.

## 6. Phases (one commit or more each; every phase leaves the application working)

| Phase | Content | Visible change |
|---|---|---|
| 0 | Backend: `RelationClassExtractor`, `OwlClassExpressions`, `RelationClassDto`, `mainRelations` read and checked, the four catalog fields, `configuration.json` cleaned, tests | None (the catalog has more fields) |
| 1 | Frontend refactor of §5.1, no behaviour change; checked in the Electron harness on the scenarios of the previous plans (literal edits, save on leave, Create, Back) | None |
| 2 | Backend: `EntityDto.relations`, display name of relations, `POST /entities/relations`, the cascade on delete, `isSymmetric` on every property definition, tests | Relation entities get readable names in the entity list |
| 3 | Frontend: relation rows on the source page (directed), new-relation bullet, sub-form, ↗, ×, "+ Add property" inside a sub-form, save on leave covering sub-forms | §3.1 |
| 4 | Connecting relations (§3.4), and the read-only rows on the target page (§3.3) | §3.3, §3.4 |
| 5 | property-selector-dialog: relation classes offered, relation-valued properties hidden (§3.5) | §3.5 |
| 6 | TypeNavigator *Relation types*; editor opened on a relation entity (source / target rows, no name field, the relation's main properties) | §3.6 |
| 7 | Switching ⇄ (§3.2): the two endpoints of §4.5b with their tests, the buttons, the confirmation | §3.2 |
| 8 | Docs: GLOSSARY.md (the concepts of §2, `mainRelations` replacing `contextProperty`), CLAUDE.md (catalog fields, `EntityDto.relations`, the endpoint, the display name step, the editor paragraph, the new components), `Doc/Manual.md` (relations from the user's side) | — |

## 7. Verification

- `mvn test -Dtest='*Test'` and `ng test` at each phase; `ng build` (budget warning noted).
- **Electron harness** (scratch backend on port 8090, never 8080), on a scratch project with an Activity, two Persons and the lameta test import (external CreationRelations):
  1. On the Activity, the PerformanceRelation main relation shows a new-relation bullet. Choosing a Person creates the relation. Adding a certainty and a date saves them on the relation. Reopening shows the same thing.
  2. On the Person, the read-only "performs or performed" row links to the Activity, and ↗ opens the relation.
  3. On a Record from lameta: the external CreationRelation is shown read-only, with badges and no × or ✎.
  4. ⇄ on an `isOrWasPerformedBy` link: the direct link disappears and a relation with the same target appears. ⇄ on its target line turns it back, at once when it has no other value.
  4b. ⇄ on a relation with a certainty: the confirmation lists it; Cancel changes nothing; confirming writes the direct link and the relation is gone, including `Record 12 evidences` it.
  4c. ⇄ on `performsOrPerformed` on an Agent's page: the relation has the Activity as source; the Agent's page shows it in its read-only rows.
  4d. A SiblingRelation of three Persons, ⇄ from A's page: three `hasSibling` links, A the subject of two.
  5. A SiblingRelation between two Persons can be edited from both pages.
  6. "+ Add property" offers relation classes and no `thingIsSourceOfRelation`; main relations are not offered.
  7. *Relation types* in the TypeNavigator: the list shows "Session 3 → Abigael"; opening one shows source, target and the configured main properties only.
  8. Deleting the Activity: the confirmation names its relations, and they are gone after it, while the external ones stay.
  9. Leaving the editor with an edit pending in a sub-form saves it.

## 8. Open points and risks

- **Which properties to configure.** `performanceWithRole` (which you put in PerformanceRelation's list) does not exist in RiC-O 1.0.1 or 1.0.2.
  - If you meant a role, RiC-O has `creationWithRole` only for CreationRelation.
  - For a performance, the usual way is `relationHasContext` pointing to a `RoleType`, or `relationState` as text.
  - Phase 0 logs a WARN for any configured property that is not defined. Tell me which properties you want on each main relation.
- **RiC-O version.** The app reads 1.0.1; the lameta plugin bundles 1.0.2. The extractor depends only on the patterns of §1, which both versions share.
- **The natural-language agents** learn about relation entities only through the usage profile. Nothing in this plan changes their prompts. A later step could add the relation classes to the RiC-O digest.
- **Symmetric links stored once.** After turning a connecting relation into direct links (§3.2), `B hasSibling A` is not stored, so B's page does not show A. A later feature can show the incoming links of symmetric properties with the `isSymmetric` flag. It reads one more index pattern, `(?, P, entity)`, only for the symmetric P.
- **The data matching** does not compare relation entities unless a type group lists a relation class. That is right: two relations are the same when their source and target are.
- **Type checks.** RiC-O's source and target types are a minimum (`minQualifiedCardinality`), not exclusive. The editor offers only matching candidates, but data written elsewhere may differ. Such values are shown as they are, never refused.
