# Renaming plan — frontend components (except the entity editor), HTTP contract, routes, CSS

Goal: make every name in `Frontend/src/app/components/` (except `entity-editor-dialog/`, done in
`entity-editor-naming.md`) say what it holds or does, with the vocabulary of `GLOSSARY.md`, and
give the components consistent suffixes (`-page`, `-dialog`); then give the same treatment to
the HTTP contract between the two tiers (endpoints, DTOs, JSON), the route URLs and the CSS
(§12). **Pure renaming: no behaviour change** for the user (the HTTP contract changes, but
frontend and backend change together; files already on disk stay readable, §12.4).

The only non-renaming steps are listed apart, are behaviour-neutral, and can each be
skipped: deleting dead code (§11), moving methods between services without changing them (§4),
and replacing `any` or the obsolete `Entity` model with interfaces that describe the existing
payloads (§5). The bugs and oddities found along the way are in §14 and are **not** fixed here.

**Status (2026-12-09): applied**, including the *enumerated values* step of §12.3 (Java
enums, and string-literal unions in the frontend models so that the compiler finds the
comparisons). Checked in the browser (§13). Deviations found while
applying:
- the `{name, value}` wrappers of the ontology catalog were read by the TypeNavigator (section
  titles "Main Types", "Used Types", "Main Terminologies"): the Entities page now declares these
  titles itself; a configuration section absent from `configuration.json` is `null` in the catalog
  entry, as it was absent before;
- the matching configuration hash is computed on the format-1 key names, so that existing
  pairs do not become stale (checked against hashes of the previous build);
- `ImportResult.sourceName` held a short name, a graph IRI or a project name depending on the
  caller: split into `dataSourceShortName` / `targetGraphIri`, the backup import answering the
  restored `ProjectDto`;
- `mainProperties` is keyed by type local name: `mainPropertiesByTypeLocalName`;
- the snackbar rules (§12.8) and `chooseBackupZipToImport`'s argument (§9.1) were kept as they
  were, to change no behaviour (§14 items 10 and 23);
- the backup import alert keeps its text ("Project is successfully restored !") now that the
  backend answers the project;
- the exported data source JSON/CSV keep their keys and headers (a user-visible file format).

Scope:
- the components of `components/` other than `entity-editor-dialog/`;
- the services and models they use (`gestion-projet`, `gestion-ressources`, `nl-query`,
  `data-source-http`, `matching-*`, `models/*`);
- the places where the entity editor calls them (only the call sites and the data passed to
  `create-entity`, `rico-properties`, `range-selection-dialog`);
- `app.routes.ts`, `app.component.ts`, the docs (`CLAUDE.md`, `GLOSSARY.md`, `README.md`);
- the backend controllers and DTOs, the stored JSON shapes (with old names still read), the
  bundled `configuration.json`, Electron's backend probe, the route URLs, the `localStorage`
  key, the stylesheets (§12).

Not renamed: the files on disk, the RDF vocabulary stored in projects, the matching
configuration values (§12.9).

---

## 0. Naming conventions applied (to be written in `GLOSSARY.md` and `CLAUDE.md`)

| Kind | Rule | Examples |
|---|---|---|
| Routed page | directory and class end with `-page` / `PageComponent`, and are named after the page in the glossary | `projects-page`, `DataSourcesPageComponent` |
| Dialog | opened with `MatDialog.open()`: ends with `-dialog` / `DialogComponent`, and is named after the dialog in the glossary | `type-selector-dialog`, `PropertySelectorDialogComponent` |
| Part of a page | no suffix, or a suffix saying what it is (`-list`, `-panel`, `-editor`, `-input`, `-badge`) | `entity-list`, `matching-review-panel`, `type-group-editor` |
| Component that is both a page and a dialog | no suffix | `file-viewer` (route `/files` **and** the editor's preview dialog) |
| Dialog data | `<DialogClass minus "Component">Data`, one field per piece of data, named after what it holds | `TypeSelectorDialogData` |
| Dialog reference | `<what the dialog is>DialogRef` (`dialogRef` inside the dialog itself) | `typeSelectorDialogRef` |
| HTTP-only service | `<Area>HttpService`, file `<area>-http.service.ts` | `ProjectHttpService`, `EntityHttpService` |
| Injected service | named after its class, never after a different one (`ontologyService` for a `GestionRessourcesService`) nor after what it wraps (`http` for a `MatchingHttpService`) | `projectHttpService`, `matchingActionsService` |
| `@Output()` | names the **event**, not a value (`entityOpenRequested`, not `selectedEntity`) | |
| Booleans | `is…` / `has…` / `can…` / `are…Shown` | `isNewProjectModalShown` |
| Subscriptions and subjects | `…Subscription`, `…$` | `activeProjectSubscription` |

The long-explicit-name rule is already in `CLAUDE.md` (Conventions, "Naming"); this plan adds
the suffix rules above to the same bullet, and to a new `GLOSSARY.md` section (§2).

---

## 1. Why the current names mislead (the conflations to undo)

| Current name | Where | What it suggests | What it really is |
|---|---|---|---|
| `ontologyLabels` | `gestion-ressources` | the namespace → label map of `OntologyLabelsService` | the *ontology catalog* (`GET /ontology/types`), the same value as the editor's `ontologyCatalog` |
| `ontologiesData` | `liste-entites` input, `create-entity` dialog data | — | the *ontology catalog* again, under a third name |
| `type` vs `fullType` | `create-entity` dialog data | two kinds of type | **both** a type IRI. `type` (from the entity list) is *preselected*: it becomes a removable chip and goes through `listSelectedTypes`. `fullType` (from *Create* in the editor) is *fixed*: shown read-only, saved directly. The two paths differ, so the names must stay distinct (`preselectedTypeIri` / `fixedTypeIri`) |
| `types` + `update` | `create-entity` dialog data | — | the editor's *type chips* to edit + "this is an edit of an existing entity's types, not a creation" |
| `typeMode` | `create-entity` | a mode | the **name** of the ontology picked in the dialog (or `"custom"`), used as the chip label prefix |
| `entityType` / `propertyValue` (form controls) | `create-entity` | the type of the entity / a property's value | the type IRI picked in the drop-down / the **name** of the new entity |
| `selectedType` | `gestion-ressources`, `liste-entites` | — | the type IRI chosen in the *TypeNavigator* (entities page) **and** an `@Input()` that `liste-entites` also mutates locally (`clearTypeFilter`) |
| `selectedType` | `sparql` | a type | the **kind of SPARQL operation** (`SELECT` / `UPDATE`) |
| `selectedOntology` | `gestion-ressources` | an ontology | the ontology **name** shown in the navigator (never read) |
| `selectedOntology` | `create-entity` | — | the ontology **catalog entry** (object) picked in the dialog |
| `selectedEntity` (`@Output`) | `liste-entites` | the selected entity | an **event**: "open this entity in the editor" |
| `handleChildData(data)` | `gestion-ressources` | — | opens the entity editor for the clicked entity summary |
| `formattedEntities` / `allEntities` | `gestion-ressources` / `liste-entites` | formatted / all entities | the **entity summaries** (`RdfEntitySummaryDto`) of the selected type (or of the untyped entities) |
| `getAllEntitiesByPath(ontology_name, entity_type)` | `gestion-ressources` | a path | loads the entity summaries of one type |
| `getAllEntitiesByType('')` | `GestionRessourcesService` | — | `''` means "the entities **without** type" |
| `getTypes()` | `GestionRessourcesService` | the types | the whole *ontology catalog* |
| `getEntityDetails(entityKey)` | `GestionRessourcesService` | — | `GET /rdf/entity`: one entity, all sources merged; the "key" is the full IRI |
| `editEntity(key, newEntity)` | `GestionRessourcesService` | open an editor | `PUT /rdf/entity`: **replaces** the internal part of the entity |
| `entitiesChanged$` | `GestionRessourcesService` | any entity change | emitted only after a SPARQL **update** (SPARQL page or question dialog) |
| `GestionRessourcesService` | everywhere | resources management | three unrelated APIs: ontology catalog, entities CRUD, **SPARQL** |
| `RicoPropertiesComponent` | `rico-properties` | RiC-O only | the *PropertySelectorDialog*, for the active tab's ontology, whatever it is |
| `predicates` / `fixedFilteredPredicates` / `filteredPredicates` | `rico-properties` | predicates | the addable **property definitions** / all of them minus `removeProperty` / those passing the value-kind filter |
| `onCheckboxChange(prop)` | `rico-properties` | a checkbox | the click on a property: closes the dialog with it |
| `getNameOfRicoTypeFromURL` / `extractEntityTypeFromIRI` / `shortIri` | 4 components | — | the local name of **any** IRI (the editor already calls it `localNameOfIri`) |
| `RangeSelectionDialogComponent.selectRange(range)` | `range-selection-dialog` | an ontology range | the **type** to create, one of the property's range types (*Choose a type*) |
| `url` / `tool` / `id` | `DataSource` model | a URL / a tool / an id | the recorded *path* (`sourceLocation`) / the importer's display label / a copy of `shortName` |
| `currentEditId` vs `updateDataSource(shortName, …)` | `gestion-sources` | an id vs a short name | the same value (the short name of the edited source) |
| `selectedFile` | `gestion-sources` | — | the RDF file picked for a **new** external source (uploaded on creation) |
| `lastResult` | `gestion-sources` | — | the import result of a sync run from the open form |
| `onImportFile()` | `gestion-sources` **and** `gestion-projets` | the same action | Datasources: *Import* button of the source form (re-import / pick a file). Projects: pick a Turtle file to import into the **internal** source |
| `selectedProject` / `originalProject` | `gestion-projets` | the selection / the original | the **editable copy** shown in the detail panel / the copy **as loaded**, to detect changes and to know the old name |
| `onProjectChange(project)` | `gestion-projets` | a project change | on each keystroke in the name of the active project, publishes the edited copy as the active project |
| `providers` / `selectedProvider` / `current` | `nl-query-dialog` | API providers | the **agents** of the glossary (their status) / the selected agent's id / its status |
| `answer` | `nl-query-dialog` | an answer | the agent's *proposal* (or a clarification request) |
| `http` / `settings` / `actions` / `matching` | matching components | `HttpClient`, settings… | injected `MatchingHttpService`, `MatchingSettingsHttpService`, `MatchingActionsService` |
| `name = nodeName` | 5 matching components | the component's name | a reference to the helper that gives an entity node's display name |
| `properties` (of a `TypeGroup`) | matching settings | RDF properties | the group's ***concepts*** (concept name → `MatchingConcept`). The JSON key becomes `concepts` too (§12.3, §12.5) |
| `equivalentGroups` | matching configuration | — | the *type groups* (JSON key, stays) |
| `cursor` | `matching-review-panel` | a DB cursor | the index of the link focused by the keyboard review |
| `q` | `matching-review-panel` | — | the search text of the link filter |

---

## 2. Glossary changes (`GLOSSARY.md`)

### 2.1 New concepts

Added to *Entities and editing* unless noted:

- **Entity summary** — one row of the entity list: IRI, name, source, editable, creation and
  modification dates (`RdfEntitySummaryDto`). What `GET /rdf/entities` returns.
- **Untyped entities** (*Not typed*) — the entities without `rdf:type`; the last entry of the
  TypeNavigator. (Already mentioned under *Type*; gets its own entry because the code needs a
  name: `loadUntypedEntitySummaries`.)
- **Preselected type / fixed type** (of a new entity) — the type the *TypeSelectorDialog*
  receives when it creates an entity: *preselected* when it comes from the type chosen in the
  TypeNavigator (it can still be removed and others added), *fixed* when it comes from *Create*
  next to a property (the type chosen among the property's range, not editable).
- **Value-kind filter** — the filter of the *PropertySelectorDialog*: *a literal*, or *an entity
  of type X* (the main types first, then the other range types).
- **Range type** — one of the types in the range of an object property; *Choose a type* asks for
  one when there are several. (Today only implied by *Domain / range*.)
- **Question field** (*Questions in natural language*) — the field of the header where a
  question is typed (Ctrl/⌘+K), with the recent questions as suggestions.
- **SPARQL hand-off** (*Questions in natural language*) — a proposal sent from the question
  dialog to the SPARQL page, run at once (SELECT) or only shown (*Open in SPARQL editor*), with
  the question it comes from so that its first run is recorded in the history.
- **Agent status** (*Questions in natural language*) — whether an agent can be used now, and why
  not (no API key, local model not running…); the source of its API key.
- **Import result** (*Importers*) — what one import answers: number of triples and the *import
  warnings*. (*Last import* is the recorded one; the import result is shown right after an
  import.)
- **Project detail panel** (*Pages*) — the right-hand panel of the Projects page, where the
  selected project is renamed, described, opened, exported or deleted.

### 2.2 Code names in existing entries

- *Projects page* → `projects-page`; *Datasources page* → `data-sources-page`; *Entities page*
  → `entities-page` (list: `entity-list`); *SPARQL page* → `sparql-page` (editor:
  `sparql-editor`); *Data matching page* → `data-matching-page`; *Matching settings page* →
  `matching-settings-page` (group editor: `type-group-editor`).
- *TypeSelectorDialog* → `type-selector-dialog`; *PropertySelectorDialog* →
  `property-selector-dialog`; *Choose a type* → `range-type-choice-dialog`.
- *Source pair* → `source-pair-list`.

### 2.3 New section "Naming in the code"

At the end of `GLOSSARY.md`, after *Dialogs*: one paragraph saying that the code is named after
these concepts, then the suffix table of §0 (page / dialog / part / both), shortened to the
first three columns.

---

## 3. Component, directory and file renames

All files of a component are renamed together (`.ts`, `.html`, `.scss`, `.spec.ts`); the
selector follows the directory. Every `import` and every `<app-…>` tag is updated.

| Current directory / class / selector | New directory / class / selector | Why |
|---|---|---|
| `gestion-projets/` `GestionProjetsComponent` `app-gestion-projets` | `projects-page/` `ProjectsPageComponent` `app-projects-page` | routed page; glossary *Projects page* |
| `gestion-sources/` `GestionSourcesComponent` `app-gestion-sources` | `data-sources-page/` `DataSourcesPageComponent` `app-data-sources-page` | routed page; glossary *Datasources page* |
| `gestion-ressources/` `GestionRessourcesComponent` `app-gestion-ressources` | `entities-page/` `EntitiesPageComponent` `app-entities-page` | routed page; glossary *Entities page* |
| `liste-entites/` `ListeEntitesComponent` `app-liste-entites` | `entity-list/` `EntityListComponent` `app-entity-list` | part of the Entities page |
| `create-entity/` `CreateEntityComponent` `app-create-entity` | `type-selector-dialog/` `TypeSelectorDialogComponent` `app-type-selector-dialog` | a dialog; the glossary already calls it *TypeSelectorDialog*; it creates an entity **or** edits the types of one |
| `rico-properties/` `RicoPropertiesComponent` `app-rico-properties` | `property-selector-dialog/` `PropertySelectorDialogComponent` `app-property-selector-dialog` | glossary *PropertySelectorDialog*; not RiC-O specific |
| `range-selection-dialog/` `RangeSelectionDialogComponent` | `range-type-choice-dialog/` `RangeTypeChoiceDialogComponent` `app-range-type-choice-dialog` | chooses a *range type* to create (the editor already names its ref `rangeTypeChoiceDialogRef`) |
| `sparql/` `SparqlComponent` `app-sparql` | `sparql-editor/` `SparqlEditorComponent` `app-sparql-editor` | the editor embedded in `sparql-page` |
| `sparql-page/` `SparqlPageComponent` | unchanged | already follows the rule |
| `ontology-manager-dialog/` `OntologyManagerDialogComponent` | `ontology-labels-dialog/` `OntologyLabelsDialogComponent` `app-ontology-labels-dialog` | edits the *ontology labels* (namespace → short name), not ontologies. Never opened: see §11 (deleting it instead is the alternative) |
| `type-selector/` `TypeSelectorComponent` | **deleted** (§11) | empty scaffold; its name collides with the TypeSelectorDialog |
| `file-viewer/` `FileViewerComponent` | unchanged | both the `/files` page and a dialog (§0) |
| `nav-bar/` `NavBarComponent` | unchanged | the shared header; `text-normalize.ts` → `question-text-normalizer.ts` (§9.2) |
| `data-matching/data-matching.component.ts` `DataMatchingComponent` `app-data-matching` | `data-matching/data-matching-page.component.ts` `DataMatchingPageComponent` `app-data-matching-page` | routed page. `data-matching/` stays as the feature folder of its parts and dialogs |
| `data-matching/matching-pair-list/` `MatchingPairListComponent` | `data-matching/source-pair-list/` `SourcePairListComponent` `app-source-pair-list` | glossary *Source pair* |
| `data-matching/matching-review-panel/`, `matching-evidence/`, `matching-comparison-dialog/`, `manual-match-dialog/`, `matching-clusters-dialog/`, `link-change-confirm-dialog/` | unchanged | already follow the rule |
| `matching-settings/matching-settings.component.ts` `MatchingSettingsComponent` `app-matching-settings` | `matching-settings/matching-settings-page.component.ts` `MatchingSettingsPageComponent` `app-matching-settings-page` | routed page (and the route guard's type in `app.routes.ts`) |
| `matching-settings/matching-group-editor/` `MatchingGroupEditorComponent` | `matching-settings/type-group-editor/` `TypeGroupEditorComponent` `app-type-group-editor` | edits one *type group* |
| `matching-settings/matching-preview-panel/`, `iri-chip-input/` | unchanged | |
| `shared/ui/confirm-dialog`, `shared/ui/source-badge` | unchanged | |

---

## 4. Services

### 4.1 Renames and splits

| Current | New | Notes |
|---|---|---|
| `services/gestion-projet.service.ts` `GestionProjetService` | `services/project-http.service.ts` `ProjectHttpService` | like `DataSourceHttpService`, `ImporterHttpService` |
| `services/gestion-ressources.service.ts` `GestionRessourcesService` | split, **methods moved unchanged**: `services/entity-http.service.ts` `EntityHttpService` (entities), `services/ontology-http.service.ts` `OntologyHttpService` (ontology catalog), `services/sparql-http.service.ts` `SparqlHttpService` (SELECT / UPDATE and the "update applied" subject) | the current name describes none of the three; the editor's field `gestionRessourcesService` becomes `entityHttpService` (+ `ontologyHttpService` in `EntityEditorDialogService`) |
| `NlQueryService` | unchanged class; members renamed (§4.3) | also holds the SPARQL hand-off and the remembered agent, so not `…HttpService` |
| `services/data-source.service.ts`, `services/data-source-mock.service.ts` | **deleted** (§11) | entirely commented out |
| `MatchingHttpService`, `MatchingSettingsHttpService`, `MatchingActionsService`, `ImporterHttpService`, `DataSourceHttpService`, `OntologyLabelsService`, `EntityEditorDialogService` | unchanged classes; a few members (§4.4–§4.6) | |

### 4.2 Methods of the former `GestionRessourcesService`

| Current | New | Goes to |
|---|---|---|
| `getTypes()` | `getOntologyCatalog()` | `OntologyHttpService` |
| `getAllEntitiesByType(typeUrl, includeSubtypes)` with a type | `getEntitySummariesOfTypes(typeIriOrIris, includeSubtypes)` | `EntityHttpService` |
| `getAllEntitiesByType('')` | `getUntypedEntitySummaries()` | `EntityHttpService` — same request (`GET /rdf/entities`, no parameter); the one call site with `''` (entities page, *Not typed*) switches to it |
| `getEntityDetails(entityKey)` | `getEntity(entityIri)` | `EntityHttpService` |
| `createEntity(entity)` | `createEntityInInternalSource(newEntityPayload)` | `EntityHttpService` |
| `editEntity(entityKey, newEntity)` | `replaceInternalPartOfEntity(entityIri, entityPayload)` | `EntityHttpService` |
| `deleteEntity(entityKey)` | `deleteEntityFromInternalSource(entityIri)` | `EntityHttpService` |
| `runSelectQuery(query, nl)` | `runSparqlSelect(sparqlQuery, questionContext)` | `SparqlHttpService` |
| `runUpdateQuery(query, nl)` | `runSparqlUpdate(sparqlUpdate, questionContext)` | `SparqlHttpService` |
| `entitiesChanged$` | `sparqlUpdateApplied$` | `SparqlHttpService` |
| `apiUrl` / `ontologyUrl` / `rdfUrl` | `sparqlApiUrl` / `ontologyApiUrl` / `rdfApiUrl` | one per new service |
| `getOntologyLabel`, `getOntologyLabel_v2`, `getTypeNameByUrl`, `getTypeUrlByName`, `getOntologyTypesAndProperties`, `getAllRicoClasses`, `getPredicatesByTypeRico`, `getPredicatesByType_V2`, `ricoGraphIri` | **deleted** (§11) | no caller, or only dead callers |

### 4.3 `NlQueryService` (`services/nl-query.service.ts`)

The glossary says *agent*, *proposal*, *question history*. The wire fields are renamed in the
same way on the backend (§12.3), so the interfaces below declare the new DTO names
(`agentId`, `proposalKind`, `sparqlOperation`…).

| Current | New |
|---|---|
| `NlClarification` | `QuestionClarification` |
| `NlHistoryContext` | `QuestionContext` (the question a SPARQL run comes from; sent as `nl`) |
| `EntityMatch` | `CandidateEntity` (an entity the agent offers when it asks *which entity*) |
| `EncodingOption` | unchanged |
| `NlQueryAnswer` | `QuestionProposal` |
| `ProviderStatus` | `AgentStatus` |
| `NlHistoryEntry` | `QuestionHistoryEntry` |
| `PendingSparql` (`query`, `type`, `autoRun`, `nl`) | `SparqlHandOff` (`sparql`, `operationKind`, `runAtOnce`, `questionContext`) |
| `apiUrl` | `nlQueryApiUrl` |
| `pendingSparql$` | `sparqlHandOffToSparqlPage$` |
| `status()` | `getAgentStatuses()` |
| `translate(requestId, provider, question, clarifications)` | `translateQuestion(translationRequestId, agentId, question, clarifications)` |
| `cancel(requestId)` | `cancelTranslation(translationRequestId)` |
| `saveKey(provider, apiKey)` / `deleteKey(provider)` | `saveApiKey(agentId, apiKey)` / `deleteSavedApiKey(agentId)` |
| `history()` / `deleteHistoryEntry(id)` | `getQuestionHistory()` / `deleteQuestionHistoryEntry(historyEntryId)` |
| `lastProvider()` / `rememberProvider(id)` | `lastUsedAgentId()` / `rememberLastUsedAgentId(agentId)` |

### 4.4 `ProjectHttpService` (former `GestionProjetService`)

| Current | New |
|---|---|
| `API_BASE` | `projectsApiUrl` |
| `_activeProject$` / `activeProject$` | `activeProjectSubject` / `activeProject$` |
| `getAllProjects()` | `getProjectsWithDetails()` |
| `getActiveProject()` | `reloadActiveProject()` (asks `/projects/current` **and** publishes it) |
| `updateProject(oldProjectName, newProject)` | `updateProjectNameAndDescription(currentProjectName, nameAndDescription)` |
| `setActiveProject(project)` | `publishActiveProject(project)` |
| `importBackUpProject(file)` | `importProjectBackupZip(backupZipFile)` |
| `importTurtleSource(file)` | `importRdfFileIntoInternalSource(rdfFile)` |
| `exportInternalDataSource()` | `exportInternalDataSourceAsTurtle()` |
| `exportBackup()` | `exportProjectBackupZip()` |
| `handleError(error, message)` | `showErrorAndRethrow(httpError, fallbackMessage)` |
| `currentActiveProject` | **deleted** (§11, no reader) |
| model `OpenProjectRequest` | `OpenOrCreateProjectRequest` (both endpoints take it) |
| model `ProjectDisplay` | **deleted** (§11, unused) |

### 4.5 `DataSourceHttpService` and the `DataSource` model

The frontend model renames its fields after what they hold. With §12.3 the backend DTO takes
the same names (`displayName`, `sourceLocation`, `kind`, `lastSyncedAt`…), so the mapping
(`toDataSource`) keeps only what the frontend computes (dates, the importer label).

| Current | New | Note |
|---|---|---|
| `DataSource.url` | `sourceLocation` | the recorded *path* (backend `sourceLocation`); the form control `url` too (§8) |
| `DataSource.tool` | `importerLabel` | display label of the importer ("RDF file", plugin name, or the stored value) |
| `DataSource.name` | `displayName` | backend `longName`; *Display name* in the form |
| `DataSource.id` | **removed**, uses switch to `shortName` | always equal to `shortName` (§14); the backend `DataSourceDto.id` goes too (§12.3) |
| `DataSource.previousImportDates`, `recordCount` | unchanged (see §14: never sent by the backend) | |
| `CreateInternalDataSourceRequest` | `DataSourceFormValue` | it is the form value, used for internal **and** external creation; `filePath`, `delimiter`, `subjectColumn`, `tool` are never set (§11) |
| `CreateExternalDataSourceRequest` (`dataSource`, `file`, `settings`) | `CreateExternalDataSourceRequest` (`dataSourceFormValue`, `uploadedRdfFile`, `importerSettings`) | |
| `ImportRequest`, `DataSourceStats` | **deleted** (§11, unused) | |
| `mapBackendToFrontend` / `mapSingleBackendToFrontend` | `toDataSources(dataSourceDtos)` / `toDataSource(dataSourceDto)` | |
| `importerLabel(source)` | `importerLabelOf(dataSourceDto)` | |
| `refreshDataSources()` | `reloadDataSources()` | |
| `handleError` | `toErrorWithBackendMessage` | |
| `ImporterHttpService.load()` | `loadImporters()` | `rescan()` → `rescanPluginDirectories()` |
| `ImporterHttpService.importers$` | **deleted** (§11, no subscriber) | |

### 4.6 Matching services (`matching-http`, `matching-settings-http`, `matching-actions`)

Mostly clear already; only the names that need a second look:

| Current | New |
|---|---|
| `MatchingHttpService.links(query)` | `getLinks(linkQuery)` |
| `MatchingHttpService.action(linkId, action, dryRun, note)` | `applyLinkAction(linkId, linkAction, dryRun, note)` |
| `MatchingHttpService.bulkAction(ids, …)` | `applyLinkActionToLinks(linkIds, …)` |
| `MatchingHttpService.compare(…)` | `comparePair(…)` |
| `MatchingHttpService.entities(…)` | `searchMatchableEntities(…)` |
| `MatchingHttpService.clusters(minSize)` | `getClusters(minimumClusterSize)` |
| `MatchingSettingsHttpService.get()` / `getDefault()` | `getConfiguration()` / `getDefaultConfiguration()` (the second has no caller, §11) |
| `MatchingSettingsHttpService.types()` / `predicates(types)` | `getTypeCandidates()` / `getPredicateCandidates(typeIris)` |
| `MatchingSettingsHttpService.save` / `reset` / `validate` / `coverage` / `preview` | `saveConfiguration` / `resetConfigurationToDefault` / `validateConfiguration` / `getGroupCoverage` / `previewConfiguration` |
| `MatchingSettingsHttpService.exportFile` / `importFile` | `exportConfigurationFile` / `parseConfigurationFile` (it parses, does not save) |
| `MatchingActionsService.changed$` | `linksChanged$` |
| `MatchingActionsService.applyBulk(ids, action)` | `applyActionToLinks(linkIds, linkAction)` |
| `MatchingActionsService.withConfirmation(dryRun, apply, …)` | `dryRunThenConfirmThenApply(dryRunRequest, applyRequest, …)` |
| `MatchingActionsService.report(result, undo)` | `showResultWithUndo(linkChangeResult, undoRequest)` |
| model `PairOverview` | `SourcePairOverview` |

---

## 5. Models

| Current | New | Note |
|---|---|---|
| `models/ressource.ts` `Entity`, `EntityType`, `Association` | **deleted** (§11); replaced where used by `models/entity-summary.model.ts` `EntitySummary` | `Entity` (`titre`, `statut`, `type: 'Event' \| 'Person'…`) is an early mock: what the list receives is `RdfEntitySummaryDto` (`entityKey`, `iri`, `label`, `source`, `editable`, `creationDate`, `modificationDate`, `matchedTypes`). Typing only |
| `models/ontology-labels.ts` `ONTOLOGY_LABELS`, `getOntologyList()` | `DEFAULT_ONTOLOGY_LABELS`, `getOntologyList` **deleted** (§11, no caller) | the copy inside `create-entity` is deleted too (§6.1) |
| `models/type-chip.model.ts` | unchanged | done with the editor |
| `models/matching.model.ts` | `PairOverview` → `SourcePairOverview` (§4.6); the rest unchanged (wire shapes) | |

---

## 6. Dialogs of the entity editor

### 6.1 `create-entity` → `type-selector-dialog` (`TypeSelectorDialogComponent`)

**Dialog data**, typed as a new exported `TypeSelectorDialogData` (today `any`), updated at the
three call sites (editor ×2, entity list ×2):

| Current key | New key | Sent by |
|---|---|---|
| `ontologiesData` | `ontologyCatalog` | all |
| `types` | `typeChipsToEdit` | editor, *edit the types* |
| `update` | `isEditingTypesOfExistingEntity` | editor, *edit the types* |
| `fullType` | `fixedTypeIriOfNewEntity` | editor, *Create* next to a property |
| `type` | `preselectedTypeIriOfNewEntity` | entity list, *New <type>* |
| `ontology: "ont"` | **deleted** (never read) | entity list |

**Members**

| Current | New |
|---|---|
| `entityForm` | `typeAndNameForm` |
| form control `entityType` | `chosenTypeIri` |
| form control `propertyValue` | `newEntityName` |
| `typeMode` | `chosenOntologyNameOrCustom` |
| `selectedOntology` | `chosenOntologyCatalogEntry` |
| `availableTypes` | `givenTypeIrisOfNewEntity` (the fixed or preselected type, shown read-only) |
| `listSelectedTypes` | `chosenTypeChips` |
| `dialogData` / `inputData` / `data` | `injectedDialogData` / `inputData` (deleted with the inline mode, §11) / `typeSelectorDialogData` |
| `closed` (`@Output`) | **deleted** with the inline mode (§11; no listener) |
| `ontologyService` | `entityHttpService` |
| `fb` | `formBuilder` |
| `extractEntityTypeFromIRI(iri)` | `localNameOfIri(iri)` |
| `removeChip(typeName)` | `removeTypeChipByLabel(typeChipLabel)` |
| `canCreate` | `canCreateEntity` |
| `getName(ontology)` | `ontologyNameOf(ontologyCatalogKeyValue)` |
| `checkOneTypePerOntology(ontologyName)` | `hasTypeChipOfOntology(ontologyName)` |
| `setSelectedOntology(ontology)` | `chooseOntology(ontologyCatalogEntryOrNullForCustom)` |
| `setTypeMode(mode)` | `setChosenOntologyNameAndResetTypeControls(ontologyNameOrCustom)` |
| `ontologyOrderComparator` | `ricoFirstThenByNameComparator` (same as the entities page; kept as two copies, §14) |
| `cancelNewEntity()` | `cancelAndClose()` (also used when editing types) |
| `saveNewEntity()` | `createEntityOrResetFormAfterTypeEdit()` (§14: it does both) |
| `closeWithData()` | `closeWithEditedTypeChips()` |
| in `saveNewEntity`: `types`, `property`, `payload`, `res` | `typesOfNewEntity`, `namePropertyOfNewEntity`, `newEntityPayload`, `createdEntity` |
| template: `selectedType`, `t` | `typeChip`, `typeIri` / `typeDefinition` (the "Other" group iterates objects, the others IRIs) |
| `ONTOLOGY_LABELS`, `OntologyLabels`, `ontologyList`, `getOntologyList`, `selectedEntity`, `customSource`, `setCustomSource`, `resolvedTypeUri`, `allPossibleRanges`, `newAssociation`, `customFieldsArray`, `addCustomField`, `removeCustomField`, form controls `customTypeUri`, `customTypeUrl`, `associatedWith`, `customFields`, `properties`, `cdr`, `dialog` | **deleted** (§11) |

### 6.2 `rico-properties` → `property-selector-dialog` (`PropertySelectorDialogComponent`)

Dialog data typed as `PropertySelectorDialogData`; the editor's call site follows.

| Current | New |
|---|---|
| data `predicates` | `addablePropertyDefinitions` (the editor's own variable name) |
| data `predefinedRanges` | `mainTypeIrisOfOntology` (the ontology's *mainTypes*) |
| data `removeProperty` | `removePropertyLocalNames` |
| data `hierarchy` | **deleted** (never read) |
| `predicates` | `addablePropertyDefinitions` |
| `removeProperty` | `removePropertyLocalNames` |
| `predefinedRanges` | `mainTypeIrisInRanges` (after filtering: the main types that are a range of some property) |
| `remainingRanges` | `otherRangeTypeIris` |
| `fixedFilteredPredicates` | `proposablePropertyDefinitions` |
| `filteredPredicates` | `propertyDefinitionsPassingValueKindFilter` |
| `selectedFilter` | `valueKindFilter` (`'literal'`, a range type IRI, or null) |
| `getNameOfRicoTypeFromURL(url)` | `localNameOfIri(iri)` |
| `onFilterChange(filter)` | `applyValueKindFilter(valueKindFilter)` |
| `onRangeChange(event)` | `onOtherRangeTypeSelected(selectChangeEvent)` |
| `onCheckboxChange(prop)` | `closeWithChosenPropertyDefinition(propertyDefinition)` |
| locals `allRanges`, `pred`, `p`, `r`, `range` | `rangeTypeIrisOfAllProperties`, `propertyDefinition`, `propertyDefinition`, `rangeType`, `rangeTypeIri` |
| template `prop`, `predefinedRange`, `remainingRange` | `propertyDefinition`, `mainTypeIri`, `otherRangeTypeIri` |

### 6.3 `range-selection-dialog` → `range-type-choice-dialog` (`RangeTypeChoiceDialogComponent`)

| Current | New |
|---|---|
| data `{ ranges: any[] }` | `RangeTypeChoiceDialogData { rangeTypeChoices: { uri; localName }[] }` (the editor already builds `rangeTypeChoices`) |
| `selectRange(range)` | `closeWithChosenRangeType(rangeTypeChoice)` |
| template `range` | `rangeTypeChoice` |

### 6.4 `file-viewer`

| Current | New |
|---|---|
| `data` | `fileViewerDialogData` (`{ path, readOnly }` or a bare path) |
| `isDialogRoot` | `isOpenedAsDialog` |
| `readOnly` | `isReadOnlyFileLink` |
| `canSelectFile` | `canChooseFileWithElectron` |
| `filePath` / `fileUrl` / `safeUrl` / `fileType` | `shownFilePath` / `shownFileUrl` / `trustedShownFileUrl` / `shownFileKind` |
| type `FileType` | `PreviewableFileKind` |
| `detectFileType(path)` | `previewableFileKindOf(filePath)` |
| `openFile(pathParam)` | `showFileOrChooseOne(filePathOrEmptyToChoose)` |
| `closeAndReturn()` | `closeWithShownFilePath()` |
| `filePathChange` (`@Output`) | **deleted** (§11, no listener) |
| `sanitizer` | `domSanitizer` |

### 6.5 Call sites in the entity editor

Only the names that cross the boundary change: `CreateEntityComponent` →
`TypeSelectorDialogComponent`, `RicoPropertiesComponent` → `PropertySelectorDialogComponent`,
`RangeSelectionDialogComponent` → `RangeTypeChoiceDialogComponent`, the dialog data keys above,
`gestionRessourcesService` → `entityHttpService` and its method names (§4.2).

---

## 7. Entities page

### 7.1 `gestion-ressources` → `entities-page` (`EntitiesPageComponent`)

| Current | New |
|---|---|
| `expanded` / `collapsed` | `typeNavigatorKeysExpandedByUser` / `typeNavigatorKeysCollapsedByUser` |
| `isOpen(key)` / `toggle(key)` | `isTypeNavigatorNodeExpanded(navigatorKey)` / `toggleTypeNavigatorNode(navigatorKey)` (a key is a namespace, or `namespace\|section name`) |
| `RICO_KEY` | `RICO_NAMESPACE_WITHOUT_HASH` |
| `getOntologySections(ontology)` | `typeNavigatorSectionsOf(ontologyCatalogEntry)` |
| `typeCollator` | `typeLocalNameCollator` |
| `sortOntologySections(data)` | `sortTypeNavigatorSectionsByLocalName(ontologyCatalog)` |
| `extractEntityTypeFromIRI(iri)` | `localNameOfIri(iri)` |
| `getLength(ontology)` | `typeCountInTypeNavigator(ontologyCatalogEntry)` |
| `ontologyOrderComparator` | `ricoFirstThenByNameComparator` |
| `untypedSelected` | `isUntypedEntitiesEntrySelected` |
| `loaded` | `isOntologyCatalogLoaded` |
| `ontologyLabels` | `ontologyCatalog` |
| `formattedEntities` | `entitySummariesOfSelectedType` |
| `selectedType` | `typeIriSelectedInNavigator` |
| `selectedOntology` | `ontologyNameOfSelectedType` |
| `isLoadingEntities` | `areEntitySummariesLoading` |
| `selectedEntity` | `entitySummaryToOpen` (only the IRI is used) |
| `openEntityEditorDialog()` | `openEntityEditorDialogForEntitySummary()` |
| `handleChildData(data)` | `onEntityOpenRequested(entitySummary)` |
| `onEntityCreated()` | `reloadEntitySummariesOfCurrentSelection()` (also used after a SPARQL update) |
| `getAllEntitiesWithoutType()` | `loadUntypedEntitySummaries()` |
| `getAllEntitiesByPath(ontology_name, entity_type)` | `loadEntitySummariesOfType(ontologyName, typeIri)` |
| `entitiesChangedSub` | `sparqlUpdateAppliedSubscription` |
| `ontologyService` / `cdr` | `entityHttpService` + `ontologyHttpService` / `changeDetectorRef` |
| `allRicoClasses`, `filteredEntityTypes`, `previousSelectedEntity`, `detailTab`, `showPersonForm`, `expandedIndex`, `getOntologyTypesAndProperties`, `backToPreviousEntity`, `selectEntity`, `editEntity`, `saveEntity`, `exportData`, `getIconPath`, unused `dialog` / `router`, imports of `GestionProjetsComponent`, `error from 'console'`, `FormBuilder`… | **deleted** (§11) |
| template `ontology`, `section`, `entityType` | `ontologyCatalogKeyValue`, `typeNavigatorSection`, `typeIri` |

### 7.2 `liste-entites` → `entity-list` (`EntityListComponent`)

| Current | New |
|---|---|
| `@Input() allEntities` | `entitySummaries` |
| `@Input() ontologiesData` | `ontologyCatalog` |
| `@Input() selectedType` | `typeIriSelectedInNavigator` |
| `@Input() isLoading` | `areEntitySummariesLoading` |
| `@Output() selectedEntity` | `entityOpenRequested` |
| `@Output() entityCreated` | unchanged |
| `openCreateEntityDialog_withType()` | `openTypeSelectorDialogToCreateEntityOfSelectedType()` |
| `openCreateEntityDialog_withoutType()` | `openTypeSelectorDialogToCreateEntity()` |
| `dialog` / `dialogRef` / `result` | `matDialog` / `typeSelectorDialogRef` / `createdEntity` |
| `clearTypeFilter()` | `clearTypeShownInList()` (§14: it only clears the badge) |
| `selectEntity(entity)` | `requestOpeningEntity(entitySummary)` |
| `trackByEntityId(index, entity)` | `trackEntitySummary(index, entitySummary)` (body unchanged, §14) |
| `searchQuery` | `entitySearchText` |
| `sortColumn` / `sortAscending` | `entitySortColumn` / `isEntitySortAscending` |
| `onSearch()`, `clearSearch()`, `sortBy()`, `toggleSortOrder()`, `clearAllFilters()`, `applyAllFilters()` | `onEntitySearchTextChanged()`, `clearEntitySearchText()`, `sortEntitySummariesBy()`, `toggleEntitySortOrder()`, `clearTypeAndSearchFilters()`, `applyEntitySearchAndSort()` — all are no-ops today (§14); renamed after what they are meant to do |
| `extractEntityTypeFromIRI(iri)` | `localNameOfIri(iri)` |
| `typeSearchQuery`, `filterByType`, `onTypeSearch`, `sortEntities`, the commented code, the import of `Entity` | **deleted** (§11) |
| template `entity` | `entitySummary` |

---

## 8. Datasources page — `gestion-sources` → `data-sources-page` (`DataSourcesPageComponent`)

| Current | New |
|---|---|
| `selectedDataSource` | `dataSourceInDetailPanel` |
| `expandedHistory` / `toggleHistory(sourceId)` | `shortNameOfDataSourceWithImportHistoryShown` / `toggleImportHistory(dataSourceShortName)` |
| `showForm` | `isDataSourceFormShown` |
| `isEditing` | `isEditingExistingDataSource` |
| `currentEditId` | `shortNameOfEditedDataSource` |
| `isFileLoading` | **deleted** (§11, written, never read) |
| `dataSourceForm` | unchanged; control `url` → `sourceLocation`, `name` → `displayName` (matching §4.5) |
| `showFilterMenu` / `toggleFilterMenu()` | `isFilterMenuShown` / unchanged |
| `filterType` / `applyTypeFilter(type)` | `internalOrExternalFilter` / `applyInternalOrExternalFilter(kind)` |
| `filterTool` / `applyToolFilter(tool)` / `getAvailableTools()` | `importerLabelFilter` / `applyImporterLabelFilter(importerLabel)` / `importerLabelsInUse()` |
| `searchTerm` | `dataSourceSearchText` |
| `getFilteredSources()` | `dataSourcesPassingFilters()` |
| `showExportMenu` | `isExportMenuShown` |
| `selectedFile` | `rdfFileForNewExternalSource` |
| `pendingReimport` | `dataSourceAwaitingReimportFile` |
| `rdfFileAccept` | `acceptedRdfFileExtensions` |
| `importers` | `importersAndPluginProblems` (the whole `GET /importers` answer) |
| `missingImporter` | `storedImporterWithoutPlugin` |
| `lastResult` / `showResultWarnings` | `importResultOfFormSync` / `areImportResultWarningsShown` |
| `canUseElectronDialogs` | unchanged |
| `rdfFileInput` / `configFileInput` / `reimportFileInput` | `newSourceRdfFileInput` / `dataSourcesConfigurationFileInput` / `reimportRdfFileInput` |
| `dataSourceService` / `importerService` / `fb` / `dialog` | `dataSourceHttpService` / `importerHttpService` / `formBuilder` / deleted (unused) |
| `loadImporters()` | unchanged |
| `importerChoices()` | `importersOfferedInDropDown()` |
| `currentImporter()` | `importerChosenInForm()` |
| `isPlugin()` | `isPluginChosenInForm()` |
| `pathLabel()` | `sourceLocationFieldLabel()` |
| `acceptsDirectory()` / `acceptsFile()` | `chosenImporterReadsDirectory()` / `chosenImporterReadsFile()` |
| `optionsGroup` | `importerOptionsFormGroup` |
| `isBooleanOption(option)` | `isCheckboxImporterOption(importerOption)` |
| `buildOptionControls(importerId)` | `buildImporterOptionControls(importerId)` |
| `importerSettings()` | `importerSettingsFromForm()` |
| `effectiveBaseIri()` | `baseIriUsedByNextImport()` |
| `baseIriChanges()` | `isBaseIriChangedAfterFirstImport()` |
| `pluginDirectory()` / `pluginErrors()` | `userPluginDirectory()` / `pluginProblemsThatAreErrors()` |
| `fileName(path)` | `fileNameOfPath(path)` |
| `rescanPlugins()` | `rescanPluginDirectories()` |
| `turnToRawRdf()` | unchanged (the button's words) |
| `choosePath(kind)` | `chooseSourceLocationWithElectron(fileOrDirectory)` |
| `onImportFile()` | `onDataSourceFormImportButton()` |
| `editedSource()` | `editedExternalDataSource()` |
| `onRdfFileSelected(event)` | `onNewSourceRdfFileChosen(fileChangeEvent)` |
| `pathOf(file)` | `absolutePathOfFileFromElectron(file)` |
| `onConfigFileSelected(event)` | `onDataSourcesConfigurationFileChosen(fileChangeEvent)` |
| `loadDataSources()` | unchanged |
| `openCreateForm()` / `openEditForm(dataSource)` / `cancelForm()` | `openDataSourceFormToCreate()` / `openDataSourceFormToEdit(dataSource)` / `closeDataSourceForm()` |
| `resetImporterState()` | `resetImporterPartOfForm()` |
| `onSubmit()` | `submitDataSourceForm()` |
| `createDataSource(data)` / `updateDataSource(shortName, data, settings)` / `deleteDataSource(dataSource)` | `createDataSourceFromForm(dataSourceFormValue)` / `updateDataSourceFromForm(dataSourceShortName, dataSourceFormValue, importerSettings)` / `confirmAndDeleteDataSource(dataSource)` |
| `describeImport(result)` | `importResultSummary(importResult)` |
| `reimportSource(dataSource)` | `reimportDataSourceFromList(dataSource)` |
| `syncSource(dataSource, file, sourceLocation, settings)` | `synchronizeExternalDataSource(dataSource, uploadedRdfFile, sourceLocation, importerSettings)` |
| `isMissingFileError(error)` | `isUnusableSourceLocationError(error)` |
| `pickFileForReimport(dataSource)` / `onReimportFileSelected(event)` | `chooseRdfFileToReimport(dataSource)` / `onReimportRdfFileChosen(fileChangeEvent)` |
| `selectDataSource(source)` / `closeDetail()` | `showDataSourceInDetailPanel(dataSource)` / `closeDataSourceDetailPanel()` |
| `isExternal()` | `isExternalSourceChosenInForm()` |
| `showNotification(message, type)` | `showSnackbar(message, severity)` |
| `canCreateInternalSource()` | `hasNoInternalDataSourceYet()` |
| `resetFilters()` | unchanged |
| `exportAsJSON()` / `exportAsCSV()` / `exportConfiguration()` | `downloadFilteredDataSourcesAsJson()` / `downloadFilteredDataSourcesAsCsv()` / `downloadDataSourcesConfiguration()` |
| the commented-out code (`setupConditionalValidation`, `validateConfigStructure`, `confirmImport`, `importConfiguration`, `showImportSummary`), `MatCardModule`/`MatTableModule`… imports if unused | **deleted** (§11) |
| template `source` | `dataSource` |

---

## 9. Projects page, header, SPARQL

### 9.1 `gestion-projets` → `projects-page` (`ProjectsPageComponent`)

| Current | New |
|---|---|
| `projects` / `filteredProjects` / `paginatedProjects` | `allProjects` / `projectsMatchingSearchSorted` / `projectsOnCurrentPage` |
| `activeProject` | unchanged |
| `selectedProject` | `projectEditedInDetailPanel` |
| `originalProject` | `projectAsLoadedInDetailPanel` |
| `isLoading` | `isProjectRequestRunning` |
| `showCreateModal` / `projectForm` | `isNewProjectModalShown` / `newProjectForm` |
| `searchTerm` / `sortField` / `sortAsc` | `projectSearchText` / `projectSortField` / `isProjectSortAscending` |
| `currentPage` / `pageSize` | `currentProjectPageIndex` / `projectsPerPage` |
| `fileInput` / `zipInput` | `internalSourceRdfFileInput` / `backupZipFileInput` |
| `pendingImportProject` | `projectAwaitingRdfFileImport` |
| `fb` / `projectService` | `formBuilder` / `projectHttpService` |
| `onImportFile(project)` | `chooseRdfFileToImportIntoInternalSource(project)` |
| `onFileSelected(event)` | `onInternalSourceRdfFileChosen(fileChangeEvent)` |
| `onImportBackUpProject(project)` | `chooseBackupZipToImport()` (the argument is never used, §14) |
| `onBackupSelected(event)` | `onBackupZipChosen(fileChangeEvent)` |
| `saveViaElectron(blob, filename)` / `saveViaBrowser(blob, filename)` | `saveBlobWithElectronDialog(blob, fileName)` / `downloadBlobInBrowser(blob, fileName)` |
| `onExportInternal()` / `onExportBackup()` | `exportInternalDataSourceAsTurtle()` / `exportProjectBackupZip()` |
| `buildForm()` | `buildNewProjectForm()` |
| `loadAll()` / `refreshAll()` | `reloadProjectsAndActiveProject()` (the alias `refreshAll` is removed, the template calls it directly) |
| `onProjectChange(project)` | `publishEditedProjectAsActiveProject(editedProject)` (what it does, §14) |
| `updateProject()` | `saveProjectDetailEdits()` |
| `onDeleteProject(projectName)` | `confirmAndDeleteProject(projectName)` |
| `onOpenProject(project)` | `openProjectAndGoToEntitiesPage(project)` |
| `onCloseProject()` | `closeActiveProject()` |
| `openCreateModal()` / `closeCreateModal()` / `onSubmitProject()` | `openNewProjectModal()` / `closeNewProjectModal()` / `createProjectFromForm()` |
| `goToSources()` | `navigateToDataSourcesPage()` |
| `selectProject(project)` / `closeDetail()` | `toggleProjectDetailPanel(project)` / `closeProjectDetailPanel()` |
| `isProjectDirty()` | `hasUnsavedProjectDetailEdits()` |
| `onSearch()` / `onSort()` / `toggleSortOrder()` | `onProjectSearchTextChanged()` / `onProjectSortFieldChanged()` / `toggleProjectSortOrder()` |
| `applyFilters()` / `updatePagination()` | `filterAndSortProjects()` / `sliceProjectsOfCurrentPage()` |
| `totalPages` / `pageNumbers` / `paginationStart` / `paginationEnd` | `projectPageCount` / `projectPageIndexes` / `firstProjectIndexOfPage` / `endProjectIndexOfPage` |
| `prevPage()` / `nextPage()` / `goToPage(p)` / `onPageSizeChange()` | `showPreviousProjectPage()` / `showNextProjectPage()` / `showProjectPage(pageIndex)` / `onProjectsPerPageChanged()` |
| `goToFiles()`, `formName` | **deleted** (§11; only referenced from commented-out HTML) |
| locals `result`, `term`, `valA`, `valB`, `p`, `res`, `success_message`, `a` | `matchingProjects`, `lowerCaseSearchText`, `sortValueOfFirst`, `sortValueOfSecond`, `project`, `backupImportResponse`, (unused, deleted), `downloadLink` |

### 9.2 `nav-bar` (`NavBarComponent`, unchanged)

| Current | New |
|---|---|
| `askInput` | `questionFieldInput` |
| `autocomplete` | `questionFieldAutocompleteTrigger` |
| `question` | `questionFieldText` |
| `recent` | `recentQuestionHistoryEntries` (null = not loaded yet) |
| `projectSub` / `hasProject` | `activeProjectSubscription` / `isProjectOpen` |
| `projectService` / `dialog` / `nlQuery` | `projectHttpService` / `matDialog` / `nlQueryService` |
| `onCloseProject()` | `closeActiveProject()` |
| `onGlobalKeydown(event)` | `focusQuestionFieldOnCtrlOrCmdK(keyboardEvent)` |
| `onFocus()` | `loadRecentQuestionsOnFirstFocus()` |
| `suggestions` | `recentQuestionSuggestions` (locals `words`, `seen`, `out`, `e`, `q` → `typedWords`, `questionsAlreadySuggested`, `suggestedQuestions`, `historyEntry`, `normalizedHistoryQuestion`) |
| `onEnter()` / `onEscape()` | `onEnterInQuestionField()` / `clearAndLeaveQuestionField()` |
| `ask()` | `openQuestionDialog()` |
| `text-normalize.ts` `TextNormalize.words(s)` | `question-text-normalizer.ts` `QuestionTextNormalizer.accentFreeLowerCaseWords(text)` |

### 9.3 `nl-query-dialog` (`NlQueryDialogComponent`, unchanged)

| Current | New |
|---|---|
| `questionBox` | `questionTextarea` |
| `providers` / `selectedProvider` / `current` | `agentStatuses` / `selectedAgentId` / `selectedAgentStatus` |
| `paidProviders` / `noPaidAgent` / `otherAvailable` | `paidAgentStatuses` / `isNoPaidAgentAvailable` / `otherAvailableAgentStatuses` |
| `answer` | `proposal` |
| `error` | `errorMessage` |
| `translating` / `running` | `isTranslating` / `isApplyingProposal` |
| `elapsed` / `timer` | `secondsSinceTranslationStarted` / `translationSecondsTimer` |
| `requestId` / `translateSub` | `translationRequestId` / `translationSubscription` |
| `showLookups` / `showHistory` / `showExamples` | `areLookupsShown` / `isQuestionHistoryShown` / `areBuiltinAgentExamplesShown` |
| `history` / `confirmDeleteId` | `questionHistoryEntries` / `historyEntryIdAwaitingSecondClick` |
| `keyEditing` / `keyValue` / `keyError` / `keySaving` | `agentIdWithApiKeyBeingEdited` / `typedApiKey` / `apiKeyErrorMessage` / `isSavingApiKey` |
| `builtinExamples` | `builtinAgentExampleQuestions` |
| `nlQuery` / `gestionService` / `cdr` | `nlQueryService` / `sparqlHttpService` + `entityHttpService` / `changeDetectorRef` |
| `loadStatus(then)` | `loadAgentStatuses(afterLoad)` |
| `defaultProvider()` | `defaultAgentId()` |
| `onProviderChange(id)` / `switchTo(providerId)` | `selectAgent(agentId)` / `switchToAgent(agentId)` (same body; kept as two names because the template uses both, see §14) |
| `startKeyEdit(providerId)` / `saveKey()` / `deleteKey(providerId)` | `startEditingApiKey(agentId)` / `saveTypedApiKey()` / `deleteSavedApiKey(agentId)` |
| `onQuestionKeydown(event)` | `translateOnCtrlOrCmdEnter(keyboardEvent)` |
| `translate()` / `cancelTranslation()` | `translateQuestion()` / unchanged |
| `pickCandidate(c)` / `pickEncoding(o)` | `clarifyWithCandidateEntity(candidateEntity)` / `clarifyWithEncodingOption(encodingOption)` |
| `rephrase()` / `useExample(example)` | `clearProposalToRephrase()` / `useBuiltinAgentExample(exampleQuestion)` |
| `nlContext()` | `questionContextOfProposal()` |
| `run()` | `runOrApplyProposal()` |
| `openInEditor()` | `openProposalInSparqlPage()` |
| `copy()` / `close()` | `copyProposalSparqlToClipboard()` / unchanged |
| `done(message)` | `showSnackbarAndClose(message)` |
| `toggleHistory()` / `loadHistory()` | `toggleQuestionHistory()` / `loadQuestionHistory()` |
| `reuse(entry)` / `deleteEntry(entry)` | `reuseHistoryQuestion(historyEntry)` / `deleteHistoryEntryOnSecondClick(historyEntry)` |
| `isCorrected(entry)` / `agentLabel(id)` | `isHistoryEntryCorrected(historyEntry)` / `agentLabelOf(agentId)` |
| `isKeyError` | `isErrorAboutApiKeyOrQuota` |
| `startTimer()` / `stopTimer()` | `startTranslationSecondsTimer()` / `stopTranslationSecondsTimer()` |
| `newRequestId()` / `errorText(err)` / `shortIri(iri)` | `newTranslationRequestId()` / `errorMessageOf(httpError)` / `localNameOfIri(iri)` |
| locals `a`, `s`, `h`, `c`, `o`, `target` | `proposal`, `agentStatusesAnswer`, `questionHistory`, `candidateEntity`, `encodingOption`, `targetEntityIri` |

### 9.4 `sparql` → `sparql-editor` (`SparqlEditorComponent`)

| Current | New |
|---|---|
| `query` | `sparqlText` |
| `nlContext` | `questionContextOfSparqlText` |
| `pendingSub` | `sparqlHandOffSubscription` |
| `results` / `columns` | `selectResultRows` / `selectResultColumns` |
| `error` / `loading` / `hasRun` / `updateSuccess` | `errorMessage` / `isRunning` / `hasRunAtLeastOnce` / `wasUpdateApplied` |
| `selectedType` / `queryTypes` | `operationKind` / `operationKinds` |
| `viewMode` | `selectResultView` |
| `activeTabClass` / `inactiveTabClass` | `activeOperationKindButtonClass` / `inactiveOperationKindButtonClass` |
| `examples` / `loadExample(ex)` | `exampleSparqlQueries` / `loadExampleSparqlQuery(exampleSparqlQuery)` |
| `clearAll()` / `clearResults()` | `clearSparqlTextAndResults()` / `clearResults()` |
| `runQuery()` | `runSparqlText()` (local `normalizedQuery` → `sparqlWithUnescapedQuotes`, `nl` → `questionContext`) |
| `errorText(err)` | `errorMessageOf(httpError)` |
| `openEntityIfExists(iri)` | `openEntityEditorIfEntityStillExists(entityIri)` |
| `gestionService` / `cdr` | `sparqlHttpService` + `entityHttpService` / `changeDetectorRef` |
| template `t`, `ex`, `col`, `row` | `kind`, `exampleSparqlQuery`, `column`, `resultRow` |

### 9.5 `ontology-manager-dialog` → `ontology-labels-dialog` (`OntologyLabelsDialogComponent`)

(Only if it is kept, see §11.)

| Current | New |
|---|---|
| `ontologies` | `ontologyLabelRows` (`{ namespace, label }`, was `{ url, label }`) |
| `form` / `fb` | `newOntologyLabelForm` / `formBuilder` |
| `ontologyService` | `ontologyLabelsService` |
| `updateLabel(url, newLabel)` / `delete(url)` / `add()` | `updateOntologyLabel(namespace, newLabel)` / `deleteOntologyLabel(namespace)` / `addOntologyLabelFromForm()` |
| `OntologyLabelsService.addOntology` / `deleteOntology` / `updateLabel` / `getLabels` / `labelsSubject` | `addOntologyLabel` / `deleteOntologyLabel` / `updateOntologyLabel` / `getOntologyLabels` / `ontologyLabelsSubject` (params `url` → `namespace`) |

---

## 10. Data matching

The matching code is recent and mostly clear; the changes are the shared patterns.

### 10.1 In every matching component

| Current | New |
|---|---|
| `private http: MatchingHttpService` | `matchingHttpService` |
| `private settings: MatchingSettingsHttpService` | `matchingSettingsHttpService` |
| `private actions: MatchingActionsService` | `matchingActionsService` |
| `private matching: MatchingHttpService` (settings page) | `matchingHttpService` |
| `name = nodeName` (template helper) | `nodeName = nodeName` (templates: `name(x)` → `nodeName(x)`) |
| `public ref: MatDialogRef<…>` (dialogs) | `dialogRef` |
| `loading` / `running` / `error` | `isLoading` / `isRunning` / `errorMessage` |
| single-letter lambdas over links / pairs / nodes / groups (`l`, `p`, `n`, `g`, `c`, `o`, `r`, `s`, `x`, `env`) in non-trivial bodies | `link`, `sourcePair`, `node`, `typeGroup`, `concept`/`cluster`/`comparison` (by context), `overview`, `result`, `summary`, `issue`, `configurationEnvelope` |

### 10.2 `data-matching` page (`DataMatchingPageComponent`)

| Current | New |
|---|---|
| `selected` / `selectPair(p)` | `selectedSourcePair` / `selectSourcePair(sourcePair)` |
| `typeGroups` | `typeGroupIdsAndLabels` |
| `initialTab` / `onTab(tab)` | `initialReviewTab` / `onReviewTabChanged(reviewTab)` |
| `runningAll` / `runAll()` | `isRunningAllSourcePairs` / `runAllSourcePairs()` |
| `refresh(a, b)` | `reloadOverview(dataSourceAToSelect, dataSourceBToSelect)` (locals `wantA`, `wantB`, `match` → `dataSourceAToSelect…`, `sourcePairToSelect`) |
| `openClusters()` | `openMatchingClustersDialog()` |
| `conflictNodes(nodes)` | `conflictNodesText(entityNodes)` |
| template `pick` | `noSourcePairSelected` |

### 10.3 `matching-pair-list` → `source-pair-list` (`SourcePairListComponent`)

| Current | New |
|---|---|
| `@Input() pairs` / `selectedKey` | `sourcePairs` / `selectedSourcePairKey` |
| `@Output() select` | `sourcePairSelected` (`select` also shadows the DOM event name) |
| `confirmed(p)` / `hasLinks(p)` / `staleTooltip(p)` | `confirmedLinkCount(sourcePair)` / `hasAnyLink(sourcePair)` / `staleReasonsTooltip(sourcePair)` |

### 10.4 `matching-review-panel`

| Current | New |
|---|---|
| `@Input() pair` | `sourcePair` |
| `@Output() changed` / `tabChange` | `linksChanged` / `reviewTabChanged` |
| `listRef` (`#list`) | `linkListElement` (`#linkList`) |
| `tabs` / `tab` / `setTab(tab)` / `tabCount(tab)` | `reviewTabs` / `activeReviewTab` / `showReviewTab(reviewTab)` / `linkCountOfReviewTab(reviewTab)` |
| `typeGroupId` / `minScore` / `q` | `typeGroupIdFilter` / `minimumScorePercentFilter` / `linkSearchText` |
| `links` / `total` | `linksOfActiveTab` / `totalLinkCountOfActiveTab` |
| `cursor` / `move(delta)` | `keyboardFocusedLinkIndex` / `moveKeyboardFocus(delta)` |
| `expanded` / `toggle(link)` | `idsOfLinksWithEvidenceShown` / `toggleLinkEvidence(link)` |
| `noteDrafts` | `noteDraftsByLinkId` |
| `bulkThreshold` / `bulkCandidates` / `acceptAllAbove()` | `bulkAcceptScorePercent` / `proposedLinksAboveBulkAcceptScore` / `acceptProposedLinksAboveBulkAcceptScore()` |
| `filter$` | `linkFilterChanged$` |
| `staleText` | `staleReasonsText` |
| `reload()` | `reloadLinksOfActiveTab()` |
| `runPair()` | `runSourcePair()` |
| `act(link, action)` | `applyLinkActionIfAllowed(link, linkAction)` |
| `removeOrphaned()` | `removeOrphanedLinksOfSourcePair()` |
| `saveNote(link)` | `saveLinkNote(link)` |
| `compare(link)` / `manual(link)` | `openMatchingComparisonDialog(link)` / `openManualMatchDialog(linkToPrefillFrom)` |
| `openEntity(iri)` | `openEntityEditor(entityIri)` |
| `statusClass(status)` / `onKey(event)` | `matchStatusBadgeClass(matchStatus)` / `onReviewKeyboardShortcut(keyboardEvent)` |

### 10.5 Matching dialogs

| Component | Current → New |
|---|---|
| `matching-comparison-dialog` | `ComparisonDialogData` → `MatchingComparisonDialogData`; `cmp` → `pairComparison`; `aligned` / `AlignedRow` → `conceptRows` / `ConceptComparisonRow`; `otherA` / `otherB` → `otherPropertiesOfEntityA` / `otherPropertiesOfEntityB`; `changed` → `hasChangedLinks`; `outcomeText` → `comparisonOutcomeText`; `load()` → `loadPairComparison()`; `buildRows(cmp)` → `buildConceptRows(pairComparison)` (locals `byPredA`/`byPredB`/`used`/`ev` → `propertyOfEntityAByPredicate`/`propertyOfEntityBByPredicate`/`predicatesShownInConceptRows`/`conceptEvidence`); `act(action)` → `applyActionToExistingLink(linkAction)`; `link()` → `createManualLink()`; `openEntity(iri)` → `openEntityEditor(entityIri)` |
| `manual-match-dialog` | `SideState` → `ManualMatchSide` (`other` → `otherDataSource`, `query` → `searchText`, `results` → `matchableEntities`, `selected` → `selectedEntityNode`, `search$` → `searchTextChanged$`); `sides` → `manualMatchSides`; `prefillA` / `prefillB` → `prefilledEntityNodeA` / `prefilledEntityNodeB`; `unmatchedOnly` → `showOnlyUnmatchedEntities`; `comparison` → `pairComparisonOfSelection`; `note` → `manualLinkNote`; `changed` → `hasCreatedLinks`; `canLink` → `canCreateManualLink`; `searchBoth()` → `searchBothSides()`; `select(i, node)` → `selectEntityNodeOnSide(sideIndex, entityNode)`; `link()` → `createManualLink()`; `compare()` → `compareSelectedEntityNodes()`; `newSide(…)` → `newManualMatchSide(dataSource, otherDataSource, prefilledEntityNode)` |
| `matching-clusters-dialog` | `clusters` → unchanged; `statusClass(status)` → `matchStatusBadgeClass(matchStatus)`; the literal `3` → `MINIMUM_CLUSTER_SIZE_SHOWN` |
| `link-change-confirm-dialog` | `LinkChangeConfirmData` → `LinkChangeConfirmDialogData` |
| `matching-evidence` | `labelA` / `labelB` → `entityALabel` / `entityBLabel`; `barClass(score)` / `textClass(score)` → `scoreBarClass(score)` / `scoreTextClass(score)` |

### 10.6 Matching settings

| Component | Current → New |
|---|---|
| `matching-settings` page (`MatchingSettingsPageComponent`) | `fileInput` → `configurationFileInput`; `config` → `editedConfiguration`; `origin` → `configurationOrigin`; `report` → `validationReport`; `dataSources` → `dataSourceShortNames`; `savedIds` → `idsOfTypeGroupsInSavedProjectConfiguration`; `selectedIndex` / `selectedGroup` → `selectedTypeGroupIndex` / `selectedTypeGroup`; `view` / `setView(view)` → `editorView` / `showEditorView(editorView)`; `jsonText` / `jsonError` / `applyJson()` → `configurationJsonText` / `configurationJsonError` / `loadConfigurationJsonText()`; `loading` / `saving` / `loadError` → `isLoading` / `isSaving` / `loadErrorMessage`; `snapshot` → `savedConfigurationJson`; `validate$` → `validationRequested$`; `dirty` → `hasUnsavedChanges`; `hasErrors` → `hasValidationErrors`; `canLeave()` → unchanged (route guard); `load()` → `loadConfiguration()`; `setEnvelope(env, asSaved)` → `showConfigurationEnvelope(configurationEnvelope, isSavedConfiguration)`; `touch()` → `markEditedAndRevalidate()`; `conceptCount(g)` → `conceptCountOf(typeGroup)`; `addGroup` / `duplicateGroup(i)` / `deleteGroup(i)` / `drop(event)` → `addTypeGroup` / `duplicateTypeGroup(typeGroupIndex)` / `confirmAndDeleteTypeGroup(typeGroupIndex)` / `moveDraggedTypeGroup(dragDropEvent)`; `issuesAt(prefix)` → `validationErrorsAtPath(jsonPathPrefix)`; `groupHas(i, severity)` → `typeGroupHasIssueOfSeverity(typeGroupIndex, severity)`; `groupIssues(i)` → `issuesOfTypeGroup(typeGroupIndex)`; `save()` / `discard()` / `reset()` / `export()` → `saveConfiguration()` / `discardUnsavedChanges()` / `confirmAndResetToDefaultConfiguration()` / `downloadConfigurationFile()`; `importFile(event)` → `onConfigurationFileChosen(fileChangeEvent)`; `loadImported(file, fromJsonView)` → `parseConfigurationIntoEditor(configurationFile, comesFromJsonView)`; `toJson(c)` → `configurationJsonWithCuries(configuration)`; `confirm(…)` → `askConfirmation(…)` |
| `matching-group-editor` → `type-group-editor` (`TypeGroupEditorComponent`) | `@Input() group` → `typeGroup`; `idLocked` → `isTypeGroupIdLocked`; `groupIssues` → `issuesOfTypeGroup`; `@Output() changed` → `typeGroupEdited`; `comparators` → `comparatorNames`; `coverage` → `typeGroupCoverage`; `showSuggestions` → `arePredicateSuggestionsShown`; `openOptions` / `toggleOptions(key)` → `conceptNameWithComparatorOptionsShown` / `toggleComparatorOptions(conceptName)`; `refresh$` → `typeGroupRefreshRequested$`; `typeOptions` / `predicateOptions` → `typeChipOptions` / `predicateChipOptions`; `suggestions` → `suggestedPredicates`; `issues` → `issuesShownInEditor`; `conceptKeys()` → `conceptNames()`; `trackKey` → `trackConceptName`; `touch(refresh)` → `emitEditedAndMaybeRefresh(shouldRefreshCoverage)`; `num(v)` → `numberOrNull(inputValue)`; `help(c)` → `comparatorHelpText(comparatorName)`; `usageText(p)` / `usage(u)` → `usageTextOfPredicate(predicateCandidate)` / `usageText(countByDataSource)`; `coverageClass(key, percent)` → `coveragePercentClass(conceptName, percent)`; `comparatorWarning(c)` → `comparatorWarningOf(concept)`; `addConcept()` / `removeConcept(key)` / `rename(oldKey, newKey)` / `toggleRequired(key)` → `addConcept()` / `removeConcept(conceptName)` / `renameConcept(oldConceptName, newConceptName)` / `toggleConceptRequired(conceptName)`; `onComparator(c)` → `dropOptionsOfOtherComparators(concept)`; `optionsOf(c)` / `optionValue(c, o)` / `setOption(c, name, value)` → `comparatorOptionsOf(concept)` / `comparatorOptionValue(concept, comparatorOption)` / `setComparatorOption(concept, optionName, value)`; `addSuggestion(p)` / `addToConcept(p, key)` → `addConceptForPredicate(predicateCandidate)` / `addPredicateToConcept(predicateCandidate, conceptName)`. Everywhere: `this.group.properties` stays (JSON key), but its locals are `concept…` (`rebuilt` → `conceptsWithRenamedKey`) |
| `matching-preview-panel` | `configuration` / `dataSources` → `configurationToPreview` / `dataSourceShortNames`; `pairKey` / `pairs` → `selectedSourcePairKey` / `sourcePairs`; `result` → `matchingPreview`; `showDiff` → `isDifferenceShown`; `sub` → `previewSubscription`; `threshold` → `defaultThreshold`; `max(r)` → `highestHistogramCount(matchingPreview)`; `sample(s)` → `previewSampleText(previewSample)`; `run()` / `cancel()` → `runPreview()` / `ignorePreviewResult()`; locals `s`, `i`, `j` → `sortedShortNames`, `firstIndex`, `secondIndex` |
| `iri-chip-input` | `values` / `valuesChange` → unchanged (two-way binding `[(values)]`); `options` → `iriOptions`; `text` → `typedText`; `separators` → `chipSeparatorKeyCodes`; `filtered` → `iriOptionsMatchingTypedText`; `display(iri)` → `compactIriForDisplay(iri)`; `isUnused(iri)` → `isUnusedInData(iri)`; `addTyped(event)` / `addSelected(event)` → `addTypedIriOrCurie(chipInputEvent)` / `addSelectedIriOption(autocompleteSelectedEvent)`; `add(iri)` / `remove(iri)` → `addIri(iri)` / `removeIri(iri)` |

---

## 11. Dead code to delete (separate commit, no behaviour change)

Renaming dead code is wasted work, so it is deleted first. Each item was checked with `grep`
(no caller, or only callers that are dead too):

- Components: `type-selector/` (empty scaffold, with its spec). `ontology-manager-dialog/` is
  **never opened**: either delete it together with `OntologyLabelsService` and
  `models/ontology-labels.ts` (their only other reader is `getTypeUrlByName`, whose result is
  never used), or keep and rename it (§9.5). **Decision needed** (default here: keep and rename,
  so that nothing disappears without your say-so).
- Services: `data-source.service.ts`, `data-source-mock.service.ts` (fully commented out);
  in `GestionRessourcesService`: `getOntologyLabel`, `getOntologyLabel_v2`, `getTypeNameByUrl`,
  `getTypeUrlByName`, `getOntologyTypesAndProperties`, `getAllRicoClasses`,
  `getPredicatesByTypeRico`, `getPredicatesByType_V2`, the commented query, `ricoGraphIri`;
  `GestionProjetService.currentActiveProject`; `ImporterHttpService.importers$` and its
  subject; `MatchingSettingsHttpService.getDefault` (no caller; keep if the API should stay
  complete — **your call**, default keep).
- Models: `ressource.ts` (`Entity`, `EntityType`, `Association`, replaced by `EntitySummary`),
  `ProjectDisplay`, `ImportRequest`, `DataSourceStats`, the never-set fields of
  `CreateInternalDataSourceRequest` (`tool`, `filePath`, `delimiter`, `subjectColumn`),
  `getOntologyList()` in `models/ontology-labels.ts`.
- `create-entity`: the custom-type code (`customSource`, `setCustomSource`, `resolvedTypeUri`,
  form controls `customTypeUri`, `customTypeUrl`, and the `if (!this.selectedOntology)` block of
  `saveNewEntity`, which never pushes anything since no field fills those controls — see §14), the
  associations/custom fields (`newAssociation`, `allPossibleRanges`, `customFields`,
  `associatedWith`, `properties` controls and their methods), `selectedEntity`, the duplicate
  `ONTOLOGY_LABELS` / `OntologyLabels` / `ontologyList` / `getOntologyList`, the inline-tag mode
  (`@Input() inputData`, `@Output() closed`: no `<app-create-entity>` anywhere), the unused
  injections `cdr` and `dialog`. *Check while doing it*: the template reads `inputData` in one
  `@if`; with the input gone that condition loses a term that is always `undefined`.
- `gestion-ressources`: the fields and methods listed in §7.1 as deleted.
- `liste-entites`: `typeSearchQuery`, `filterByType`, `onTypeSearch`, `sortEntities`,
  commented code.
- `gestion-projets`: `goToFiles`, `formName` (only in commented-out HTML), `refreshAll` (alias).
- `gestion-sources`: `isFileLoading`, the commented-out methods, unused imports and `dialog`.
- `file-viewer`: `@Output() filePathChange` (emitted, never listened to), the commented
  constructor parameters.
- `rico-properties`: dialog data `hierarchy` (sent by the editor, never read).
- Backend endpoints without caller (frontend, Electron): `/ontology/properties`,
  `/ontology/resources`, `/ontology/schema` (its only caller is the dead
  `getOntologyTypesAndProperties`), `/ontology/labels` (GET, POST, PUT, DELETE),
  `/ontology/known`, `/ontology/known/classes`, `/ontology/known/rico/load`, with the DTOs
  only they use (`OntologyLabelDto`, `SaveOntologyLabelRequest`) and the service methods only
  they call (check each with `grep` in `services/` and the tests first). The commented-out
  `/projects/list`.
- Backend DTOs: `CreateDataSourceRequest` (never used), `ApiResponse` / `ApiError` (replaced in
  §12), the field `entityKey` of the entity DTOs (no reader).
- Stylesheets: the unused rules and the empty files listed in §12.8.

---

## 12. HTTP contract, stored files, route URLs, `localStorage`, CSS

The application ships only as a desktop bundle in which the frontend and the backend come from
the same build: the HTTP contract is internal, so it is renamed **in both tiers in the same
commit**. What must keep working is the data already on users' disks (project files, backups,
exported configurations): every shape that is *stored* is renamed with a backward-compatible
reader (§12.4).

### 12.1 Conventions for the HTTP contract (to be written in `CLAUDE.md`)

A new bullet "**HTTP contract (DTOs and JSON)**" in *Conventions*, replacing the current
"DTO naming" bullet:

| Rule | Example |
|---|---|
| URL paths: lowercase kebab-case, plural nouns for collections, a sub-path for an action that is not CRUD | `/data-sources/{shortName}/sync`, `/nl-query/translations/{translationRequestId}/cancel` |
| A plain identifier goes in the path; an **IRI** goes in a query parameter named `iri` (it contains `/` and `#`) | `GET /entities/by-iri?iri=…` |
| Query parameters and JSON properties: camelCase, named after what they hold, with the same name as the matching DTO field | `typeIri`, `minimumScore`, `dataSourceShortName` |
| DTO classes: `…Dto` for a response or a nested object, `…Request` for a request body (`Create…Request`, `Update…Request`, `…Request` for an action); named after the glossary concept, without `Rdf`/`Nl` prefixes | `EntitySummaryDto`, `QuestionTranslationRequest` |
| New DTOs are Java `record`s; existing classes may stay classes, but have no getter/field name mismatch | |
| No `Map<String, Object>` as a response: every response has a DTO | `OntologyCatalogEntryDto` instead of the merged map |
| An **IRI** field ends with `Iri` (`Iris` for a list); never `uri`, `url` or `key` for an IRI. A CURIE field ends with `Curie`. A local name is `localName` | `predicateIri`, `typeIris`, `typeCuries` |
| A field holding a data source's short name is `dataSourceShortName` (never `dataSource`, `sourceName`, `datasourceShortName`); `A` / `B` suffixes for the two sides of a pair | `dataSourceShortNameA` |
| Timestamps: ISO-8601 strings named `…At` | `createdAt`, `modifiedAt`, `lastSyncedAt` |
| Booleans: `is…` / `has…` / `was…` (Java `record` components keep the name, so `isOpen` serialises as `isOpen`; check with the serialisation test of §13) | `isOpen`, `isEditable`, `isAvailable` |
| Counts: `…Count` | `tripleCount`, `statementCount` |
| Enumerated values: a Java `enum`, serialised as `UPPER_SNAKE_CASE`; the frontend declares the same values as a string-literal union | `"INTERNAL" \| "EXTERNAL"` |
| A map field is named `…By…` | `superclassIrisByClassIri`, `proposalCountByTypeGroupId` |
| Success: the resource (or `204 No Content`), never `{status: "ok"}`. Errors: RFC 9457 *Problem Details* (`application/problem+json`: `type`, `title`, `status`, `detail`, plus named extensions such as `validation`), produced by `ApiExceptionHandler` only | |
| A field that is not read by any client is removed, not renamed | `entityKey` |

The frontend models (`models/*.ts`) declare the same names as the DTOs, so that the
`DataSourceHttpService` mapping (§4.5) and the `any`s disappear progressively; the mapping
functions stay only where the frontend really computes something (dates, labels).

### 12.2 Endpoints and query parameters

| Current | New | Note |
|---|---|---|
| `GET /projects/list/details` | `GET /projects` | answers `ProjectDto[]` (same shape as `current`, §12.3) |
| `POST /projects/create` | `POST /projects` | answers the `ProjectDto` created |
| `POST /projects/open`, `POST /projects/close`, `GET /projects/current` | unchanged paths | `open` answers the `ProjectDto`; `close` `204` |
| `PUT /projects/{oldProjectName}` | `PUT /projects/{currentProjectName}` | path variable name only; answers the `ProjectDto` |
| `DELETE /projects/{projectName}` | unchanged | `204` |
| `POST /projects/import` | `POST /projects/current/internal-source/import` | imports an RDF file **into the internal source** of the open project; answers `ImportResultDto` |
| `GET /projects/export/internal` | `GET /projects/current/internal-source/export` | Turtle |
| `GET /projects/export/backup` | `GET /projects/current/backup` | zip |
| `POST /projects/import-backup` | `POST /projects/backups` | restores a backup as a project; answers its `ProjectDto` |
| `/datasources` (all) | `/data-sources` | `internal`, `external`, `{shortName}`, `{shortName}/sync` kept below it |
| sync parameter `importer` | `importerId` | also in the multipart part of `external` |
| `GET /rdf/entities?type=…&includeSubtypes=` | `GET /entities?typeIri=…&includeSubtypes=` | `typeIri` repeatable; no `typeIri` = untyped entities (§1) |
| `POST /rdf/entities` | `POST /entities` | |
| `GET\|PUT\|DELETE /rdf/entity?key=` | `GET\|PUT\|DELETE /entities/by-iri?iri=` | the "key" has been the full IRI for a long time (`CLAUDE.md` warns about it) |
| `GET /ontology/types` | `GET /ontologies/catalog` | the *ontology catalog*, typed (§12.3) |
| `GET /ontology/schema?namespace=` | **deleted** (§11) | its only frontend caller, `getOntologyTypesAndProperties`, is dead; `OntologyService.getOntologySchema` stays (the catalog uses it) |
| `/ontology/properties`, `/ontology/resources`, `/ontology/labels` (4 verbs), `/ontology/known`, `/ontology/known/classes`, `/ontology/known/rico/load` | **deleted** (§11) | no caller in the frontend nor in Electron |
| `/sparql/select`, `/sparql/update` | unchanged | body renamed (§12.3) |
| `/nlquery` (all) | `/nl-query` | |
| `GET /nlquery/status` | `GET /nl-query/agents` | answers `AgentStatusDto[]` directly (no `{providers: […]}` wrapper) |
| `POST /nlquery/translate` | `POST /nl-query/translations` | |
| `POST /nlquery/cancel/{requestId}` | `POST /nl-query/translations/{translationRequestId}/cancel` | |
| `GET /nlquery/history`, `DELETE /nlquery/history/{id}` | `GET /nl-query/history`, `DELETE /nl-query/history/{historyEntryId}` | |
| `PUT /nlquery/keys`, `DELETE /nlquery/keys/{provider}` | `PUT /nl-query/api-keys`, `DELETE /nl-query/api-keys/{agentId}` | |
| `GET /matching/links` parameters `dataSourceA`, `dataSourceB`, `status`, `minScore`, `q` | `dataSourceShortNameA`, `dataSourceShortNameB`, `status`, `minimumScore`, `searchText` | `typeGroupId`, `includeSuperseded`, `includeOrphaned`, `offset`, `limit` unchanged |
| `DELETE /matching/links/orphaned?pair=&dataSource=` | `?sourcePairKey=&dataSourceShortName=` | |
| `GET /matching/compare?dataSourceA=&iriA=&dataSourceB=&iriB=` | `?dataSourceShortNameA=&iriA=&dataSourceShortNameB=&iriB=` | |
| `GET /matching/entities?dataSource=&q=&unmatchedWith=` | `GET /matching/matchable-entities?dataSourceShortName=&searchText=&unmatchedWithDataSourceShortName=` | |
| `GET /matching/clusters?minSize=` | `?minimumClusterSize=` | |
| `/matching/configuration/vocabulary/types`, `…/vocabulary/predicates?types=` | `…/type-candidates`, `…/predicate-candidates?typeIris=` | |
| `POST /matching/configuration/import` | `POST /matching/configuration/parse` | it parses an uploaded file and does **not** save it |
| `/importers`, `/importers/rescan`, the other `/matching` paths | unchanged | |

Electron's `waitForBackend('http://localhost:8080/api/datasources')` becomes
`http://localhost:8080/data-sources` (an endpoint that exists; the probe accepts any answer
below 500 either way, see `CLAUDE.md`). `README.md` loses its `/api/...` prefix.

### 12.3 DTO classes and fields

Fields not listed keep their name. "→ —" means removed (not read by any client).

**Entities** (`RdfEntityController` → `EntityController`, `RdfEntityService` keeps its name:
it is the RDF side)

| Current class | New class | Field changes |
|---|---|---|
| `RdfEntitySummaryDto` | `EntitySummaryDto` | `entityKey` → —; `source` → `dataSourceKind`; `editable` → `isEditable`; `creationDate` → `createdAt`; `modificationDate` → `modifiedAt`; `matchedTypes` → `matchedTypeIris` |
| `RdfEntityDto` | `EntityDto` | `entityKey` → —; `source` → `dataSourceKind`; `editable` → `isEditable`; `types` (now `EntityTypeDto[]`), `properties` (now `EntityPropertyDto[]`), `sameAs` unchanged |
| `RdfTypeDto` and `TypeRefDto` (identical shapes) | `EntityTypeDto` (one class for both) | `source` → `dataSourceKind`; `datasourceShortName` → `dataSourceShortName` |
| `RdfPropertyDto` | `EntityPropertyDto` | `predicate` → `predicateIri` (*check while applying*: the reader always sets a full IRI; if the frontend can send a CURIE, keep `predicate`); `kind` → `valueKind`; `schema` → `propertyDefinition` (an `OntologyPropertyDto`) |
| `RdfValueDto` | `EntityPropertyValueDto` | `kind` → `valueKind`; `name` → `linkedEntityName`; `lang` → `languageTag`; `source` → `dataSourceKind`; `datasourceShortName` → `dataSourceShortName`; `value`, `datatype` unchanged (`datatype` can be a CURIE) |
| `SameAsDto` | unchanged | `datasourceShortNames` → `dataSourceShortNames` |
| `CreateRdfEntityRequest` | `CreateEntityRequest` | `types` (`EntityTypeDto[]`), `properties` |
| `UpdateRdfEntityRequest` | `ReplaceInternalPartOfEntityRequest` | `types` → `typeIris` (it is a list of strings here, of objects in the creation request: the new names make the difference visible) |

**Ontology catalog and schema**

| Current | New | Field changes |
|---|---|---|
| `Map<String, Object>` of `/ontology/types` | `Map<String, OntologyCatalogEntryDto>` (keyed by namespace, as today) | `name`, `url`, `description` unchanged; `mainTypes.value` → `mainTypeIris`; `mainTerminologies.value` → `mainTerminologyIris`; `mainProperties` → `mainPropertyIrisByLabel`; `usedTypes.value` → `usedTypeIris`; `definedTypes.value` → `otherDefinedTypes` (the defined types that are neither main nor used); `properties.value` → `propertyDefinitions`; `hierarchy.value` → `superclassIrisByClassIri`; `removeProperty` → `hiddenPropertyLocalNames`; `contextProperty` → — (passed through today, read by nobody). The `{name, value}` wrappers go: their `name` is never read |
| `OntologyClassDto` | `OntologyTypeDto` | `iri`, `localName`, `label` unchanged |
| `OntologyPropertyDto` | unchanged class | `uri` → `iri`; `domainUri` → `domainIri`; `datatypeUri` → `datatypeIri`; private field `dataTypeCategory` → `datatypeCategory` (the JSON name already is); `ranges` → `rangeTypes` |
| `OntologyRangeDto` | `RangeTypeDto` | `uri` → `iri` |
| `OntologySchemaDto` | unchanged class | `types` (`OntologyTypeDto[]`); `properties` → `propertyDefinitions`; `hierarchy` → `superclassIrisByClassIri` |
| `ontologies/configuration.json` (bundled, read only by `OntologyService`) | same file | `mainTypes` / `mainTerminologies` lose their `{name, value}` wrapper (plain arrays); `removeProperty` → `hiddenPropertyLocalNames`; `contextProperty` kept (documented as unused). `CLAUDE.md` § *Ontology handling* updated |
| `OntologyLabelDto`, `SaveOntologyLabelRequest` | **deleted** with their endpoints (§11) | |

**Projects**

| Current | New | Field changes |
|---|---|---|
| `ProjectDto` (`current`) **and** the `Map` of `list/details` | one record `ProjectDto` | `name`, `description`; `created` → `createdAt`; `modified` / `lastModified` → `modifiedAt`; `open` / `isOpen` → `isOpen`; `prefix` → `iriPrefix`. Today the two endpoints answer different names for the same thing (§14) |
| `CreateProjectRequest` (used by `open` and `create`) | `OpenOrCreateProjectRequest` | `name` → `projectName`; `prefix` → `iriPrefix`; `persistent` → `isStoredOnDisk` (always `true` from the UI) |
| `UpdateProjectObject` | `UpdateProjectRequest` | `name` → `newProjectName` |
| `ApiResponse`, `ApiError` | **deleted** | replaced by the resource / Problem Details (§12.1) |
| the `{status, message, project}` maps | the `ProjectDto` / `ImportResultDto` | |

**Data sources and importers**

| Current | New | Field changes |
|---|---|---|
| `DataSourceDto` | unchanged class | `id` → — (always `shortName`); `longName` → `displayName`; `type` → `kind` (`INTERNAL` / `EXTERNAL`); `editable` → `isEditable`; `sourceTool` → `storedImporterValue` (the raw `app:sourceTool` literal, which `importerId` resolves); `importer` → `importerId`; `lastSync` → `lastSyncedAt`; `importBaseIriDefault` → `defaultImportBaseIri`; `createdAt`, `graphIri`, `sourceLocation`, `tripleCount`, `importerStatus`, `importerOptions`, `importBaseIri`, `lastImport` unchanged |
| `CreateExternalDataSourceRequest` | unchanged | `name` → `displayName`; `importer` → `importerId` |
| `CreateInternalDataSourceRequest` | unchanged | `name` → `displayName` |
| `UpdateDataSourceRequest` | unchanged | `longName` → `displayName`; `importer` → `importerId` |
| `CreateDataSourceRequest` | **deleted** (§11, never used) | |
| `ImportResult` | `ImportResultDto` | `success` → `isSuccess`; `sourceName` → `dataSourceShortName`; `tripleCount` → `importedTripleCount`; `importer` → `importerId`; `message` stays a message (the backup import puts the **project name** in it: it gets its own `ProjectDto`, §12.2) |
| `LastImportDto` (stored, §12.4) | unchanged | `importer` → `importerId`; `statements` → `statementCount`; `date` → `importedAt`; `input` → `inputPathOrFileName` |
| `ImporterDtos.ImportersDto` | `ImporterCatalogDto` | `problems` → `pluginProblems`; `directories` → `pluginDirectories` |
| `ImporterDtos.PluginDirectoriesDto` | unchanged | `bundled` → `bundledPluginDirectory`; `user` → `userPluginDirectory` |
| `ImporterDtos.PluginProblemDto` | unchanged | `location` → `pluginLocation`; `error` → `isError` |
| `ImporterDtos.ImporterDto` | unchanged | `location` → `pluginLocation`; `options` → `optionDefinitions` |

**Questions in natural language** (`NlQueryController` keeps its name; *agent*, *proposal*,
*question history* come from the glossary)

| Current | New | Field changes |
|---|---|---|
| `NlQueryStatusDto` | **deleted** | the endpoint answers the list |
| `ProviderStatusDto` | `AgentStatusDto` | `id` → `agentId`; `available` → `isAvailable`; `free` → `isFree`; `keySource` → `apiKeySource`; `reason` → `unavailabilityReason` |
| `NlQueryRequest` | `QuestionTranslationRequest` | `requestId` → `translationRequestId`; `provider` → `agentId` |
| `NlQueryDto` | `QuestionProposalDto` | `queryType` → `proposalKind` (`SELECT`, `UPDATE`, `CLARIFY`, `UNSUPPORTED`); `clarifyKind` → `clarificationKind`; `candidates` → `candidateEntities`; `examples` → `exampleQuestions`; `provider` → `agentId` |
| `EntityMatchDto` | `CandidateEntityDto` | `source` → `dataSourceKind`; `datasourceShortName` → `dataSourceShortName`; `types` → `typeIris`; `score` → `labelMatchScore` |
| `EncodingOptionDto` | unchanged | |
| `NlClarification` (stored) | `QuestionClarificationDto` | `optionId` → `encodingOptionId` |
| `NlHistoryContext` | `QuestionContextDto` | `provider` → `agentId` |
| `NlHistoryEntry` (stored) | `QuestionHistoryEntryDto` | `timestamp` → `lastUsedAt` (it is rewritten on every reuse); `queryType` → `sparqlOperation` (`SELECT` / `UPDATE` only: **not** the same thing as `proposalKind`, which also has `CLARIFY`); `sparql` → `executedSparql`; `edited` → `wasEditedBeforeRun`; `entities` → `entitiesMentionedInSparql`; `provider` → `agentId` |
| `NlHistoryEntry.EntityRef` | `MentionedEntityDto` | |
| `NlQueryHistoryService.HistoryFile` (stored) | unchanged | `version` → `formatVersion` (as in `data_matching.json`) |
| `SaveApiKeyRequest` | unchanged | `provider` → `agentId` |
| `SparqlRequest` | `SparqlRunRequest` | `query` → `sparql`; `nl` → `questionContext` |

**Data matching** (already close to the rules: only the fields breaking them)

| Current | New | Field changes |
|---|---|---|
| every `dataSource`, `dataSourceA`, `dataSourceB` holding a short name (`EntityNodeDto`, `MatchingRunRequest`, `PairOverviewDto`, `MatchingRunSummaryDto`, `SourceCoverageDto`, `MatchingPreviewRequest`) | — | `dataSourceShortName`, `dataSourceShortNameA`, `dataSourceShortNameB` |
| every `a` / `b` holding an entity node or side (`MatchLink`, `CreateManualMatchRequest`, `PairComparisonDto`, `PreviewSampleDto`) | — | `entityA` / `entityB` |
| `MatchingRunRequest` | unchanged | `all` → `allSourcePairs` |
| `MatchingDtos.DataSourceSummaryDto` | unchanged | `longName` → `displayName`; `type` → `kind` |
| `PairOverviewDto` | `SourcePairOverviewDto` | `key` → `sourcePairKey`; `counts` → `linkCountByStatus`; `stale` → `isStale` |
| `MatchingOverviewDto` | unchanged | `pairs` → `sourcePairs`; `fileWarning` → `matchingFileWarning` |
| `MatchLinkPageDto` | unchanged | `total` → `totalCount`; `items` → `links` |
| `BulkLinkActionRequest` | unchanged | `ids` → `linkIds` |
| `MatchLinkDto` | unchanged | `superseded` → `isSuperseded`; `orphanA` / `orphanB` → `isOrphanA` / `isOrphanB`; `typeMismatch` → `hasTypeMismatch`; `conflict` → `isInConflict` |
| `MatchClusterDto` | unchanged | `conflict` → `hasConflict` |
| `LinkChangeResultDto` | unchanged | `applied` → `wasApplied` |
| `PairComparisonDto` | unchanged | `proposable` → `isProposable`; `conceptPredicates` → `predicateIrisOfAAndBByConcept` |
| `MatchingRunSummaryDto` (stored) | unchanged | `proposalCountByGroup` → `proposalCountByTypeGroupId`; `durationMs` → `durationInMilliseconds` |
| `TypeCandidateDto`, `PredicateCandidateDto` | unchanged | `defined` → `isDefined`; `usage` → `usageCountByDataSourceShortName` |
| `MatchingConfigurationEnvelopeDto` | unchanged | `hash` → `configurationHash` |
| `MatchingConfigurationDto` / `TypeGroupDto` (the configuration file, §12.5) | unchanged classes | `equivalentGroups` → `typeGroups`; `groupLabel` → `label`; `properties` → `concepts` |
| `ValidationReportDto.Issue` | unchanged | `path` values follow the new keys (`typeGroups[2].concepts.name.weight`): the frontend code that maps a path to a field of the group editor (`matching-group-editor`, "paths relative to the group") is updated with them |

**Enumerated values** (a separate commit, after the renames, §13)

| Field (new name) | Values today | Values after |
|---|---|---|
| `dataSourceKind` (entities, types, values, candidate entities) and `DataSourceDto.kind`, `DataSourceSummaryDto.kind` | `"internal"` / `"external"` | `INTERNAL` / `EXTERNAL` (one Java enum `DataSourceKind`) |
| `valueKind` (`EntityPropertyDto`, `EntityPropertyValueDto`) | `"literal"` / `"iri"` / `"other"` | `LITERAL` / `IRI` / `OTHER` (enum `ValueKind`) |
| `AgentStatusDto.apiKeySource` | `"environment"` / `"settings"` / null | `ENVIRONMENT` / `SETTINGS` / null |
| `MatchingConfigurationEnvelopeDto.origin`, `MatchingOverviewDto.configurationOrigin` | `"project"` / `"default"` | `PROJECT` / `DEFAULT` |
| `InferenceStepDto.kind` | `"link"` / `"identical"` | `LINK` / `IDENTICAL` |

Not changed: the matching values that are already typed unions in `matching.model.ts` and
partly stored (`MatchStatus`, the link actions, `staleReasons`, the review tabs such as
`toReview`), and `PredicateCandidateDto.kind` (`"literal:<datatype CURIE>"` is not an enum).

Why a separate commit, and how it stays safe: the frontend compares these strings in about
80 places (`'internal'` 38, `'external'` 12, `'literal'` 17, `'iri'` 13, some of them not wire
values). Step 1 types the models with the **current** values as unions
(`dataSourceKind: 'internal' | 'external'`) and removes the `any`s on the way; step 2 changes
the union to the new values: TypeScript then rejects every comparison with an old value
("This comparison appears to be unintentional", TS2367), in templates too (strict templates).
What the compiler cannot see (a value inside an untyped `any`) is listed by
`grep -rnE "'(internal|external|literal|iri|other|environment|settings|project|default|link|identical)'"`
and checked by hand.

### 12.4 Shapes stored on disk: new names, old names still read

These DTOs are also written to files, so files written by the current version must stay
readable:

| Stored shape | Where | How |
|---|---|---|
| `NlHistoryEntry`, `NlClarification`, `HistoryFile` | `<project>/natural_language_query_history.json`, and in backups | `@JsonAlias("<old name>")` on every renamed field: Jackson then reads both names and writes the new one |
| `MatchLink`, `EntityNodeDto`, `MatchingRunSummaryDto`, `MatchingFile` | `<project>/data_matching.json`, and in backups | same |
| `LastImportDto` | the JSON literal `app:lastImport` in the metadata graph | same (it is read with `readJson`) |
| `MatchingConfigurationDto` | `<project>/matching-configuration.json`, the exported file, backups | §12.5 |

A unit test per stored shape reads a file in the current format (copied from a real project)
and checks the values, so that a missed alias is caught. The `@JsonAlias` stay for good (they
cost nothing and old backups never disappear).

### 12.5 The matching configuration file (explanation)

`matching-configuration.json` is the file in which the data matching settings are saved, in
the project directory. It is also **exchanged by the user**: *Export* on the matching settings
page downloads it, *Import* reads one back, and it is inside every backup zip. Its keys are the
JSON names of `MatchingConfigurationDto` / `TypeGroupDto` / `MatchingConceptDto`:
`equivalentGroups` (the type groups), `groupLabel`, `equivalentTypes`, `properties` (the
**concepts**, not properties), `requiredConcepts`, … A file written today must keep loading
after the rename, in the project and when imported. This is why it was first left out.

Since the loader (`MatchingConfigurationLoader`) reads the file node by node and already
accepts older shapes (the notebook's short form, CURIEs, missing ids), renaming is safe:

- the writer writes `typeGroups`, `label`, `concepts`, and `formatVersion: 2`;
- the loader reads `typeGroups` **or** `equivalentGroups`, `label` **or** `groupLabel`,
  `concepts` **or** `properties`, whatever the `formatVersion`;
- the bundled `default-matching-configuration.json` and the test fixtures are rewritten in the
  new form, and one test keeps a version-1 file to check that it still loads;
- the validator's paths follow the new keys (§12.3);
- `CLAUDE.md` § *Data matching* and `GLOSSARY.md` (*Type group*, *Concept*) name the new keys.

One consequence to accept: a file exported by the new version cannot be imported by an older
build. Since only one version is distributed at a time, that is acceptable.

### 12.6 Route URLs

Renamed, so that the URL says the same as the page:

| Current | New |
|---|---|
| `/gestion-projets` (and the default redirect) | `/projects` |
| `/gestion-sources` | `/data-sources` |
| `/gestion-ressources` | `/entities` |
| `/sparql`, `/data-matching`, `/data-matching/settings`, `/files` | unchanged |

Places: `app.routes.ts` (paths and `redirectTo`), the `routerLink`s (`/gestion-projets` ×2,
`/gestion-sources` ×1) and `router.navigate` calls (one per old path), then `GLOSSARY.md`
(*Projects page*, *Datasources page*, *Entities page* mention the paths) and `CLAUDE.md`
(*Frontend component relations*). In Electron nothing changes: the window loads the
application root, which redirects. A bookmark cannot exist in the desktop bundle.

### 12.7 The `localStorage` key `fieldarchive.nlquery.provider` (explanation)

`localStorage` is a small key → value store that the browser (here, Electron's window) keeps on
disk between sessions. The question dialog uses one entry: under the key
`fieldarchive.nlquery.provider` it saves the id of the **agent** last chosen in its drop-down
(`claude`, `openai`, `local` or `builtin`), so that the next question uses the same agent
without asking (`NlQueryService.lastProvider()` / `rememberProvider()`). It was left out
because a renamed key starts empty: every user would find the default agent selected once,
instead of the one they chose.

Proposed: rename it to `fieldarchive.nlQuery.lastUsedAgentId` (agent, not provider, as in the
glossary), and have `lastUsedAgentId()` read the old key when the new one is absent, copy it
over and remove it. Nothing is lost, and the migration code is three lines in one method.

### 12.8 CSS and SCSS

Conventions (to be written in `CLAUDE.md`, *Frontend* bullet):

- layout and look are written with **Tailwind utilities** in the template; a custom class is
  written only for what utilities cannot express (keyframes, Material internals, pseudo-elements);
- a custom class of a component is in its `.scss` (never in a `<style>` block of the template),
  and is named BEM-style after the component: `block__element--modifier`, the block being the
  component's directory name (`projects-page__backup-drop-zone`);
- a custom class **never takes the name of a Tailwind utility** (`.w-96`, `.opacity-0`,
  `.truncate`, `animate-…`): that silently changes the utility in that component;
- custom animations are declared **once**, in `styles.css`, as Tailwind v4 theme variables
  (`@theme { --animate-panel-slide-in: …; }` + `@keyframes`), which makes `animate-panel-slide-in`
  a real utility usable everywhere;
- global classes (in `styles.css`) are few, documented there, and named after what they are;
- a stylesheet that is empty is deleted with its `styleUrl`.

Renames and moves (the rendered result stays the same: each new class gets exactly the rules
the old one had **in that component**):

| Where | Current | New |
|---|---|---|
| `styles.css` (global) | `.act` | `.icon-action-button` (13 uses, including the entity editor and the matching components) |
| `styles.css` | `.section-label` | unchanged |
| `styles.css` | `.snackbar-success`, `.snackbar-error` | unchanged names (they are Material `panelClass` values, a common convention); the two other definitions, inside `::ng-deep` in `gestion-projets.scss` and `gestion-sources.scss` (different colours, see §14), are removed and `.snackbar-info` / `.snackbar-warning` are moved here, so that one definition applies |
| `gestion-projets.scss` | `@keyframes fade-in` / `slide-in` / `slide-up` + `.animate-fade-in` (0.25 s), `.animate-slide-in`, `.animate-slide-up` | `styles.css` theme animations `animate-projects-page-fade-in`, `animate-detail-panel-slide-in`, `animate-modal-slide-up` with the same timings |
| `gestion-sources.scss` | `@keyframes fade-in` / `slide-in` + `.animate-fade-in` (0.3 s ease-in-out), `.animate-slide-in` | `animate-data-sources-page-fade-in` (its own timing), `animate-detail-panel-slide-in` (same as above) |
| `liste-entites.html` `<style>` | `@keyframes fadeIn` + `.animate-fade-in` (0.3 s, with a 10 px drop) | `animate-entity-list-fade-in-down`; the `<style>` block is removed |
| `liste-entites.html` `<style>` | `.table-fixed`, `.truncate` (same rules as the Tailwind utilities) | removed: the utilities apply |
| `liste-entites.html` `<style>` | `.truncate-gradient` | removed (unused) |
| `gestion-projets.scss` | `tr.group:hover .opacity-0 { opacity: 1 }` | utility `group-hover:opacity-100` on the element (Tailwind's own way) |
| `gestion-sources.scss` | same rule | same |
| `gestion-projets.scss` | `tr.border-l-4 { border-left: 4px solid #22c55e }` (overrides the utility) | `projects-page__active-project-row` with the same rule, on the active row instead of `border-l-4` |
| `gestion-projets.scss` | `@media (max-width: 768px) { .w-96 { width: 100vw } }` | utilities `w-screen md:w-96` on the detail panel |
| `gestion-projets.scss`, `gestion-sources.scss` | `::-webkit-scrollbar*` (component-scoped) | kept in each page's `.scss` (they style the page's own scrollable elements); not made global, which would change the other pages |
| `gestion-sources.scss` | `.hidden-mobile`, `.filter-*`, `.search-field`, `.stats-*`, `.stat-*`, `.tool-chip`, `.tools-list`, `.export-button`, `@keyframes slide-down`, `fadeIn`, `slideUp` | **deleted** (used by no template: leftovers of a filter menu and a statistics dialog) |
| `gestion-ressources.scss` | the whole file: a byte-for-byte copy of `gestion-sources.scss`, none of whose classes the Entities page uses | reduced to the `::-webkit-scrollbar*` rules (the only ones that apply), renamed `entities-page.component.scss` |
| the 9 empty `.scss` files (`create-entity`, `file-viewer`, `liste-entites`, `nav-bar`, `ontology-manager-dialog`, `rico-properties`, `sparql`, `type-selector`, `app.component`) | | deleted, with their `styleUrl` |
| `iri-chip-input` inline `styles` | `.dense` | `.iri-chip-input--dense` |
| `entity-editor-dialog.scss` | `.ontology-tabs` | unchanged (already explicit; the editor is out of scope) |

*Check while applying*: compare the pages before and after with screenshots (Projects with the
detail panel open and a modal, Datasources with the detail panel, Entities with a list), the
CSS being the one place where the compiler does not catch a mistake.

### 12.9 Still not renamed

- The **values** inside the matching configuration that users write (comparator names `auto`,
  `string`, `linkedEntity`…, option names): they are configuration vocabulary, documented, not
  identifiers.
- The **file names** on disk (`data_matching.json`, `natural_language_query_history.json`,
  `matching-configuration.json`, `project-backup.trig`, `internal-data.ttl`): renaming them would
  need a migration of every project directory for no gain in clarity.
- The RDF vocabulary (`app:sourceTool`, `app:lastImport`…) stored in the projects.
- `NlQueryDialogComponent`, `NavBarComponent`, `FileViewerComponent`, `SparqlPageComponent`, the
  matching dialogs: their class names already follow §0.

---

## 13. Order of work and verification

Each step is one commit (or a few), builds, and leaves the application working.

1. **Dead code** (§11), frontend and backend. `tsc --noEmit -p tsconfig.app.json`, `ng build`,
   `mvn test -Dtest='*Test'`.
2. **Before the contract changes, a safety net** (backend): a serialisation test per DTO
   family that writes one instance to JSON and compares the property names with a fixture,
   and the "old file still loads" tests of §12.4 / §12.5, written **against the current names**
   first. They pass before the rename; after it, the fixtures of the serialisation test are
   updated to the new names, and the old-file tests must pass unchanged.
3. **HTTP contract** (§12.2, §12.3, without the enum values), one area per commit, each
   changing backend and frontend together: entities, ontology catalog (+ `configuration.json`),
   projects, data sources and importers, questions in natural language and SPARQL, data
   matching (+ the configuration file, §12.5), errors and success bodies (Problem Details, one
   frontend helper `backendErrorMessageOf(httpError)` replacing the four copies of
   `err?.error?.error ?? err?.error?.message`). For each: `mvn test`, `ng build`, and a `curl`
   on each renamed endpoint against a scratch project. Electron's probe and `README.md`.
4. **Frontend services and models** (§4, §5): split `GestionRessourcesService` by moving
   methods unchanged, rename the others, update every caller (including the entity editor and
   its service); models typed with the (already renamed) DTO names and the **current** enum
   values as unions. Build.
5. **Enum values** (§12.3, *Enumerated values*): Java enums, then the unions in the frontend
   models; fix every place `ng build` rejects; the `grep` of §12.3 for the rest.
6. **Directories, files, classes, selectors** (§3) with `git mv`, then imports, `<app-…>` tags,
   `app.routes.ts` (component types, the guard **and the new paths**, §12.6), the
   `routerLink`s and `router.navigate`s, `app.component.ts`. Build.
7. **Members, component by component** (§6–§10), each with its template: rename in the `.ts`,
   then every `{{ }}`, `(event)`, `[input]`, `*ngFor` variable and `#ref` of the `.html`; the
   strict template check of `ng build` catches what is missed. For each rename, `grep -w` the old
   name in the whole `src/` first, so that two different things with the same old name
   (`selectedType`, `selectedOntology`, `onImportFile`, `name`, `changed`) are renamed
   **separately**, each to its own new name. The `localStorage` key with its migration (§12.7).
8. **Stylesheets** (§12.8), with screenshots of the pages before and after.
9. **Docs**: `CLAUDE.md` (Frontend component relations, Services list, the REST endpoints
   table and the paths quoted in the backend sections, the naming bullet with the §0 suffixes,
   the new *HTTP contract* bullet of §12.1 replacing *DTO naming*, the CSS rules of §12.8 in the
   *Frontend* bullet; `GestionProjetsService` mentioned there does not exist), `GLOSSARY.md`
   (§2, the page paths, the configuration keys), `README.md` (`/api/...`), and `grep` of the
   old names in `Doc/` and `.claude/plans/` (plans are history: only the current ones get a
   note).
10. **Checks**:
    - `grep -rnwE` for every old class, file, selector, endpoint path, query parameter and DTO
      name: only `.claude/plans/` (and the `@JsonAlias` / loader fallbacks of §12.4–§12.5) may
      still contain them;
    - `tsc`, `ng build` (strict templates), `npm test` (the two specs: nav-bar and, until §11,
      type-selector), `mvn test -Dtest='*Test'`;
    - **an existing project created with the current version** (copy its directory first):
      open it with the new build: the question history, the matching links and last runs, the
      last import of each source and the matching configuration show as before; restore a
      backup made with the current version; import a matching configuration exported by the
      current version;
    - manual pass in the browser on a scratch project (same setup as the editor check):
        - Projects: create, select (detail panel), rename the active project, open, export the
          internal source and a backup, import a backup, close; an error case (create a project
          with an existing name) shows the backend message;
        - Datasources: create an external source from `samples/dataset1/Tiny.ttl`, edit it,
          re-sync, filter, export JSON/CSV, delete; open the plugin directory / rescan;
        - Entities: TypeNavigator expand/collapse, pick a type, *Not typed*, *New <type>*, *New
          entity* (TypeSelectorDialog in creation mode), open an entity; in the editor: source
          badges (internal / external), *Edit the types*, *Add a property* with each value-kind
          filter, literal and IRI values, *Create* on a property with several range types
          (*Choose a type*), file preview, the "Same as" row;
        - Header: Ctrl/⌘+K, recent questions, Escape; question dialog with the built-in agent:
          SELECT → SPARQL page run, UPDATE → apply and open the entity, a CLARIFY round, history
          reuse and delete; the agent chosen is still selected after a restart (§12.7);
        - SPARQL page: examples, SELECT table/JSON, UPDATE, then the Entities page reloads; an
          invalid query shows the backend message;
        - Data matching: select a pair, run, review with the keyboard, compare, manual match,
          clusters, remove orphaned links; settings: edit a group, a validation error shown on the
          right field, preview, JSON view, export / import, leave with unsaved changes (guard);
        - the three renamed URLs, and the start of the application on `/projects`;
    - packaged build (`npm run build:all`, `npx electron .`): the backend probe still waits for
      the backend;
    - no new console error.

---

## 14. Bugs and oddities: description and fix

Checked against the code after the renaming and the enums (commit `0902660`), and the test setup
fix (`51e27c8`).

**Status (2026-12-10): applied** in seven commits, `fb4e780` … `0bb0e43` (one per line of §14.8),
with two deviations: item 26 needed no null check (`getOntologySchema` already returns an empty
schema when a file is missing or fails to parse, and warns once since the result is cached), and
item 24's scrollbar rules were deleted rather than made global. Builds, the 48 backend tests and
the frontend test pass; checked with `curl`: item 18, item 13, item 12 (a 400 now carries the
backend's detail). Browser checks of §14.8 done (except the question dialog's agent link, which
shows only when an agent is unavailable; covered by the build); they found two more bugs, fixed in
`55a1528` (see §14.9 items 33 and 34). Other new bugs found while checking are in §14.9.

Names below are the current ones. Each item has a **status**:
*open*, *partly fixed* (what remains is described) or *resolved* (kept for the record, nothing to
do). The fixes are grouped into commits in §14.8.

### 14.1 Entity list (`entity-list`) and Entities page (`entities-page`)

1. **Search and sort do nothing** — *open*.
   `applyEntitySearchAndSort()` and `clearTypeAndSearchFilters()` are empty: typing in the search
   box only shows the "Recherche" badge, the *Label* / *Creation Date* headers flip their arrow
   without sorting, the sort-order button and *Clear all filters* do nothing. Two more toolbar
   buttons (*Filtres avancés*, *Exporter les données*) have no `(click)` at all, and the sort
   columns still carry the old names `'titre' | 'date' | 'source'`.
   **Fix.** Keep `entitySummaries` as the `@Input()` and derive what is displayed:
   `entitySummariesShown` computed by `applyEntitySearchAndSort()` (also called from
   `ngOnChanges` when `entitySummaries` changes): filter on `label` (case- and accent-insensitive,
   `localeCompare`/`normalize('NFD')`), then sort by the chosen column with an
   `Intl.Collator(numeric)` for labels and ISO strings for dates (missing dates last). Sort columns
   become `'label' | 'createdAt' | 'modifiedAt'`, and the *Last Modified* header becomes sortable
   too. `clearTypeAndSearchFilters()` becomes `clearEntitySearchText()` (see item 3 for the type).
   The count ("N entities found") shows `entitySummariesShown.length` and, when a search is
   active, "of M". Delete the two dead toolbar buttons and the commented-out *Source* column.
   Placeholder: "Search by label…" (date and source are not searched). French texts of this
   component ("Recherche", aria-labels) become English.
2. **Row tracking and the mobile layout read fields that do not exist** — *open*.
   `trackEntitySummary` returns `(entitySummary as any).id`, always `undefined`; the `[title]` of
   both date cells and the mobile card read `$any(entitySummary).date`, also always `undefined`
   (the mobile card shows an empty line).
   **Fix.** Track by `entitySummary.iri`; the date cells' title is the full ISO value
   (`entitySummary.createdAt ?? ''`); the mobile card shows `createdAt | date:'short'`. Remove the
   `$any(...)` casts so that the compiler checks these fields.
3. **The × of the type badge writes to an `@Input()`** — *open*.
   `clearTypeShownInList()` sets `typeIriSelectedInNavigator = null`: the badge disappears and
   *New <type>* is disabled, but the list still shows that type's entities, the navigator keeps the
   type highlighted, and the next change detection of the parent puts the value back. The
   `'null:null'` sentinel tested in three places of the template is never produced any more.
   **Fix.** The type is chosen in the TypeNavigator, not in the list: remove the × of the type
   badge and `clearTypeShownInList()`; *Clear all filters* only clears the search text (rename it
   *Clear search*, shown only when there is one). Remove the `'null:null'` tests. Make the input
   read-only in spirit: `@Input() typeIriSelectedInNavigator: string | null = null` (the default
   `''` disappears too).
4. **The Entities page passes an ontology name nobody reads** (former item 14) — *partly fixed*.
   `getTypeUrlByName` is gone, but `loadEntitySummariesOfType(ontologyName, typeIri)` still stores
   `ontologyNameOfSelectedType`, read only to call itself again on reload.
   **Fix.** `loadEntitySummariesOfType(typeIri)`; delete `ontologyNameOfSelectedType`.
   `reloadEntitySummariesOfCurrentSelection()` also reloads the untyped entities when *nothing*
   is selected (first visit, after an update from a question): test `isUntypedEntitiesEntrySelected`
   instead, and do nothing when neither is selected.

### 14.2 TypeSelectorDialog (`type-selector-dialog`)

5. **Two paths for a type given by the caller** (former item 4) — *open*.
   `preselectedTypeIriOfNewEntity` (entity list) is pushed through the `chosenTypeIri` control's
   `valueChanges`: it becomes a chip labelled `":LocalName"` (no ontology name chosen yet), in a
   chip list the template hides for this case, so it cannot be removed although the data interface
   calls it "a removable chip". `fixedTypeIriOfNewEntity` (editor *Create*) does not make a chip
   and is read directly by the payload builder. Both are also copied into
   `givenTypeIrisOfNewEntity` for display. Moreover `createEntityOrResetFormAfterTypeEdit()` both
   creates the entity and, in type edit mode, only resets a form of a dialog that
   `closeWithEditedTypeChips()` has just closed. `typeSelectorDialogData: any` duplicates
   `injectedDialogData`, and the template reads both.
   **Fix.** One field in the data interface: `typeIriOfNewEntity?: string` (the type given by the
   caller, shown read-only), replacing both. `ngOnInit` turns it into a chip with the ontology's
   name, built by one helper `newInternalTypeChip(typeIri)` (also used by the `valueChanges`
   subscriber, which then only handles a type chosen in the select). The payload is always built
   from `chosenTypeChips`. Split the actions: `createEntityAndClose()` (create mode) and
   `closeWithEditedTypeChips()` (closes, nothing else). Remove `typeSelectorDialogData` and
   `givenTypeIrisOfNewEntity`; type `injectedDialogData` as `TypeSelectorDialogData` (not
   optional: the dialog is always opened with data). Update the two callers (entity list and the
   entity editor's *Create*) and `CLAUDE.md`.
6. **Custom-type branch pushing a string** (former item 5) — *resolved*: the branch is now a
   notice ("Types of other ontologies are not available yet"); nothing is pushed.
7. **`ricoFirstThenByNameComparator` is duplicated** (former item 19) — *open*.
   Identical copies in `entities-page` and `type-selector-dialog`, each with the RiC-O namespace
   hard-coded without `#`, plus `RICO_NAMESPACE_WITHOUT_HASH` in `entities-page`.
   **Fix.** One exported `ricoFirstThenByName` comparator and one `RICO_NAMESPACE` constant in
   `models/type-chip.model.ts` (next to `ontologyNamespaceOfType`), compared after stripping a
   trailing `#` / `/` like the backend's `normalizeNamespace`. The three `localNameOfIri` copies
   (entity list, entities page, type selector) move there too, as `localNameOfIri`.

### 14.3 Projects page (`projects-page`) and `ProjectHttpService`

8. **Typing the name of the active project publishes the unsaved copy** (former item 7) —
   *open*. The name input shown for the active project has
   `(ngModelChange)="publishEditedProjectAsActiveProject(...)"`: every keystroke publishes the
   edited copy through `activeProject$` (the header shows a name that is not saved), and since
   `activeProject.name` then equals the edited name, the `@if` that chooses between the two name
   inputs keeps its branch only by accident. If the user cancels, the header keeps the wrong name
   until the next reload.
   **Fix.** One name input, no `(ngModelChange)`; delete `publishEditedProjectAsActiveProject`.
   The active project is published only by `updateProjectNameAndDescription` (it already reloads
   it after a successful `PUT`).
9. **After a rename, the detail panel still holds the old name** — *open* (new; found while
   checking item 8, to confirm in the browser). `updateProject()` neither reloads the list nor
   updates `projectAsLoadedInDetailPanel`: `hasUnsavedProjectDetailEdits()` stays true, the list
   shows the old name, and a second save sends `PUT /projects/<old name>` (404).
   **Fix.** On success: `projectAsLoadedInDetailPanel = structuredClone(updatedProject)`,
   `projectEditedInDetailPanel = structuredClone(updatedProject)`, then
   `reloadProjectsAndActiveProject()`.
10. **The backup chooser receives the click event as a project** (former item 8) — *open*.
    `chooseBackupZipToImport(clickEventPassedAsProject)` stores the event in
    `projectAwaitingRdfFileImport`, a field meant for the Turtle import, and never cleared.
    **Fix.** `chooseBackupZipToImport()` without argument (template too), not touching that
    field; `onInternalSourceRdfFileChosen` sets `projectAwaitingRdfFileImport = null` once the file
    is read. Type it `ProjectDto | null`.
11. **`alert()` / `confirm()`** (former item 9) — *open*, wider than first noted.
    Projects page: 5 `alert()` (imports) and 1 `confirm()` (deletion). Datasources page:
    7 `confirm()` (re-import and deletion). Native dialogs block the window and look foreign in
    Electron.
    **Fix.** Results and errors through the snackbar (`snackbar-success` / `snackbar-error`, see
    item 21); the Turtle import message uses `importedTripleCount` of the `ImportResultDto` it
    already receives ("1,234 statements imported into the internal data source"). Confirmations
    through `ConfirmDialogComponent` (`warn: true` for deletion, with the project or source name
    in the details). The data-source re-import confirmations share one helper
    `confirmReimport(dataSource, fromWhere): Observable<boolean>`.
12. **Any 400 becomes "Name of project is invalid or already exists"** (rest of former item 23)
    — *partly fixed*. The four error shapes are now one Problem Details shape, but
    `ProjectHttpService.showErrorAndRethrow` still replaces the `detail` of every 400 (an invalid
    IRI prefix, a broken backup…) by that sentence.
    **Fix.** Use `backendErrorMessage(httpError, fallbackMessage)` from
    `shared/utils/backend-error-message.ts`, which already handles status 0 and `detail`; delete
    the special case.
13. **`isStoredOnDisk` is accepted and ignored** (former item 30) — *open*.
    The new-project form sends `isStoredOnDisk: true`, the backend takes `persistent` down to
    `ProjectService.createRepository`, which always builds a `NativeStore` (its comment says a
    `MemoryStore` "could" be used). An in-memory project would also break the "a project is a
    directory with a `store/`" rule.
    **Fix.** Remove the option: `isStoredOnDisk` from `OpenOrCreateProjectRequest`, the form and
    `ProjectHttpService`; the `persistent` parameters of `createProject`, `openProject`,
    `initEmptyProjectRepository` and `createRepository`. Requests that still send the field are
    accepted (Jackson ignores unknown properties here; check
    `spring.jackson.deserialization.fail-on-unknown-properties`).

### 14.4 Datasources page (`data-sources-page`) and `DataSourceHttpService`

14. **CSV export shifts the columns** (former item 10) — *open*. Six headers (`Short Name, Name,
    Type, Tool, Editable, Graph IRI`), five cells (no *Tool*); and a value containing `"` breaks
    the line.
    **Fix.** Add `dataSource.importerLabel ?? ''` as the fourth cell; write each cell through
    `csvCell(value) = '"' + String(value ?? '').replaceAll('"', '""') + '"'`; end lines with
    `\r\n` (RFC 4180).
15. **Import history and record count can never show** (former item 11) — *open*.
    `previousImportDates` (from `previousSyncs`) and `recordCount` are not in `DataSourceDto`;
    the *Import History* block, `toggleImportHistory` and
    `shortNameOfDataSourceWithImportHistoryShown` are dead.
    **Fix.** Remove the two model fields, their mapping, the block and its toggle (rule: a field
    no client reads is removed; here, a field no server sends). The last import is already shown
    from `lastImport`; a real history would need the backend to keep past `lastImport`s, a feature
    to decide separately.
16. **`isFileLoading`** (former item 12) — *resolved*: the field is gone.
17. **`DataSource.id` duplicating `shortName`** (former item 13) — *resolved*: the model has no
    `id`; the page uses `shortName`.
18. **Editing a data source updates its *Last sync* date** (former item 31) — *open*.
    `DataSourceService.updateDataSource` ends by replacing `app:lastSync` with now ("mise à jour
    automatique de la date de modification"), so renaming a source or changing its description
    makes it look freshly synchronised.
    **Fix.** Delete those three lines: `app:lastSync` is written only by an import
    (`importIntoSource`) and the creation. If a modification date is wanted, write
    `dcterms:modified` on the source's descriptor and expose it as `DataSourceDto.modifiedAt`
    (and show it in the detail panel); not needed to fix the bug. Test: a `DataSourceImportTest`
    case that updates the description and checks that `lastSyncedAt` is unchanged.

### 14.5 Other frontend components

19. **Ontology labels: a dialog never opened, a map never displayed** (former items 6 and 15) —
    *open*. The second `ONTOLOGY_LABELS` map is gone, but `OntologyLabelsDialogComponent` is
    still opened nowhere, and `OntologyLabelsService` / `DEFAULT_ONTOLOGY_LABELS` are used only by
    that dialog. The ontology names shown everywhere come from `configuration.json` (`name`).
    **Fix.** Delete the dialog, `services/ontology-labels.service.ts` and
    `models/ontology-labels.ts`, and the `ontology-labels-dialog` entries of `CLAUDE.md` and
    `GLOSSARY.md`. (Alternative, if a user-editable label is wanted: store it per project on the
    backend; not planned.)
20. **`switchToAgent(id)` only calls `selectAgent(id)`** (former item 17) — *open*.
    **Fix.** Call `selectAgent(agentStatus.agentId)` from the two template places; delete
    `switchToAgent`.
21. **A selected source pair that disappeared stays selected** (former item 18) — *open*.
    In `DataMatchingPageComponent.reloadOverview`, `selectedSourcePair = sourcePairToSelect ??
    selectedSourcePair ?? null` keeps the old pair (with stale counts) when it is no longer in the
    overview (a source deleted), and the next line repeats the assignment.
    **Fix.** `this.selectedSourcePair = sourcePairToSelect ?? null;` and, when it becomes null
    while a pair was selected, clear the `a` / `b` query parameters.
22. **`console.log` of whole payloads** (former item 21) — *partly fixed*, still in
    `DataSourceHttpService` (every request and every mapped source), `data-sources-page` (filter
    clicks, and `hasNoInternalDataSourceYet()`, which the template calls on every change detection,
    logging each time), `type-selector-dialog` (the whole ontology catalog, the payload),
    `entities-page` (the catalog, each list), `entity-list`, `projects-page`.
    **Fix.** Remove these `console.log` calls (keep `console.error` in error branches). In the same
    commit, `hasNoInternalDataSourceYet()` becomes a field `hasInternalDataSource` updated when
    `dataSources$` emits, so the template no longer runs a filter on each change detection.

### 14.6 Styles

23. **Snackbar colours defined four times** (former item 25) — *open*.
    `styles.css` colours the Material surface (green-600 / red-600); `projects-page`,
    `data-sources-page` and `entities-page` each define `.snackbar-success/error/warning/info` on
    the host inside a top-level `::ng-deep` (other colours, plus warning and info). Since a
    top-level `::ng-deep` is global once its component has been shown, the colour depends on the
    pages visited before.
    **Fix.** One definition in `styles.css` for the four classes, on `.mdc-snackbar__surface`
    (plus the label and action colours), documented with the global classes; delete the three
    `::ng-deep` blocks. Use `['snackbar-…']` consistently as `panelClass` (the Datasources page
    passes a string, which works but differs). Check `warning` / `info` are used; delete those
    that are not.
24. **Copied stylesheet on the Entities page** (former item 26) — *partly fixed*. The unused
    classes are gone; what remains of `entities-page.component.scss` is the snackbar block (item
    23) and the scrollbar rules, identical in `projects-page` and `data-sources-page`. These
    `::-webkit-scrollbar` rules are emulated-encapsulated selectors and do not reach the page's
    scrollable elements reliably.
    **Fix.** After item 23, move the scrollbar rules once to `styles.css` (scoped under
    `app-root main`) if the look is wanted app-wide, else delete them; then delete the emptied
    `.scss` files and their `styleUrl` (CSS convention).
25. **Component styles redefining Tailwind utilities** (former item 27) — *resolved*: the
    classes were renamed BEM-style and the animations declared once as theme variables. Leftover
    nit: `projects-page-fade-in` and `data-sources-page-fade-in` are the same keyframes (0.25 s vs
    0.3 s); merge them into `--animate-page-fade-in` when touching `styles.css` for item 23.

### 14.7 Backend

26. **`OntologyService.getOntologyCatalog()`** (former item 28) — *partly fixed*. The entry is now
    put once and `contextProperty` is no longer copied, but:
    `ontologySchemaDto.getTypes()` is still called without a null check (a namespace of
    `configuration.json` whose file failed to parse makes `GET /ontologies/catalog` fail with a
    500 for the whole catalog), and every type used in the project is printed to standard output
    on each call.
    **Fix.** Skip the schema-dependent parts when `getOntologySchema(namespace)` is null (empty
    `otherDefinedTypes` and `propertyDefinitions`, empty hierarchy) and log a warning once at
    preload rather than per request; delete the `System.out` block. Same for the two
    `System.out.println` of `RdfBackApplication` and `RicoDigestService` (use the SLF4J logger).
    Test: a unit test with a configuration entry whose file is missing.
27. **`ProjectController.updateProject` printing the description** (former item 29) —
    *resolved*.
28. **Two shapes for a project** (former item 22), **four error shapes** (former item 23, except
    what item 12 describes), **project name in `ImportResult.message`** (former item 24) —
    *resolved* by §12: one `ProjectDto`, Problem Details only, `POST /projects/backups` answers
    the restored `ProjectDto`.
29. **`CLAUDE.md` out of date** (former item 16) — *resolved* (rewritten with the renaming).
30. **`ricoGraphIri` "à vérifier"** (former item 20) — *resolved*: deleted with the dead code
    (§11).

### 14.8 Order of work

Each line is one commit; build (`ng build`, `mvn -q compile`), the backend tests and the frontend
test run after each; the browser checks are listed with the commit.

1. *Backend*: items 18 (last sync), 26 (catalog null check, `System.out`), 13 (`persistent`), with
   their tests. Browser: edit a source's description, *Last sync* unchanged; create a project.
2. *Entity list and Entities page*: items 1, 2, 3, 4. Browser: search, sort on each column,
   *Clear search*, mobile width, switch types, untyped entities.
3. *TypeSelectorDialog*: items 5, 7. Browser: *New <type>* from the list, *New Entity*, *Create*
   next to a property in the editor, edit the types of an entity.
4. *Projects page*: items 8, 9, 10, 12. Browser: rename the active project twice in a row, rename
   another project, import a backup, an invalid prefix shows the backend's message.
5. *Native dialogs and snackbars*: items 11, 23, 24, 25. Browser: every import, delete a project
   and a source, the colour of a success and an error snackbar from each page, in any order.
6. *Datasources page*: items 14, 15, 22. Check the CSV in a spreadsheet.
7. *Small removals*: items 19, 20, 21, with `CLAUDE.md` and `GLOSSARY.md`. Browser: delete a
   source while its pair is selected on the matching page.

### 14.9 Found while applying §14 (not fixed)

31. **Renaming a project damages it** — *fixed* in `687ffde` (internal source found by its kind; property graph moved; projects damaged earlier repaired at open, including a project renamed twice, whose prefix is in the graph of its first name), seen with `curl` seen with `curl` (`PUT /projects/fixcheck` then
    `/projects/fixcheck2`). `ProjectService.updateProject` copies the project's triples from
    `metadataCtx(newName)` instead of `metadataCtx(oldName)`: nothing is copied and the old
    graph is left behind, so the renamed project loses `app:prefix` (`iriPrefix` null: new
    entities get no prefix) and `dcterms:created` until the next open. Worse, the internal data
    source keeps its descriptor `<oldName>_internal` and graph `urn:datasource:<oldName>_internal`,
    while `RdfEntityService`, `FileImportService` and `FileExportService` compute
    `<newName>_internal`: after a rename, the internal data is no longer found by the entity
    editor, the export or the import. Renaming a project that is not open also opens it.
    **Fix.** In one transaction: move the metadata graph (`metadataCtx(old)` → `metadataCtx(new)`,
    subject `projectIri(old)` → `projectIri(new)`), and either rename the internal source (its
    descriptor's `app:shortName` / `app:graph`, its graph's statements copied to the new graph IRI,
    the matching links of `data_matching.json` whose `dataSource` is the old name) or — simpler and
    safer — stop deriving the internal source's name from the project name: read it from the
    descriptor whose `app:sourceType` is "internal" (`DataSourceService.internalDataSource()`),
    which also makes old backups keep working. Reopen the previously open project (or none) after
    renaming one that was not open. Test: rename, then create an entity and export.
32. **A failed project creation closes the open project** — *fixed* in `687ffde` (validation first; on failure the directory is removed and the previous project reopened; opening an unknown project is a 404). `POST /projects` with an
    invalid name ("bad name!") answers 400 but `/projects/current` is then closed:
    `createProject` closes the current project before validating, and its catch closes again.
    The failed creation also leaves an empty project directory behind ("bad name!" was listed
    as a project afterwards).
    **Fix.** Validate the name and prefix before touching `ProjectContext` or the disk; on
    failure, keep the project that was open and create no directory.
33. **Clicks lost in the TypeNavigator** — *fixed*. `typeNavigatorSectionsOf` returns new objects
    on each change detection, so the sections' buttons were recreated each time; once a type's
    tooltip was open (hovering for 0.6 s), its animation ran change detection continuously, the
    hovered button was replaced about 2,600 times a second, and a click on it was lost. Fixed
    with `trackBy: trackTypeNavigatorSectionByName`.
34. **The project sort drop-down showed empty** — *fixed*. `projectSortField` defaulted to
    `'lastModified'`, which none of the options (`name`, `created`, `modified`) has.
35. **While the active project's name is edited, the panel's status says "Closed"** — *fixed* in `687ffde`,
    minor. The panel compares `activeProject.name` with the *edited* name. **Fix.** Compare with
    `projectAsLoadedInDetailPanel.name` (the four places in the panel template).
36. **The BIO ontology file never parsed** — *fixed* in `8ef3e43`. `OntologyService` parsed the
    files with an empty base IRI and `bio.rdf` has `rdf:about=""`: `[Rio fatal] Not a valid
    (absolute) IRI`, no BIO type or property offered. The namespace is now the base IRI.

