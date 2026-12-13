# Renaming plan — the rest of the frontend (models, services, shared code, application shell, Electron bridge)

Goal: give every name in `Frontend/src/` **outside the components** the treatment that
`components-naming.md`, `entity-editor-naming.md` and `backend-naming.md` gave to the components
and to the backend. Each name should say what it holds or does, use the vocabulary of
`GLOSSARY.md`, and mean one thing only. **Pure renaming: no behaviour change.**

**Status (2026-12-12): applied** on branch `frontend-naming`, every section, the optional ones
(§6, §7, §8 with the SSR files) as separate commits. Deviations:
- steps 2 and 3 of §10 are one commit (the data source model and its service change together);
- `displayNameOfEntityNode` (was `nodeName`) is used by 7 components, not 5: `data-matching-page` and
  `matching-preview-panel` call the function directly;
- `matching-preview-panel` no longer imports `MatchingHttpService` (it only used its static method);
- §7: the range candidates of the entity editor are typed `EntitySummary[]` (instead of `any[]`), so
  that §6 found their `label` reads; the editor's map of the properties to save is typed `EntityProperty`;
  `UpdateDataSourceRequest.sourceLocation` may be null (the form sends it as is);
- §6: `MentionedEntityDto.displayName` reads `label` too (it is stored in the question history), like
  `EntityNodeDto`; the agent tool output and the built-in agent's texts are unchanged (only the fields
  they read were renamed); the entity list's sort column is `displayName`;
- §8: removing the client hydration provider makes the initial bundle 30 kB smaller;
- verified: `ng build` (same two warnings as before), `ng test`, backend `mvn test` (80 tests and
  `contextLoads` on a scratch data directory), the type check of `tsconfig.app.json`
  (which also covers the SSR files), `node --check` of the Electron files, the old-name grep of §10.

Scope:
- `src/app/models/*`, `src/app/services/*`, `src/app/shared/**`, `src/app/app.*`, `src/main*.ts`,
  `src/server.ts`, `src/types/electron.d.ts`, `src/styles.css`;
- the **call sites** of these names in `components/` (imports, the fields that hold a shared
  helper, templates, the few model fields bound in forms). Component members whose names the
  three previous plans chose are **not** renamed (§9);
- the Electron bridge (`electron/electron-preload.js`, the IPC handlers of `electron/main.js`), because
  `electron.d.ts` declares it and both sides change together (§5.9);
- an **optional** contract phase that changes backend DTOs and frontend models together (§6),
  and an optional typing step (§7).

The audit read every file outside `components/` (35 TypeScript, HTML and CSS files, about 2,000
lines), plus every component call site of their exports. The bugs and oddities found along the way are in §11. The renaming
does **not** fix them; §11 gives a fix for each, to apply separately.

The naming scheme (§1) is written into `GLOSSARY.md` (*Naming in the code → Frontend*) with this
plan. The new concepts (§3) go into the glossary when the plan is applied, because they name
code that does not exist yet.

---

## 0. What the audit found, in short

The services and the models were renamed once already (`components-naming.md` §4–§5), so the
remaining problems are of five kinds:

1. **Different naming schemes side by side.** Wire models are named three ways: `ProjectDto` and
   `EntityTypeDto` keep the backend's `Dto` suffix, while `EntitySummary`, `MatchLink`, `AgentStatus`
   and `ImportResult` drop it. The frontend `CreateExternalDataSourceRequest` has the name of a
   backend request body but is *not* the body. Closed lists are sometimes a named type
   (`MatchStatus`), sometimes an inline union (`'SELECT' | 'UPDATE'` four times, `Conflict.kind`,
   `Importer.origin`).
2. **Functions and constants in `models/`.** `CLAUDE.md` says the models are interfaces.
   `type-chip.model.ts` holds five ontology/IRI helpers, and `matching.model.ts` holds the CURIE
   helpers, the display name of an entity node and two label tables. Eight interfaces live in
   `services/nl-query.service.ts` and one in `services/matching-http.service.ts`.
3. **Names that conflate two things or say nothing.** The data source field `sourceType` holds the
   *data source kind* (the glossary forbids `type` for it). `normalizedNamespace(namespace)` has the
   name of the backend's `normalizedNamespaceOf(iri)`, a different operation. `RICO_NAMESPACE`
   (without `#`) has the name of the backend constant, which has the `#`. `IMPLICIT_PREFIXES` is the
   backend's `STANDARD_NAMESPACE_BY_PREFIX`. `nodeName` gives a *display name*. `getAllDataSources()`
   also publishes the list, and `reloadDataSources()` is its private twin. `importProjectBackupZip`
   *restores* a backup. `openDirectory` *shows* a directory in the file manager.
4. **Short or generic names**: `http` (6 services), `dialog`, `ref`, `data`, `d`, `mono`, `warn`,
   `s`, `v`, `i`, `ns`, `p`, `best`, `dry`, `ok`, `err`, `verb`, `parts`, `success`, `canceled`.
5. **Same concept, two spellings**: `…InternalSource` next to `…InternalDataSource`, `prefixes` vs the
   glossary's `namespaceByPrefix`, `removeOrphaned` (HTTP `DELETE`) vs `deleteDataSource`.

---

## 1. Naming scheme for the frontend (written in `GLOSSARY.md`, *Naming in the code → Frontend*)

### 1.1 Files and directories

| What | Where | Rule |
|---|---|---|
| Interfaces and string-literal unions describing data | `src/app/models/<concept>.model.ts` | no functions, no constants (except the `…_ID` of a wire value, §5.3) |
| Pure functions and their constant tables | `src/app/shared/utils/<topic>.ts` | named after the topic (`iri-names.ts`, `curies.ts`); mirror the backend helper when there is one (`core/IriNames` → `iri-names.ts`) |
| Components shared by several pages | `src/app/shared/ui/` | the component suffix rules of *Naming in the code* |
| Services | `src/app/services/` | `<area>-http.service.ts` for HTTP only, else `<concept>.service.ts` |
| Ambient declarations (Electron bridge) | `src/types/*.d.ts` | |

### 1.2 Models

| Kind | Rule | Examples |
|---|---|---|
| Shape received from or sent to the backend | the backend DTO's name **without** `Dto`; field names exactly the DTO's | `EntitySummary` (`EntitySummaryDto`), `Project` (`ProjectDto`) |
| Request body | the backend `…Request` name, unchanged | `CreateProjectRequest`, `SparqlRunRequest` |
| Closed list | a `type` alias of string literals, with the **name of the Java enum** and its values | `DataSourceKind`, `SparqlOperation`, `ConflictKind` |
| Nested object of a DTO | its own interface, named like the backend nested DTO | `ProposalDiff`, `PluginDirectories` |
| Frontend-only shape (mapped, form value, method argument) | named after the glossary concept and what it adds; never the name of a backend DTO or request | `DataSource` (mapped `DataSourceDto`), `DataSourceFormValue`, `ExternalDataSourceToCreate` |
| Dialog data | `<Dialog>Data` (already the rule) | `ConfirmDialogData` |

### 1.3 Services and their methods

| What | Rule | Examples |
|---|---|---|
| Base URL field | `<area>ApiUrl` | `matchingApiUrl` |
| Injected Angular services | named after the class: `httpClient`, `matDialog`, `snackBar` | never `http`, `dialog` |
| `GET` of one resource or a list | `get<Resource>` | `getMatchingOverview()` |
| `GET` that may answer nothing | `find<Resource>` | `findInternalDataSourceShortName()` |
| `GET` that also publishes into a subject | `reload<Resource>` | `reloadActiveProject()`, `reloadDataSources()` |
| `POST` creating | `create<Resource>`; add what else it does | `createExternalDataSourceAndImport()` |
| `PUT` | `update…` (fields set) / `replace…` (whole part replaced) | `updateLinkNote()`, `replaceInternalPartOfEntity()` |
| `DELETE` | `delete…` | `deleteOrphanedLinks()` |
| Action endpoint | the glossary verb | `run…`, `sync…`, `rescan…`, `cancel…`, `restore…`, `import…`, `export…` |
| Subjects | private `<value>Subject`, public `<value>$`; event subjects say what happened (`linksChanged$`, `sparqlUpdateApplied$`) | |

### 1.4 Variables, fields, parameters

The *Backend* table of `GLOSSARY.md` applies unchanged (`…Iri`, `…Count`, `…By…`, `is/has/was/can/are…`,
`dataSourceShortName`, `dataSourceKind`, `displayName`, `namespaceByPrefix`, no one-letter names
outside trivial lambdas). In addition:

| What it holds | Name | Never |
|---|---|---|
| A `Date` object, frontend side | `…At`, like the ISO string it is parsed from (`lastSyncedAt`) | `…Date` |
| A dry run flag passed to a method | `isDryRun` (the query parameter stays `dryRun`) | `dryRun` as a boolean variable |
| A constant table | `UPPER_SNAKE_CASE`, maps `<VALUE>_BY_<KEY>` | `…_HELP`, `…_LABELS` |
| The text of a tooltip / label shown to the user | `…TooltipText`, `…Label` | `tooltip` |

### 1.5 The shorthand-property hazard (to follow when applying any renaming)

Several bodies and query objects are built with **shorthand properties**
(`{ dataSourceShortNameA, dataSourceShortNameB }`, `{ action, note }`, `{ typeGroup, prefixes, includeSubclasses }`,
`{ translationRequestId, agentId, question, clarifications }`, `{ agentId, apiKey }`). Renaming the
variable would silently rename the **JSON key** or the query parameter. Rule: when a variable used in
a shorthand property is renamed, write the key explicitly (`{ action: linkAction, note }`). §5 marks
each place with ⚠.

---

## 2. Conflations and misleading names to undo

| Current name | Where | What it suggests | What it is |
|---|---|---|---|
| `DataSource.sourceType` / `DataSourceFormValue.sourceType` | `data-source.model.ts`, form of the Datasources page | a type (glossary: `type` is an `rdf:type` class) | the *data source kind* (`INTERNAL` / `EXTERNAL`), the backend `kind` |
| `graphIRI` | `DataSource` | — | the *data source graph* IRI; every other IRI field is `…Iri` |
| `createdDate`, `lastSyncDate` | `DataSource` | — | `Date`s parsed from `createdAt` / `lastSyncedAt`; `createdDate` is never read |
| `CreateExternalDataSourceRequest` (frontend) | `data-source.model.ts` | the request body of `POST /data-sources/external` | the **argument** of the service method; the real JSON part is the object the service builds (the backend `CreateExternalDataSourceRequest`) |
| `ProjectDto` vs `EntitySummary` | models | two conventions | both are backend DTOs seen from the frontend |
| `getAllDataSources()` / private `reloadDataSources()` | `DataSourceHttpService` | a plain `GET` / a reload | the first `GET`s **and publishes** to `dataSources$`; the second calls the first and ignores the answer |
| `getInternalDataSourceShortName()` | idem | a getter | a `GET` that may answer `null` (no internal source) and republishes the list |
| `createInternalSource` / `createEntityInInternalSource` / `importRdfFileIntoInternalSource` vs `exportInternalDataSourceAsTurtle` | three services | two concepts | one: the *internal data source* |
| `createExternalSource` | `DataSourceHttpService` | creation only | creates **and imports** |
| `importProjectBackupZip` | `ProjectHttpService` | an import | *restores* a backup (glossary *Backup*, endpoint `POST /projects/backups`) |
| `loadImporters()` | `ImporterHttpService` | the importers | the whole *importer catalog* (importers, plugin problems, plugin directories) |
| `overview()`, `run()`, `runAll()`, `updateNote()`, `removeOrphaned()` | `MatchingHttpService` | — | `GET /matching/overview`, a *matching run* of one / of every *source pair*, `PUT` of a *link* note, `DELETE` of the *orphaned links* |
| `applyAction()` / `removeOrphaned()` | `MatchingActionsService` | any action | a *link action* (ACCEPT / REJECT / UNDO) / the removal of the orphaned links, each with dry run → confirmation → apply → undo |
| `MatchingHttpService.errorMessage(err)` | static on an HTTP service, called by 10 components | — | a fourth way to turn an HTTP error into a message (§11.9) |
| `LinkQuery` | `matching-http.service.ts` | a query language | the filters and page of `GET /matching/links` (*link filter*) |
| `nodeName(n)` | `matching.model.ts`, held as `nodeName = nodeName` by 5 components | the node's name | the *display name* of an *entity node*: its recorded name, else its IRI |
| `IMPLICIT_PREFIXES` | `matching.model.ts` | — | the *standard prefixes*, the same map as the backend's `RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX` |
| `prefixes` (parameters of `expandCurie`, `compactIri`, `getTypeGroupCoverage`) | | CURIE prefixes | a prefix → namespace map (`namespaceByPrefix`). The matching configuration **file key** `prefixes` stays |
| `normalizedNamespace(namespace)` | `type-chip.model.ts` | the backend `IriNames.normalizedNamespaceOf(iri)` (namespace of an IRI) | strips the trailing `#` / `/` of a namespace: the backend `IriNames.withoutTrailingSeparator(namespace)`. Its comment still names the former `OntologyService.normalizeNamespace` |
| `RICO_NAMESPACE` | `type-chip.model.ts` | the RiC-O namespace (backend `RdfNamespaces.RICO_NAMESPACE` ends with `#`) | the *normalized* RiC-O namespace, without `#` |
| `COMPARATOR_HELP`, `STALE_REASON_LABELS` | `matching.model.ts` | — | maps comparator name → help text, stale reason → label |
| `ConfirmDialogData.warn`, `details[].mono` | `confirm-dialog` | a warning / a mono font | the action is destructive (red button) / the value is shown in a monospace font |
| `SourceBadgeComponent.name` | `source-badge` | the badge's name | the *short name* of the value's data source |
| `ref`, `data` | `ConfirmDialogComponent` | — | `dialogRef` and `confirmDialogData`, as in every other dialog |
| `openDirectory(dirPath)` | Electron bridge | opens a directory chooser | **shows** an existing directory in the OS file manager; `selectDirectory` is the chooser |
| `selectFile()` / `selectDirectory()` | Electron bridge | select | open a chooser and answer the chosen **path** (or `null`) |
| `SaveFileResult.success` / `canceled` / `error` | Electron bridge | — | booleans without `is/was`, an error **message** |
| `open(ontologyCatalog, entityIri)` / `openLoadingOntologyCatalog(entityIri)` | `EntityEditorDialogService` | open anything / "open a loading catalog" | open the *entity editor* on an initial entity / load the ontology catalog **then** open the editor |
| `QuestionHistoryEntry.sparqlOperation`, `SparqlHandOff.operationKind`, `QuestionProposal.proposalKind` | `nl-query.service.ts` | | three inline unions; the first two are the same list (`SparqlOperation`) |
| `Stack.items` | `shared/utils/stack.ts` | | the items, **bottom first** (`peek` reads the last) |

---

## 3. Glossary changes (`GLOSSARY.md`, written when the plan is applied)

### 3.1 New concepts

| Concept | Definition | Code |
|---|---|---|
| **Active project** | the *open project* as the frontend knows it, published to every page; `null` when none is open | `ProjectHttpService.activeProject$`, `reloadActiveProject()` |
| **Published data sources** | the list of data sources the Datasources page shows, republished after every change | `DataSourceHttpService.dataSources$`, `reloadDataSources()` |
| **External data source to create** | what the Datasources form gives to create an external source: the form value, the file to upload, the importer settings | `ExternalDataSourceToCreate` |
| **Importer settings** | the importer, its options and base IRI chosen in the form, sent on creation and on sync | `ImporterSettings` |
| **Link action** | ACCEPT, REJECT or UNDO applied to one or several *match links* | `LinkAction`, `MatchingActionsService.applyLinkAction` |
| **Link change / dry run / side effects** | any change of the links (link action, manual link, removal of orphaned links). It is first asked as a *dry run*, which answers what would change without changing anything. Its *side effects* (inferred links added or removed, warnings) are confirmed by the user before the change is applied | `LinkChangeResult`, `isDryRun`, `dryRunThenConfirmThenApply` |
| **Link filter** | the filters of the review panel (statuses, type group, minimum score, search text, superseded, orphaned) plus the page | `MatchLinkQuery` |
| **Matching overview** | the data sources, source pairs with their counts and staleness, conflicts and configuration status shown by the *Data matching* page | `MatchingOverview` |
| **Stale reason** | why a source pair needs a new run: never run, data changed, settings changed, decisions revoked | `StaleReason`, `LABEL_BY_STALE_REASON` |
| **Matchable entity** | an entity offered by the manual match dialog, with the nodes it is already matched with | `MatchableEntity` |
| **Display name of an entity node** | the name recorded in a link for an entity node, else its IRI | `displayNameOfEntityNode` |
| **Remembered agent** | the last agent used in the question dialog, kept in the browser's `localStorage` | `NlQueryService.lastUsedAgentId()` |
| **Backend error message** | the text shown for a failed call: the `detail` of the Problem Details, else a fallback | `shared/utils/backend-error-message.ts` |
| **Electron bridge** | the functions the desktop shell gives to the pages (`window.electronAPI`): file and directory choosers, save dialog, showing a directory, path of a dropped file. Absent in a plain browser | `types/electron.d.ts`, `electron/electron-preload.js` |
| **Saved file type** | the label and extensions given to the save dialog, so that an export keeps its extension | `SavedFileType` |

### 3.2 Code names in existing entries

- *Standard prefixes*: add the frontend `STANDARD_NAMESPACE_BY_PREFIX` (`shared/utils/curies.ts`).
- *Namespace key / normalized namespace*: add `withoutTrailingSeparator`, `RICO_NORMALIZED_NAMESPACE`
  (`shared/utils/iri-names.ts`).
- *Local name*: add `localNameOfIri` (`shared/utils/iri-names.ts`).
- *Import result*: `ImportResult`, unchanged; *Backup*: `ProjectHttpService.restoreProjectBackupZip`.
- *Comparator*: `HELP_TEXT_BY_COMPARATOR_NAME`.

---

## 4. Files moved, created, renamed

| Current | New | Content |
|---|---|---|
| `models/type-chip.model.ts` (interface + 5 helpers) | `models/type-chip.model.ts` | `TypeChip` only |
| — | `shared/utils/iri-names.ts` | `localNameOfIri`, `withoutTrailingSeparator` (was `normalizedNamespace`), `RICO_NORMALIZED_NAMESPACE` (was `RICO_NAMESPACE`) |
| — | `shared/utils/ontology-catalog.ts` | `ontologyNamespaceOfType`, `ricoFirstThenByOntologyName` (was `ricoFirstThenByName`) |
| `models/matching.model.ts` (interfaces + 6 helpers/constants) | `models/matching.model.ts` | interfaces and unions only, plus `MatchLinkQuery` (was `LinkQuery` in `matching-http.service.ts`) and `EntityNodeReference` (§5.3) |
| — | `shared/utils/curies.ts` | `STANDARD_NAMESPACE_BY_PREFIX` (was `IMPLICIT_PREFIXES`), `isAbsoluteIri`, `expandCurie`, `compactIri` |
| — | `shared/utils/matching-texts.ts` | `displayNameOfEntityNode` (was `nodeName`), `HELP_TEXT_BY_COMPARATOR_NAME` (was `COMPARATOR_HELP`), `LABEL_BY_STALE_REASON` (was `STALE_REASON_LABELS`) |
| `services/nl-query.service.ts` (8 interfaces + service) | `services/nl-query.service.ts` (service) + `models/question.model.ts` (the interfaces, §5.5) | |
| — | `models/sparql.model.ts` | `SparqlOperation`, `SparqlRunRequest` (§5.6) |
| `MatchingHttpService.errorMessage` (static) | `shared/utils/backend-error-message.ts` `backendErrorMessageOrHttpStatusOf(error)` | same body; next to `backendErrorMessageOf` |
| `models/project.model.ts` `ProjectDto` | `Project` | §5.1 |

Imports are updated in every file that uses a moved name (the compiler lists them). No component
file is renamed.

---

## 5. Name changes, file by file

`→ call sites` lists the files outside the renamed file that change. ⚠ marks a shorthand property
or a wire key that must **keep** its old spelling (§1.5).

### 5.1 `models/project.model.ts`

| Current | New | Note |
|---|---|---|
| `ProjectDto` | `Project` | → `projects-page.component.ts` (11 uses), `project-http.service.ts` |
| comment `/** ISO date or datetime. */` on `createdAt` | unchanged | dates written before the fix of backend bug 22 may be plain dates |

### 5.2 `models/entity.model.ts`, `models/entity-summary.model.ts`

| Current | New | Note |
|---|---|---|
| `EntityTypeDto` | `EntityType` | unused today (the editor reads `any`); renamed for the scheme |
| `EntityPropertyValueDto` | `EntityPropertyValue` | idem |
| `EntityPropertyDto` | `EntityProperty` | idem. ⚠ the editor's own enriched property objects (`entity-editor-naming.md` §6) are **not** this type: if §7 types them, they get a distinct name (`DisplayedEntityProperty`) |
| header comment "one entity as GET /entities/by-iri answers it (backend EntityDto)" | kept, and `Entity` declared (§7) | the comment names an interface that does not exist |
| `EntitySummary` | unchanged | `label` → §6 |

### 5.3 `models/data-source.model.ts`, `models/importer.model.ts`

| Current | New | Note |
|---|---|---|
| `DataSource.sourceType: 'INTERNAL' \| 'EXTERNAL'` | `dataSourceKind: DataSourceKind` | → `data-sources-page.component.ts` / `.html` (≈ 30 uses: `dataSource.sourceType`, `dataSourceInDetailPanel.sourceType`, the CSV/JSON exports). ⚠ the **keys of the exported JSON** (`type:`) and the CSV header (`'Type'`) stay: a user-visible file format |
| `DataSourceFormValue.sourceType` | `dataSourceKind` | → the form control `sourceType` of the Datasources page (`fb.group`, two `formControlName="sourceType"`, `dataSourceForm.get('sourceType')` ×5, three `reset({ sourceType: … })`) becomes `dataSourceKind` |
| `DataSource.graphIRI` | `graphIri` | → `data-sources-page` (6 uses). ⚠ the exported JSON key `graphIRI:` stays |
| `DataSource.lastSyncDate` | `lastSyncedAt` (still a `Date`) | → `data-sources-page.component.html` (4 uses) |
| `DataSource.createdDate` | `createdAt` (still a `Date`) | no reader (§8) |
| comment `// Used as the named graph identifier` on `shortName` | "Identifies the data source in the project; its graph is `graphIri`" | the graph IRI is no longer recomputed from it (`CLAUDE.md`) |
| `CreateExternalDataSourceRequest` (frontend) | `ExternalDataSourceToCreate` | → `data-sources-page.component.ts` (`externalData`, see §9: its local keeps its name) |
| `RDF_FILE_IMPORTER` | `RDF_FILE_IMPORTER_ID` | it holds the importer **id** `'rdf-file'` → `data-sources-page.component.ts` (9 uses), `data-source-http.service.ts` |
| `ImporterStatus` | `ImporterResolutionStatus` | the backend enum's name; glossary *importer resolution* |
| `Importer.origin: 'BUILT_IN' \| 'BUNDLED' \| 'USER'` | `origin: ImporterOrigin` | new alias, the backend enum |
| `ImporterCatalog.pluginDirectories: { … }` | `pluginDirectories: PluginDirectories` | new interface, the backend `PluginDirectoriesDto` |
| `ImporterOption`, `InputKind`, `PluginProblem`, `LastImport`, `ImportResult`, `ImporterSettings` | unchanged | already follow the scheme |

### 5.4 `models/matching.model.ts`

| Current | New | Note |
|---|---|---|
| `InferenceStep.kind: 'LINK' \| 'IDENTICAL'` | `kind: InferenceStepKind` | new alias (backend `MatchLinkDto.InferenceStepKind`) |
| `Conflict.kind: 'SAME_SOURCE_IN_CLUSTER' \| …` | `kind: ConflictKind` | new alias |
| `PairComparison.outcome: 'PROPOSABLE' \| … \| null` | `outcome: PairComparisonOutcome \| null` | new alias |
| `SourceCoverage.coverageByConceptName: Partial<Record<string, { … }>>` | `Partial<Record<string, ConceptCoverage>>` | new interface (`ConceptCoverageDto`) |
| `MatchingPreview.proposalDiff: { … }` / `decisionAgreement: { … }` | `ProposalDiff` / `DecisionAgreement` | new interfaces (backend names) |
| `MatchingConfigurationEnvelope['origin']` read by `matching-settings-page` | `ConfigurationOrigin` | same type, named |
| `{ dataSourceShortName: string; iri: string }` (4 inline copies in `matching-http` and `matching-actions`) | `EntityNodeReference` | new interface: an *entity node* without its recorded name and types |
| `LinkQuery` (from `matching-http.service.ts`) | `MatchLinkQuery` | → `matching-review-panel.component.ts` if it names the type (it builds the object) |
| `nodeName`, `IMPLICIT_PREFIXES`, `isAbsoluteIri`, `expandCurie`, `compactIri`, `COMPARATOR_HELP`, `STALE_REASON_LABELS` | moved (§4), renamed (§5.8) | |
| `MatchingConfiguration.prefixes`, `TypeGroup.equivalentTypes`, `MatchingConcept.predicates`… | unchanged | keys of the matching configuration file (§9) |

### 5.5 `models/question.model.ts` (new, the interfaces of `nl-query.service.ts`)

| Current | New | Note |
|---|---|---|
| `QuestionClarification.kind: 'ENTITY' \| 'ENCODING'` | `kind: ClarificationKind` | new alias (backend `ClarificationKind`) |
| `QuestionProposal.proposalKind: 'SELECT' \| 'UPDATE' \| 'CLARIFY' \| 'UNSUPPORTED'` | `proposalKind: ProposalKind` | new alias |
| `QuestionProposal.clarificationKind: 'ENTITY' \| 'ENCODING' \| null` | `ClarificationKind \| null` | |
| `AgentStatus.apiKeySource: 'ENVIRONMENT' \| 'SETTINGS' \| null` | `ApiKeySource \| null` | new alias |
| `QuestionHistoryEntry.sparqlOperation: 'SELECT' \| 'UPDATE'` | `SparqlOperation` | from `models/sparql.model.ts` |
| `SparqlHandOff.operationKind: 'SELECT' \| 'UPDATE'` | type `SparqlOperation`; **field name kept** | the SPARQL editor's own `operationKind` field reads it (named by `components-naming.md`) |
| `QuestionClarification`, `QuestionContext`, `CandidateEntity`, `EncodingOption`, `QuestionProposal`, `AgentStatus`, `QuestionHistoryEntry`, `SparqlHandOff` | unchanged names, moved | → imports in `nl-query-dialog`, `nav-bar`, `sparql-editor`, `sparql-http.service.ts` |
| `QuestionContext.model`, `QuestionProposal.model` | unchanged | wire and stored names (`QuestionContextDto`, question history) |

### 5.6 `services/*` — fields shared by all

| Current | New | Services |
|---|---|---|
| `private http: HttpClient` | `private httpClient: HttpClient` | all 9 HTTP services |
| `private dialog: MatDialog` | `matDialog` | `EntityEditorDialogService` |

### 5.7 Each service

**`DataSourceHttpService`**

| Current | New | Note / call sites |
|---|---|---|
| private `reloadDataSources()` | `reloadDataSourcesInBackground()` | **rename first**: the public method takes its name next |
| `getAllDataSources()` | `reloadDataSources()` | `GET` + publishes to `dataSources$` → `data-sources-page.component.ts:384` |
| `getInternalDataSourceShortName()` | `findInternalDataSourceShortName()` | may answer `null` → `entity-editor-dialog.component.ts:791` |
| `createInternalSource(dataSourceFormValue)` | `createInternalDataSource(dataSourceFormValue)` | → `data-sources-page.component.ts:508` |
| `createExternalSource(request)` | `createExternalDataSourceAndImport(externalDataSourceToCreate)` | → `:540` |
| `updateDataSource(shortName, dataSourceChanges, importerSettings)` | `updateDataSource(dataSourceShortName, …)` | parameter only |
| `deleteDataSource(shortName)` | `deleteDataSource(dataSourceShortName)` | parameter only |
| `syncExternalSource(shortName, uploadedRdfFile, sourceLocation, importerSettings)` | `syncExternalDataSource(dataSourceShortName, …)` | → `:647` |
| `tap(created => …)`, `tap(updated => …)` | `tap(() => …)` | unused parameters |
| `syncFields` | `syncRequestFieldValueByName` | ⚠ the keys `sourceLocation`, `importerId`, `importerOptions`, `importBaseIri` stay |
| `body` / `params` / `formData` | `syncRequestBody` / `syncQueryParameters` / `syncFormData` | |
| `rawKind` / `sourceType` (in `toDataSource`) | `dataSourceKind` (one local) | |
| `dataSourcesSubject`, `dataSources$`, `toDataSources`, `toDataSource`, `importerLabelOf`, `toErrorWithBackendMessage`, `errorWithStatus` | unchanged | |

**`EntityHttpService`**

| Current | New | Call sites |
|---|---|---|
| `createEntityInInternalSource(newEntityPayload)` | `createEntityInInternalDataSource(createEntityRequest)` | `type-selector-dialog.component.ts:178` |
| `deleteEntityFromInternalSource(entityIri)` | `deleteEntityFromInternalDataSource(entityIri)` | `entity-editor-dialog.component.ts:870` |
| `replaceInternalPartOfEntity(entityIri, entityPayload)` | parameter `replaceInternalPartOfEntityRequest` | |
| `params` | `entityQueryParameters` | |

**`ImporterHttpService`**: `loadImporters()` → `getImporterCatalog()` (→ `data-sources-page.component.ts:119`;
the component's own private `loadImporters()` keeps its name, it loads *and* stores). `rescanPluginDirectories()` unchanged.

**`OntologyHttpService`**: unchanged (`getOntologyCatalog()`); return type §7.

**`SparqlHttpService`**

| Current | New | Note |
|---|---|---|
| `{ sparql: …, questionContext }` bodies | typed `SparqlRunRequest` | ⚠ keys unchanged |
| `sparqlUpdateApplied$` declared after the methods | moved to the top | |

**`ProjectHttpService`**

| Current | New | Call sites |
|---|---|---|
| `openProject(request)` / `createProject(request)` | parameters `openProjectRequest` / `createProjectRequest` | |
| `updateProjectNameAndDescription(currentProjectName, nameAndDescription)` | parameter `updateProjectRequest` | |
| `importProjectBackupZip(backupZipFile)` | `restoreProjectBackupZip(backupZipFile)` | `projects-page.component.ts:126` |
| `importRdfFileIntoInternalSource(rdfFile)` | `importRdfFileIntoInternalDataSource(rdfFile)` | `projects-page.component.ts:104` |
| `project` (in `reloadActiveProject`'s `tap`) | `currentProject` | |
| `updatedProject` / `restoredProject` | unchanged | |

**`EntityEditorDialogService`**

| Current | New | Call sites |
|---|---|---|
| `open(ontologyCatalog, entityIri)` | `openEntityEditor(ontologyCatalog, initialEntityIri)` | `entities-page.component.ts:66` |
| `openLoadingOntologyCatalog(entityIri)` | `loadOntologyCatalogThenOpenEntityEditor(initialEntityIri)` | `sparql-editor:195`, `matching-review-panel:372`, `matching-comparison-dialog:218`, `nl-query-dialog:284` |
| `dialogData` | `entityEditorDialogData` | |

**`MatchingHttpService`**

| Current | New | Note / call sites |
|---|---|---|
| `overview()` | `getMatchingOverview()` | `data-matching-page:102`, `matching-settings-page:190` |
| `run(dataSourceShortNameA, dataSourceShortNameB)` | `runMatchingOfSourcePair(…)` | ⚠ body `{ dataSourceShortNameA, dataSourceShortNameB }` keeps its keys → `matching-review-panel:309` |
| `runAll()` | `runMatchingOfAllSourcePairs()` | `data-matching-page:136` |
| `getLinks(linkQuery: LinkQuery)` | `getLinks(matchLinkQuery: MatchLinkQuery)` | `params` → `linkQueryParameters` |
| `applyLinkAction(linkId, action, dryRun, note)` | `applyLinkAction(linkId, linkAction, isDryRun, note)` | ⚠ body `{ action: linkAction, note: … }`, query `{ dryRun: String(isDryRun) }` |
| `applyLinkActionToLinks(linkIds, action, dryRun)` | `(linkIds, linkAction, isDryRun)` | ⚠ `{ linkIds, action: linkAction }`, `dryRun` |
| `updateNote(linkId, note)` | `updateLinkNote(linkId, note)` | `matching-review-panel:339` |
| `createManualLink(entityA, entityB, dryRun, note)` | `(entityA: EntityNodeReference, entityB: EntityNodeReference, isDryRun, note)` | ⚠ `entityA`, `entityB` keys |
| `removeOrphaned(sourcePairKey, dataSourceShortName, dryRun)` | `deleteOrphanedLinks(sourcePairKey, dataSourceShortName, isDryRun)` | ⚠ query keys `sourcePairKey`, `dataSourceShortName`, `dryRun` |
| `comparePair(…)`, `searchMatchableEntities(…)`, `getClusters(…)` | unchanged | ⚠ `comparePair` passes its parameters as shorthand query keys: do not rename them |
| static `errorMessage(err)` | moved: `backendErrorMessageOrHttpStatusOf(error)` (§4) | 15 call sites in 7 matching components and `matching-actions.service.ts` |

**`MatchingSettingsHttpService`**

| Current | New | Note |
|---|---|---|
| `getTypeGroupCoverage(typeGroup, prefixes, includeSubclasses)` | `(typeGroup, namespaceByPrefix, includeSubclasses)` | ⚠ body `{ typeGroup, prefixes: namespaceByPrefix, includeSubclasses }` |
| `previewConfiguration(configuration, dataSourceShortNameA, dataSourceShortNameB)` | unchanged | ⚠ shorthand body |
| `parseConfigurationFile(file)` / `form` | `(configurationFile)` / `configurationFormData` | |
| `getDefaultConfiguration()` | unchanged; deletion in §8 | no caller |

**`MatchingActionsService`**

| Current | New | Note / call sites |
|---|---|---|
| `applyAction(link, action, note)` | `applyLinkAction(link, linkAction, note)` | `matching-review-panel:327`, `matching-comparison-dialog:204` |
| `applyActionToLinks(linkIds, action)` | `applyLinkActionToLinks(linkIds, linkAction)` | |
| `removeOrphaned(sourcePairKey, dataSourceShortName)` | `removeOrphanedLinks(…)` | `matching-review-panel:335` |
| `verb` (computed twice) | `actionVerbOf(linkAction)` private method, local `actionVerb` | the same ternary, extracted |
| `dryRunThenConfirmThenApply(dryRunRequest, applyRequest, title, confirmLabel, undoRequest, alwaysConfirm)` | `title` → `confirmationTitle`, `alwaysConfirm` → `isConfirmationAlwaysAsked` | |
| `dry` | `dryRunResult` | |
| `sideEffects` (a number used as a truth value) | `hasSideEffects` (`!!(…)`) | used only in `!…` tests: same behaviour |
| `ok` | `isConfirmed` | |
| `result` (in `map`) | `appliedLinkChangeResult` | |
| `err` | `httpError` | |
| `parts` / `message` | `summaryParts` / `summaryMessage` | |

**`NlQueryService`**: interfaces moved (§5.5). The body of `translateQuestion` and `saveApiKey` stays shorthand (⚠).
Nothing else is renamed (§9).

### 5.8 `shared/` and the helpers moved out of `models/`

| Current | New | Note / call sites |
|---|---|---|
| `nodeName(n)` | `displayNameOfEntityNode(entityNode)` | the 5 components' `nodeName = nodeName` → `readonly displayNameOfEntityNode = displayNameOfEntityNode`, and their templates (`matching-clusters-dialog`, `matching-review-panel`, `manual-match-dialog`, `matching-comparison-dialog`, `link-change-confirm-dialog`) |
| `COMPARATOR_HELP` | `HELP_TEXT_BY_COMPARATOR_NAME` | `type-group-editor:287` |
| `STALE_REASON_LABELS` | `LABEL_BY_STALE_REASON` | `source-pair-list:51`, `matching-review-panel:254` |
| `IMPLICIT_PREFIXES` | `STANDARD_NAMESPACE_BY_PREFIX` | internal to `curies.ts` |
| `isAbsoluteIri(s)` | `isAbsoluteIri(iriOrCurie)` | |
| `expandCurie(s, prefixes)` (locals `v`, `i`, `ns`) | `expandCurie(iriOrCurie, namespaceByPrefix)` (`trimmedIriOrCurie`, `colonIndex`, `namespace`) | `iri-chip-input:77` |
| `compactIri(iri, prefixes)` (locals `best`, `p`, `ns`, `local`) | `compactIri(iri, namespaceByPrefix)` (`longestMatchingPrefixAndNamespace`, `prefix`, `namespace`, `localName`) | `iri-chip-input`, `matching-settings-page`, `type-group-editor` |
| `normalizedNamespace(namespace)` | `withoutTrailingSeparator(namespace)` | `entities-page:88` |
| `RICO_NAMESPACE` | `RICO_NORMALIZED_NAMESPACE` | `entities-page:88`, `ricoFirstThenByOntologyName` |
| `ricoFirstThenByName(firstOntology, secondOntology)` | `ricoFirstThenByOntologyName(firstOntologyCatalogEntry, secondOntologyCatalogEntry)` | `entities-page` (field + template), `type-selector-dialog` (field + template) |
| `localNameOfIri`, `ontologyNamespaceOfType` | unchanged names, moved | `entity-list`, `entities-page`, `type-selector-dialog`, `entity-editor-dialog` (imports only) |
| `backendErrorMessageOf(httpError, fallbackMessage)` | unchanged | |
| `ConfirmDialogData.details` element type (inline) | `ConfirmDialogDetail` | |
| `ConfirmDialogDetail.mono` | `isMonospace` | `entity-editor-dialog:860`, `data-sources-page:587, :750` |
| `ConfirmDialogData.warn` | `isDestructive` | `entity-editor-dialog:308, :863`, `projects-page:315`, `data-sources-page:590` |
| `ConfirmDialogComponent.ref` / `data` | `dialogRef` / `confirmDialogData` | template too |
| template `let d of data.details` | `let confirmedDetail of confirmDialogData.details` | |
| `SourceBadgeComponent.name` (`@Input`) | `dataSourceShortName` | `[name]=` → `[dataSourceShortName]=` in `entity-editor-dialog.html` (×4) and `type-selector-dialog.html` (×1) |
| `SourceBadgeComponent.tooltip` | `tooltipText` | |
| `Stack.items` | `itemsFromBottomToTop` | |
| `Stack<any>` in the editor | unchanged | §7 |

### 5.9 Electron bridge (`types/electron.d.ts`, `electron/electron-preload.js`, `electron/main.js`)

Both sides change in one commit. The IPC channel names are renamed with their method.

| Current | New | Call sites |
|---|---|---|
| `selectFile()` / channel `select-file` | `chooseFilePath()` / `choose-file-path` | `file-viewer.component.ts:31, :67`, `data-sources-page.component.ts:282` |
| `selectDirectory()` / `select-directory` | `chooseDirectoryPath()` / `choose-directory-path` | `data-sources-page.component.ts:282` (local `api` → `electronBridge`, `path` → `chosenPath`) |
| `openDirectory(dirPath)` / `open-directory` | `showDirectoryInFileManager(directoryPath)` / `show-directory-in-file-manager` | `data-sources-page.component.ts:237` (local `open` → `showDirectoryInFileManager`) |
| `saveFile(data, suggestedName, fileType)` | `saveFile(fileBytes, suggestedFileName, savedFileType)` | `projects-page.component.ts:146` |
| `SaveFileResult` `{ success, canceled, filePath, error }` | `SaveFileResult` `{ wasSaved, wasCancelled, filePath, errorMessage }` | `main.js` (3 `return`s), `projects-page.component.ts` (`saveBlobWithElectronDialog`) |
| `getPathForFile(file)` | unchanged | the name of Electron's own `webUtils.getPathForFile` |
| `Window.electronAPI` | unchanged | the bridge's public name; `canUseElectronDialogs` in the Datasources page keeps its name |

### 5.10 Application shell

| Current | New | Note |
|---|---|---|
| `main.ts` `.catch((err) => …)` | `bootstrapError` | |
| `app.routes.ts` `routes` | `appRoutes` | → `app.config.ts` |
| `app.config.server.ts` `config`, `serverConfig` | `serverAppConfig`, `serverOnlyProviders` | only if §8 does not delete the SSR files |
| `styles.css` comment "You can add global styles to this file…" | "Global styles: …" | Angular CLI boilerplate |

---

## 6. Optional contract phase (both tiers in one commit)

These names break the *HTTP contract* rules, but fixing them changes backend DTOs, so they wait
for a decision. Each one changes the backend DTO, the frontend model and its readers together.
The stored ones get a `@JsonAlias` for the old name and a case in `StoredShapesCompatibilityTest`.

| DTO (backend) / model (frontend) | Field | New | Rule | Stored? | Frontend readers |
|---|---|---|---|---|---|
| `EntitySummaryDto` / `EntitySummary` | `label` | `displayName` | an entity's *display name* is `displayName`; `label` is for `rdfs:label` | no | `entity-list` (column, sort key `EntitySortColumn 'label'`), `entities-page` |
| `EntityNodeDto` / `EntityNode` | `label` | `displayName` | idem | **yes** (`data_matching.json`, every link) | `displayNameOfEntityNode`, matching components |
| `CandidateEntityDto` / `CandidateEntity` | `label`, `labelMatchScore` | `displayName`, `nameMatchScore` | idem | no | `nl-query-dialog` |
| `SameAsDto`, `MentionedEntityDto` | `label` | `displayName` | idem | no | `entity-editor-dialog` (same-as), `nl-query-dialog` (lookups) |
| `DataSourceDto` | `kind` | `dataSourceKind` | glossary: internal / external is `dataSourceKind` | no | `DataSourceHttpService.toDataSource` only |
| `DataSourceSummaryDto` / `DataSourceSummary` | `kind` | `dataSourceKind` | idem | no | none (no reader: could be removed instead) |
| `PredicateCandidateDto` / `PredicateCandidate` | `kind` (a `String`: the most frequent kind of value, or `"unknown"`) | `mostFrequentValueKind` | says what it holds | no | `type-group-editor:167` |

Not in this phase: the matching configuration keys, `QuestionContextDto.model`, `CardinalityDto.min/max`
(the reasons of `backend-naming.md` §5.2 and §7).

---

## 7. Optional typing step (behaviour-neutral, separate commit)

Typing is not renaming, but it is how the compiler proves that the renamings above conflated
nothing. Each item replaces an `any` with an interface describing the existing payload:

- `models/ontology-catalog.model.ts`: `OntologyCatalog = Record<string, OntologyCatalogEntry>`,
  `OntologyCatalogEntry`, `PropertyDefinition` (the backend `OntologyPropertyDto`, glossary *Property
  definition*), `RangeType`, `Cardinality`, `OntologyType`, plus the unions `PropertyKind` and `DatatypeCategory`.
  `OntologyHttpService.getOntologyCatalog(): Observable<OntologyCatalog>`,
  `EntityEditorDialogService.openEntityEditor(ontologyCatalog: OntologyCatalog, …)`,
  `ontologyNamespaceOfType(typeIri, ontologyCatalog: OntologyCatalog | null | undefined)`,
  `ricoFirstThenByOntologyName(…: KeyValue<string, OntologyCatalogEntry>)`.
  The components keep their `any` fields: a typed value goes into an `any` field without change.
- `models/entity.model.ts`: `Entity` (`EntityDto`), `SameAs`, `CreateEntityRequest`,
  `ReplaceInternalPartOfEntityRequest`; `EntityHttpService.getEntity(): Observable<Entity>`, and the
  two write methods take the request types.
- `DataSourceHttpService`: `DataSourceDto` declared in `data-source.model.ts` (the backend fields) and
  used by `toDataSource(dataSourceDto: DataSourceDto)` instead of `any`; `CreateInternalDataSourceRequest`,
  `CreateExternalDataSourceRequest`, `UpdateDataSourceRequest` for the three bodies the service builds.
  With these types the compiler checks the keys flagged ⚠ in §5.7.
- `SparqlHttpService.runSparqlSelect(): Observable<SparqlSelectResultRow[]>`
  (`Record<string, string>`, check the backend's answer first).
- `Stack<any>` in the editor stays `any` until the editor's displayed entity is typed
  (`entity-editor-naming.md` §8).

---

## 8. Dead code to delete (optional, separate commit, behaviour-neutral)

| What | Why it is dead |
|---|---|
| `src/server.ts`, `src/main.server.ts`, `src/app/app.config.server.ts`, `src/app/app.routes.server.ts`, the two `files` entries of `tsconfig.app.json`, the `serve:ssr:Frontend` script, the `express`, `@angular/ssr`, `@angular/platform-server` and `@types/express` dependencies | `angular.json` has no `server` / `ssr` / `prerender` option: nothing builds or runs them. Electron loads the browser build. To check first: `ng build` still succeeds, and `provideClientHydration(withEventReplay())` (which only acts on a server-rendered page) can then go too; it logs a warning when no server-rendered page is found |
| `AppComponent.title = 'Frontend'` | read by nothing (the template does not use it) |
| `Stack.peek()`, `size()`, `clear()`, `toString()` | no caller (the editor uses `push`, `pop`, `isEmpty`) |
| `DataSource.createdAt` (was `createdDate`) | set by `toDataSource`, read by nothing |
| `MatchingSettingsHttpService.getDefaultConfiguration()` | no caller (already noted by `components-naming.md` §4.6) |
| `electronAPI.getVersion`, `send`, `receive` in `electron-preload.js` | not declared in `electron.d.ts`, no caller; `main.js` listens to none of the channels `app-ready`, `open-file`, `backend-status` |
| the comment `// ✅ NEW FEATURE` in the preload, `// src/app/…` first-line comments of four model/service files | noise |

---

## 9. Not renamed, and why

| What | Why |
|---|---|
| `NlQueryService`, `/nl-query`, `nl-query-dialog`, `NlQueryController` | kept together by `components-naming.md` §4.1 and `backend-naming.md` §7; renaming only the service would split one feature across two names |
| The members of components chosen by the previous plans (`operationKind` of the SPARQL editor, `externalData`, `canUseElectronDialogs`, `loadImporters()` of the Datasources page, `typeChips`, `ontologyNamespace` of `TypeChip`…) | decided recently; only the call sites of the names renamed here change |
| `getProjectsWithDetails`, `reloadActiveProject`, `exportInternalDataSourceAsTurtle`, `exportProjectBackupZip`, `getEntitySummariesOfTypes`, `getUntypedEntitySummaries`, `replaceInternalPartOfEntity`, `translateQuestion`, `sparqlHandOffToSparqlPage$`… | already follow the scheme |
| The keys of the files the user exports (Datasources JSON `type`, `graphIRI`, `url`, CSV headers) | a user-visible file format (`components-naming.md`, deviations) |
| The keys of the matching configuration file (`prefixes`, `equivalentTypes`, `predicates`, `requiredConcepts`…) | exchanged by users (`backend-naming.md` §7) |
| `localStorage` keys (`fieldarchive.nlQuery.lastUsedAgentId`) | stored in users' browsers; renamed once already |
| Selectors `app-source-badge`, `app-confirm-dialog`, `app-root` | follow the Angular `app-` prefix of `angular.json` |
| `QuestionTextNormalizer` (in `components/nav-bar/`) | named well; it is used by the nav bar only. It could move to `shared/utils/` if a second user appears |
| `ImporterOption`, `optionDefinitions` | the backend names; an *option definition* vs an *option value* is already clear from `importerOptions: Record<string, string>` |

---

## 10. Order of work and verification

One branch (`frontend-naming`), one commit per step, `ng build` after each:

1. **Moves without renaming** (§4): create `shared/utils/iri-names.ts`, `ontology-catalog.ts`, `curies.ts`,
   `matching-texts.ts`, `models/question.model.ts`, `models/sparql.model.ts`; move the code as is; fix
   imports. `ng build` proves nothing was lost.
2. **Models** (§5.1–§5.5): type aliases first (they only narrow types: the compiler finds every wrong
   comparison), then the field renames (`sourceType`, `graphIRI`, `lastSyncDate`, `createdDate`) with
   the template call sites. `strictTemplates` is on (`tsconfig.json`), so `ng build` also finds the
   template call sites. The ⚠ keys in object literals are **not** checked by the compiler until §7 types them.
3. **Services** (§5.6–§5.7): in the order *private twin first* (`reloadDataSources` →
   `reloadDataSourcesInBackground`, then `getAllDataSources` → `reloadDataSources`), then every
   other method. For each ⚠, compare the request in the browser's network panel before/after (or
   `curl` the same body).
4. **Shared and helpers** (§5.8), **Electron bridge** (§5.9), **shell** (§5.10).
5. **Docs**: `CLAUDE.md` (*Frontend component relations*: `shared/utils`, the service method names
   quoted there (`openLoadingOntologyCatalog`, `getOntologyCatalog`), `models/type-chip.model.ts`
   helpers, *Conventions → Frontend*: models are interfaces only, helpers in `shared/utils`, pointer to
   the *Frontend* naming table of `GLOSSARY.md`); `GLOSSARY.md` §3. `README.md` if it quotes a renamed name.
6. Optional: §8 (dead code), §7 (typing), §6 (contract, with the backend and `StoredShapesCompatibilityTest`).

Verification for each step: `ng build` (no error, no new warning), `ng test`, and a grep that no old
name survives:
`grep -rnE '\b(sourceType|graphIRI|lastSyncDate|createdDate|nodeName|IMPLICIT_PREFIXES|COMPARATOR_HELP|STALE_REASON_LABELS|normalizedNamespace|RICO_NAMESPACE|getAllDataSources|createInternalSource|createExternalSource|syncExternalSource|loadImporters|importProjectBackupZip|InternalSource\b|openLoadingOntologyCatalog|removeOrphaned|updateNote|errorMessage\(|openDirectory|selectFile|selectDirectory)\b' Frontend/src electron`
(each hit must be a component member kept on purpose, §9).
Then in Electron (`ng serve` + `npx electron .`, backend on a **free port other than the installed
app's**) walk through: Projects (create, open, rename, export Turtle, export backup with its `.zip`
name, restore it, delete with the red confirmation), Datasources (create internal, create external from
a file and with a plugin folder, sync, "Open the plugin directory", CSV and JSON export, check the keys
are unchanged), Entities (open, navigate back, create, delete), SPARQL page (select, update, open an
entity), question dialog (hand-off to the SPARQL page, an update opening its entity), Data matching
(overview, run one pair and all, accept/reject/undo from the snackbar, manual link, note,
remove orphaned, clusters), Matching settings (coverage, preview, import/export, leave with unsaved
changes).

---

## 11. Bugs and oddities, and how to fix them

Found during the audit and not fixed by the renaming (it changes no behaviour). Rechecked on
2026-12-13, after the whole plan (§4–§8) was applied: each item says whether it is **open** or
**gone**, and gives the fix. Items 16–18 were found during this recheck. A fix that changes what the
user sees is marked *(visible)*; the others are behaviour-neutral in normal use. The suggested
commits are at the end (§11.5).

**Status (2026-12-13): applied** on branch `frontend-fixes` (one commit per visible fix). Deviations:
- item 16: RDF4J's `RDFParseException` message already ends with `[line N, column M]` (checked with
  RDF4J 5.2.2), so the dead branch was deleted; nothing visible changed;
- items 4 and 5: the `catchError` is on the HTTP call itself, before the reload of the active
  project, so that a failed reload does not give a second snackbar;
- item 7: the "rules skipped due to selector errors" warning went from 132 to 66; the styles bundle
  from 104.89 kB to 59.39 kB;
- item 9: the fallback ends with `(HTTP <status>)`; `toErrorWithBackendMessage` keeps its `status`;
- item 14: the bridge type is `ChosenFileType`; `saveDialogFiltersOf` became `fileDialogFiltersOf`,
  shared by both dialogs.

### 11.1 Correctness

1. **Open. `DataSourceHttpService.toDataSource` invents values.** §7 typed the DTO, but the fallbacks
   are still there. For a `null` DTO it returns a fake *internal* source with an empty short name
   (and logs an error). A missing `dataSourceKind` becomes `'INTERNAL'`, a missing `graphIri` is
   recomputed as `urn:datasource:<shortName>` (which `CLAUDE.md` forbids: a renamed project keeps
   its internal graph), `isEditable !== false` turns a missing value into `true`. The backend
   always sends `isEditable` (a `boolean`), but it sends `dataSourceKind: null` when the stored
   `app:sourceType` is unknown (`DataSourceKind.fromStoredValue`) and `graphIri: null` when
   `app:graph` is missing: the fallbacks turn a damaged descriptor into a fake internal source.
   *Fix*:
   - delete the `null` DTO branch (the backend never sends a `null` element in the list, and
     `PUT` / `POST /internal` answer the DTO or an error);
   - copy `dataSourceKind`, `graphIri` and `isEditable` as sent; type `dataSourceKind` and
     `graphIri` as `… | null` in `DataSourceDto` and `DataSource`, and let the compiler show
     the readers. Every reader compares `dataSourceKind === 'INTERNAL'`, so a source of unknown
     kind is never taken as the internal one (the safe side);
   - keep `displayName ?? shortName` (a display fallback for a source without `rdfs:label`) and
     `importerOptions ?? {}`; write `??`, not `||`;
   - in the backend, `readDataSourceDto` logs a warning when a descriptor has no kind or no graph.
2. **Open. `.toString().toUpperCase()`** on the data source kind in `toDataSource`. The backend has
   sent `INTERNAL` / `EXTERNAL` (an enum) for a long time; the upper-casing is a leftover from
   the time it sent `"internal"`. *Fix*: removed together with item 1.
3. **Open, and wider than first written. An IRI is placed in a namespace by bare prefix.**
   `ontologyNamespaceOfType` (`shared/utils/ontology-catalog.ts`) does
   `typeIri.startsWith(ontologyNamespace)` and returns the **first** catalog key that matches. The
   keys are the namespace keys of `configuration.json`, some written without their trailing
   separator (RiC-O is `https://www.ica.org/standards/RiC/ontology`). So an IRI of another
   namespace starting with the same characters would match (`…/ontology` vs
   `…/ontologyExtension#X`). The entity editor does the same 6 times
   (`entity-editor-dialog.component.ts` lines 446, 457, 635, 690, 698, 978: types, predicates,
   `RICO_NAME_PROPERTY_IRI`). Harmless with today's seven ontologies.
   *Fix*:
   - add `namespaceWithSeparatorOf(iri)` to `shared/utils/iri-names.ts`, as the backend's
     `IriNames`;
   - add `isIriInNamespace(iri, namespaceKey)`:
     `withoutTrailingSeparator(namespaceWithSeparatorOf(iri)) === withoutTrailingSeparator(namespaceKey)`;
   - use it in `ontologyNamespaceOfType` and at the 6 editor sites.

   This is a strict comparison. Check that no configured ontology has terms in a sub-path of its
   namespace (none of the seven does).
4. **Open. A failed project deletion hides the backend's reason** *(visible)*.
   `ProjectHttpService.deleteProject` has no `catchError`, unlike every other project call (they go
   through `showErrorAndRethrow`). The Projects page shows a fixed
   `Failed to delete project : "<name>".` instead of the Problem Details `detail` (e.g. the 409
   when the project cannot be deleted).
   *Fix*:
   - add `catchError(httpError => this.showErrorAndRethrow(httpError, 'Error while deleting the project'))`
     to `deleteProject`;
   - in `projects-page`, drop the page's own error snackbar and keep only the state reset, as the
     open and create handlers do. There must be one snackbar, not two.
5. **Open. `updateProjectNameAndDescription` logs and rethrows without a snackbar** *(visible)*.
   Its `catchError` only logs `"Update project failed:"`, and the Projects page logs the same text
   again. The page then shows a fixed `Failed to update project : "<edited name>".`, so the user
   never sees the reason (a name that already exists, an invalid name). *Fix*: as item 4. The
   service's `catchError` becomes `showErrorAndRethrow(httpError, 'Error while updating the project')`,
   and the page drops its `console.error` and its snackbar.
6. **Open. `reloadActiveProject()` answers a `Project` with `name: null`** when no project is open
   (`GET /projects/current` answers an empty `ProjectDto`). It publishes `null` to
   `activeProject$` but returns the empty project, so a caller reading `.name` must test it.
   *Fix*: type it `Observable<Project | null>` and `map` the empty project to `null` before the `tap`.
   `openProject` and `createProject` then answer `Project | null`. No caller reads these results
   today (the page and the nav bar only subscribe for the side effect), so the change is
   compile-checked and neutral. Making the backend answer `204` when no project is open would be the
   contract-level fix; it is not needed.
16. **New. The line and column of a failed Turtle import are never shown** *(visible)*.
    `projects-page` (`onRdfFileChosen` error handler, line 111) reads `err.error.lineNumber`,
    `columnNumber` and `message`. `ApiExceptionHandler.toImportProblem` sends the Problem Details
    extensions `line` and `column`, and the text in `detail`. So the test is always false, and the
    page shows `detail` alone. *Fix*:
    - read `err.error?.line` / `err.error?.column`, and show
      `Line <line>, column <column>: <detail>` when `line` is present, else `detail`;
    - first check that the parser's message in `detail` does not already contain the position
      (RDF4J often appends `[line N]`). If it does, delete the dead branch instead.

### 11.2 Consistency

7. **Open. Tailwind is imported twice**: `src/tailwind.css` (`@import "tailwindcss";`, its only line)
   and the first import of `src/styles.css`, both listed in `angular.json` → `build` → `styles`
   (the `test` target lists only `styles.css`). The generated CSS (preflight and utilities) is in the
   bundle twice, which may account for part of the size the budget warning reports.
   *Fix*:
   - remove `"src/tailwind.css"` from the `build` styles and delete the file. `styles.css` then
     comes right after the Material theme, as in the test target;
   - compare `ng build`'s style bundle size before and after;
   - check in the browser that Material components still look the same (Tailwind's preflight
     loaded after the Material theme, as now).
8. **Open. Two private copies of `localNameOfIri`** besides the shared one (`shared/utils/iri-names.ts`):
   - a method in `entity-editor-dialog` (line 405, throws on `null`);
   - one in `property-selector-dialog` (line 72, `split().pop()`, typed `string | any`).

   For non-null IRIs, both give the same result as the shared function. *Fix*: import the shared
   function and delete both methods. In the editor it is called as `this.localNameOfIri(…)` (5
   sites); expose it with `readonly localNameOfIri = localNameOfIri` only if a template uses it
   (none does today). Neutral: the callers never pass `null`.
9. **Open (reduced). Several ways to turn an HTTP error into a message** *(visible)*. Since §5, two
   of them are shared helpers in `shared/utils/backend-error-message.ts`:
   - `backendErrorMessageOf(error, fallback)`: detail → `error` → `message` → the HTTP client's
     message → fallback. Used by `ProjectHttpService`, `nl-query-dialog`, `sparql-editor`;
   - `backendErrorMessageOrHttpStatusOf(error)`: detail → text body → "The backend is not
     reachable." (status 0) → `status statusText`. Used by the matching pages and
     `MatchingActionsService`.

   Three more are still private:
   - `DataSourceHttpService.toErrorWithBackendMessage` (detail, else `Error <status>: <message>`);
   - `ProjectHttpService.showErrorAndRethrow` ("Cannot reach the server." for status 0, else
     `backendErrorMessageOf`);
   - the ad hoc `err.error?.detail ?? 'Import failed.'` in `projects-page` (restore a backup,
     import Turtle).

   The same failure gives different texts on different pages; for example "Http failure response
   for …" (Angular's text) on the SPARQL page when the backend is down.
   *Fix*: one function, `backendErrorMessageOf(error, fallbackMessage)`:
   - Problem Details `detail`;
   - else a non-empty text body;
   - else "The backend is not reachable." for status 0;
   - else the fallback followed by `(HTTP <status>)`.

   Then:
   - delete `backendErrorMessageOrHttpStatusOf`, whose callers pass a fallback ("The action
     failed.", …);
   - `showErrorAndRethrow` and `toErrorWithBackendMessage` call the function and keep only their
     own side effect (the snackbar, the rethrown `Error`);
   - `projects-page` calls it in the two import handlers.

   `toErrorWithBackendMessage`'s callers branch on the `detail` text ("no path recorded"), so keep
   the `detail` as the message there.
10. **Open (half). `SparqlHttpService.runSparqlSelect` logs every query** (`console.log("QUERY : ", …)`).
    The `any[]` result is gone (§7: `SparqlSelectResultRow[]`). *Fix*: delete the log line.
    `runSparqlUpdate` logs nothing, and the query is already in the network tab.
11. **Gone.** The frontend constant is now `STANDARD_NAMESPACE_BY_PREFIX` (`shared/utils/curies.ts`),
    named like the backend's `RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX`, and its comment says to
    keep both in step. A test comparing them would need the backend; not worth it for 8 prefixes.
12. **Gone.** §6 renamed the wire field to `displayName`, and the entity list's sort column is
    `'displayName'`.
17. **New. `DataSourceDto.createdAt` is read by no client.** §8 removed `DataSource.createdAt`;
    §7 then declared the backend shape, field included, in the frontend `DataSourceDto`. The backend
    still reads `dcterms:created` of each descriptor for it. *Fix* (contract convention: "a field no
    client reads is removed"):
    - delete the field from the backend `DataSourceDto` and the line in `readDataSourceDto`;
    - delete it from the frontend `DataSourceDto` model.

    The triple stays in the store. The DTO is not stored on disk, so no `@JsonAlias` is needed.
18. **New. `property-selector-dialog.localNameOfIri` is typed `string | any`.** It goes away with item 8.

### 11.3 Electron and packaging

13. **Gone.** §8 removed `getVersion`, `send` and `receive` from the preload.
14. **Open. The file viewer's chooser has no filter** (`chooseFilePath`, IPC `choose-file-path`,
    `properties: ['openFile']` only). The save dialog has filters (`saveDialogFiltersOf(savedFileType)`).
    A file the viewer cannot preview is only detected after choosing it. This is an improvement,
    not a bug *(visible)*. *Fix*:
    - give the bridge an optional parameter, `chooseFilePath(fileTypeFilters?: ChosenFileTypeFilter[])`
      with `ChosenFileTypeFilter { name: string; extensions: string[] }` (Electron's `FileFilter`),
      in `electron.d.ts`, the preload and the `choose-file-path` handler (`filters` when given);
    - the file viewer passes one filter, "Previewable files", built from the extension lists of
      `previewableFileKindOf` (move them to one constant so that both read the same list), plus
      "All files" (`*`);
    - `data-sources-page` (a plugin reading a file) passes nothing, as now.
15. **Gone.** §8 deleted the SSR scaffolding and `provideClientHydration`.

### 11.4 Summary

| # | Status | Fix | Visible |
|---|---|---|---|
| 1, 2 | open | copy kind / graph / editable as sent, drop the fake source | no (only on a damaged descriptor) |
| 3 | open | `isIriInNamespace`, 7 sites | no |
| 4, 5 | open | `showErrorAndRethrow` in the service, one snackbar | yes: the backend's reason |
| 6 | open | `Observable<Project \| null>` | no |
| 7 | open | drop `src/tailwind.css` | no (smaller CSS) |
| 8, 18 | open | shared `localNameOfIri` | no |
| 9 | open, reduced | one `backendErrorMessageOf` | yes: same text everywhere |
| 10 | half | delete the log | no |
| 11, 12, 13, 15 | gone | — | — |
| 14 | open (improvement) | file filters for the chooser | yes |
| 16 | new | read `line` / `column` | yes |
| 17 | new | remove `DataSourceDto.createdAt` in both tiers | no |

### 11.5 Suggested commits

One branch, `frontend-fixes`, after `frontend-naming` is merged, one commit per line:

1. neutral cleanups: items 2 and 1 (data source mapping, plus the backend warning), 6, 8 and 18, 10;
2. item 3 (namespace comparison);
3. item 7 (Tailwind), with the bundle size in the commit message;
4. item 17 (both tiers);
5. *(visible)* items 4, 5, 16 (Projects page error messages);
6. *(visible)* item 9 (one error message function);
7. *(visible, optional)* item 14 (file chooser filters, Electron and frontend).

To check, besides `ng build`, `ng test` and the backend tests (needed for 1 and 4):
- with the backend stopped: a call from each page (Projects, Datasources, SPARQL, Data
  matching) shows "The backend is not reachable.";
- deleting the open project, and renaming a project to an existing name, show the backend's
  `detail`;
- importing a broken Turtle file shows its line;
- the look of the Material components after item 7.
