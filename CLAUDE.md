# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

FieldArchive is a desktop application for describing linguistic fieldwork archives in RDF. `README.md` and `Doc/Manual.md` describe the application from the end user's point of view; this file describes the code.

## Repository layout

| Directory | Role |
|---|---|
| `Backend/` | Spring Boot 4 REST API (Java 17), owns all RDF logic and the RDF4J triplestore |
| `Frontend/` | Angular 19 standalone app (Angular Material + Tailwind), the whole UI |
| `electron/` | Electron main process: spawns the backend JAR, loads the Angular build, file and folder dialogs |
| `Backend/src/main/resources/ontologies/` | The OWL/RDFS files of the *DefinedOntologies* + `configuration.json` |
| `Backend/data/`, `Doc/` | Scratch data, design notes |

## Commands

Run backend and frontend in two terminals; Electron is only needed when testing the desktop packaging.

```bash
# Backend (port 8080) — FIELD_ARCHIVE_DATA is MANDATORY, the app exits at once without it
cd Backend && FIELD_ARCHIVE_DATA=~/Library/Application\ Support/field_archive mvn spring-boot:run
# optional, for the natural-language agents: ANTHROPIC_API_KEY / OPENAI_API_KEY (or keys saved from the dialog);
# the local agent needs Ollama running with the model of fieldarchive.nlquery.local.model
# The build fetches the importer plugin API and the bundled plugins from GitHub Packages: it needs a token
# with read:packages in ~/.m2/settings.xml (server id "github"), even for public packages
cd Backend && mvn clean package -DskipTests      # produces target/Backend-0.0.1-SNAPSHOT.jar and target/ricImporterPlugins/
cd Backend && mvn test -Dtest='*Test'            # every unit test (temporary or in-memory stores, no FIELD_ARCHIVE_DATA needed);
                                                 # FieldArchiveApplicationTests.contextLoads needs FIELD_ARCHIVE_DATA
cd Backend && mvn test -Dtest=FieldArchiveApplicationTests#contextLoads   # single test

# Frontend (port 4200)
cd Frontend && npm install && ng serve
cd Frontend && npm test                          # Karma/Jasmine (karma.conf.js: long timeouts, Chrome is slow to connect); one generated spec
cd Frontend && ng test --include='**/nav-bar.component.spec.ts'      # single spec file

# Electron / packaging (from the repo root)
npm run build:all        # ng build into electron/dist/frontend + mvn package
npx electron .           # dev mode (loads localhost:4200) if not packaged
npm run dist             # electron-builder → dist-electron/ (dmg / exe / AppImage)
```

There is no linter configured. The backend unit tests cover the services (`OpenProjectTestBase` gives the services over a project in a temporary directory, without Spring); the UI is verified manually, or with `curl` against the endpoints below.

## Runtime architecture

Three processes, no database other than the triplestore:

```
Electron main (electron/main.js)
  ├─ spawn java -jar Backend.jar   env FIELD_ARCHIVE_DATA=app.getPath('userData')
  └─ BrowserWindow → localhost:4200 (dev) | packaged Angular build (prod)
        └─ Angular services → HTTP → localhost:8080 → RDF4J NativeStore on disk
```

- **Every project is its own RDF4J `NativeStore`**, at `$FIELD_ARCHIVE_DATA/projects/<projectName>/store`. `ProjectService.createProjectStoreRepository()` builds it (directories from `ApplicationConfigurationDirectory`); the list of projects is just the set of directories containing a `store/` subdirectory.
- **`core/ProjectContext` is a static, process-global singleton** holding the single open `Repository` plus its project name. Every service starts with `ProjectContext.getOpenProjectRepository()` / `requireProjectOpen()`. Consequences to keep in mind: only one project can be open at a time, opening a project closes the previous one, and there is no per-request or per-user isolation.
- CORS is open to `http://localhost:4200` only (`config/CorsConfig`).
- `FIELD_ARCHIVE_DATA` is read only by `utils/ApplicationConfigurationDirectory` (`projectsDirectory()`, `settingsDirectory()`, `userPluginDirectory()`); `FieldArchiveApplication.main` checks it before Spring starts.

### REST endpoints (mounted at the root, *not* under `/api`)

`@RequestMapping` values are `/projects`, `/data-sources`, `/importers`, `/entities`, `/ontologies`, `/sparql`, `/nl-query`, `/matching`, `/matching/configuration`. Electron's `waitForBackend` probes `/data-sources` and treats any response below HTTP 500 as "backend up". The Angular services hardcode `http://localhost:8080/<area>` individually; there is no `environment.ts` and no shared API-base constant. The contract follows the *HTTP contract* convention below; errors are RFC 9457 Problem Details written by `exception/ApiExceptionHandler` (the frontend reads them with `shared/utils/backend-error-message.ts`).

| Controller | Path | Notes |
|---|---|---|
| `ProjectController` | `/projects` | `GET` (every project, `ProjectDto[]`), `POST` (create, `CreateProjectRequest`), `open` (`OpenProjectRequest`, changes none of the project's properties), `close`, `current`, `PUT /{currentProjectName}` (rename, description; answers the `ProjectDto`), `DELETE /{projectName}`, `POST /backups` (restore a backup zip), `current/internal-source/import` and `/export` (Turtle), `current/backup` (zip) |
| `DataSourceController` | `/data-sources` | CRUD by `shortName`, a new one matching `[A-Za-z0-9_-]+` (`PUT` and `POST /internal` answer the `DataSourceDto`; `POST /internal` is refused with 409 when the project has an internal source, and so is deleting it); `POST /external` is multipart (`dataSource` JSON part + optional `file`) and imports the new source (the file, else `sourceLocation`), answering its `ImportResultDto` (204 when nothing was imported); `POST /{shortName}/sync` re-imports (`file`, `sourceLocation`, `importerId`, `importerOptions` as JSON, `importBaseIri`, all optional) and answers an `ImportResultDto` with the plugin's warnings |
| `ImporterController` | `/importers` | `GET` (importers, plugin problems, plugin directories; no project needed), `POST /rescan` |
| `EntityController` | `/entities` | `GET ?typeIri=…&includeSubtypes=` (`EntitySummaryDto[]`; without `typeIri`, the entities with no `rdf:type`), `POST` (create, in the internal source), `GET|PUT|DELETE /by-iri?iri=<full IRI>` (`PUT` replaces the internal part of the entity) |
| `OntologyController` | `/ontologies` | `catalog`: the *ontology catalog*, `Map<namespace, OntologyCatalogEntryDto>` (TypeNavigator and editor payload) |
| `SparqlController` | `/sparql` | `select` and `update`, body `SparqlRunRequest {sparql, questionContext?}`; operations are classified with RDF4J's parser. When `questionContext` is present the run is recorded in the question history. Every update also gets the bookkeeping triples (see below) |
| `NlQueryController` | `/nl-query` | `agents` (`AgentStatusDto[]`), `translations` (POST, and `/{translationRequestId}/cancel`), `history` (GET, DELETE `/{historyEntryId}`), `api-keys` (PUT, DELETE `/{agentId}`) |
| `MatchingController` | `/matching` | `overview`, `POST runs`, `links` (GET with filters `dataSourceShortNameA/B`, `status`, `typeGroupId`, `minimumScore`, `searchText`…; `POST` manual link, `POST /{linkId}/actions` and `/actions` with `ACCEPT`/`REJECT`/`UNDO`, `PUT /{linkId}/note`, `DELETE /orphaned`), `compare`, `matchable-entities`, `clusters`. Every link change takes `?dryRun=true` |
| `MatchingConfigurationController` | `/matching/configuration` | GET/PUT/DELETE (reset), `default`, `validate`, `type-candidates`, `predicate-candidates?typeIris=`, `coverage`, `preview`, `export`, `parse` (parses an uploaded file, does not save) |

## Data model: named graphs are the backbone

Everything the app knows about a project lives in the project's own store, split across named graphs (RDF4J "contexts"):

| Graph IRI | Written by | Content |
|---|---|---|
| `urn:datasource:<projectName>_internal` | `DataSourceService.createInternalDataSource` | The *InternalDataSource*: all user-created/editable triples |
| `urn:datasource:<shortName>` | idem, for each external source | One *ExternalDataSource*: read-only imported triples |
| `http://cnrs.lacito/app#/context/metadata` (`NamedGraphs.METADATA_GRAPH_IRI`) | `DataSourceService`, `OntologyService`, `RicoOntologyGraphService` | Data-source descriptors (`app:shortName`, `app:graph`, `app:sourceType`, `app:editable`, `app:lastSync`, `app:sourceLocation`, and for external sources the importer: `app:sourceTool`, `app:importerOptions` and `app:lastImport` as JSON, `app:importBaseIri`) and declared ontology namespaces |
| `http://cnrs.lacito/app#/projects#<name>/metadata` | `ProjectService.writeNewProjectProperties` (creation), `refreshProjectLabel` (open), `updateProject`, `InternalDataBookkeeping` (`dcterms:modified`) | The project itself: `rdfs:label`, `dcterms:created/modified/description`, `app:prefix` |
| `http://cnrs.lacito/app#/context/ontology/rico` (`NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI`) | `RicoOntologyGraphService.ensureRicoLoaded` | The full RiC-O OWL file, loaded into every project at open/create |
| `http://cnrs.lacito/app#/context/matching` (`NamedGraphs.SAME_AS_GRAPH_IRI`, the *same-as graph*) | `SameAsGraphWriter` (data matching) | `owl:sameAs` in both directions between every two IRIs of a cluster of matched entities. Derived from `data_matching.json`, rewritten after every link change and at project open; never edit it by hand |

Key invariants encoded in the services:

- The internal data source is **named `<projectName>_internal` at creation, then found by its kind** (`app:sourceType "internal"`): `DataSourceService.internalDataSourceShortName()` / `internalDataSourceGraphIri()` (or the static `internalDataSourceDescriptor(connection)` inside a transaction). Never recompute it from the project name: a renamed project keeps its internal source.
- Renaming a project (`ProjectService.updateProject`) moves its directory and its project property graph (`projectPropertyGraphCtx`, `app:/projects#<name>/metadata`) and nothing else: entity IRIs are built from the project's IRI prefix, never from its name, and are never rewritten. Opening a project repairs one damaged by the former rename (`recoverProjectPropertyGraphLostByRename`).
- Editability is derived, not stored per triple: an entity is "internal"/editable iff it has at least one statement in the internal graph (`RdfEntityService.isInternalEntity`). Writes and deletes are restricted to that graph, so an entity coexisting in several sources keeps its external triples intact.
- `RdfEntityService.getEntity` reads statements across **all** graphs (except the same-as graph, returned separately as `sameAs`) and tags each value and each type with `dataSourceKind` (`internal`/`external`) and `dataSourceShortName` (resolved through `DataSourceService.dataSourceShortNameOfGraph`). That is what lets the UI show all sources merged while badging their origin.
- New entity IRIs are `<project prefix>/<typeLocalName>/<uuid>` (`RdfEntityService.mintEntityIri` / `mintNewEntityIri`); the `/entities/by-iri` endpoints take the full IRI as `?iri=`.
- Bookkeeping triples are maintained by the backend whatever the write path (`InternalDataBookkeeping`): `dcterms:created` on entities new to the internal graph (typed or not), `dcterms:modified` on changed ones, and the `dcterms:modified` of the internal data source (metadata graph) and of the project (project property graph). Every date written is an `xsd:dateTime` in UTC (`InternalDataBookkeeping.nowLiteral()`); dates written before may be plain strings, readers accept both. For SPARQL updates, `SparqlService.runSparqlUpdate` collects the touched subjects with a `SailConnectionListener`.
- Every data write publishes a Spring `ProjectDataChangedEvent` (entity service, SPARQL update, data source import/sync/delete, backup import); the natural-language usage profile cache listens to it.
- `RdfEntityService.NAME_PREDICATES` (`rico:name`, `rdfs:label`, `dcterms:title`, `foaf:name`) is the single definition of "an entity's name" (`displayNameOf` — with its fallbacks —, `searchEntitiesByName`, `nameOrEmptyOf` for the names of linked entities in `getEntity` — read in every graph, "" when none —, `EntityProfileLoader.nameOf`, agent prompt).
- Export: `current/internal-source/export` (`InternalDataSourceTurtleService`) writes the internal graph as context-free **Turtle**; `current/backup` (`BackupService`) writes a zip containing `<projectName>/project-backup.trig` with the internal graph + both metadata graphs + the same-as graph as **quads**, plus the *backed-up project files* (`BackedUpProjectFile`: `natural_language_query_history.json`, `data_matching.json`, `matching-configuration.json`), read and restored through their own services, atomically. RiC-O is deliberately excluded from the backup and reloaded on restore. External source graphs are not in the backup either: after a restore they must be re-synced (until then their links show as orphaned).
- `ProjectService.openProject`/`createProject` and `BackupService.restoreBackupZip` publish a `ProjectOpenedEvent`; the data matching listens to it to reconcile the inferred links and rewrite the same-as graph.

## Ontology handling

The application distinguishes ontologies it understands from ontologies it merely encounters:

- ***DefinedOntologies*** — an ontology that has **both** an OWL/RDF file in `Backend/src/main/resources/ontologies/` **and** an entry in `ontologies/configuration.json`. Having only one of the two means the ontology is ignored. Currently: RiC-O, FOAF, SKOS, PNV, BIO, BIBO, BIBFRAME.
- ***UsedOnlyOntologies*** — namespaces met in project data (typically via an *ExternalDataSource*) that are not defined. Their classes and properties cannot be offered in the UI because nothing is known about them.
- ***ProjectOntologies*** — the ontologies actually present in a project: at least RiC-O (always loaded), plus whichever defined or used-only ontologies appear in the data.

`configuration.json` is keyed by namespace and, per ontology, carries `name`, `url`, `description`, `file`, and the UI-parameter blocks: **`mainTypes`** (the types to surface first in the type navigator), **`mainTerminologies`** (taxonomy types such as `rico:EventType`, used to build controlled vocabularies of reusable entities), **`mainProperties`** (per-domain shortlists that act as a form template for a type), plus `hiddenPropertyLocalNames` (properties never offered by the property selector) / `contextProperty` (read by no client). `mainTypes` and `mainTerminologies` are plain arrays. Keys may be written with or without the trailing `#`/`/`; `IriNames.withoutTrailingSeparator` strips it (a *namespace key* as written vs a *normalized namespace*), so compare namespaces normalized. The parts of an IRI are always taken with `core/IriNames` (`localNameOf`, `namespaceWithSeparatorOf`, `normalizedNamespaceOf`: the separator is the last `#`, else the last `/`), and CURIEs are read with `RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX` plus the reader's own prefixes.

Pipeline: `OntologyService` loads `configuration.json` in its constructor and eagerly parses every declared file (`preloadOntologySchemas`; RiC-O comes from `RicoOntologyModel`, the one parse of `rico.rdf` shared with the RiC-O graph and the digest), caching one `OntologySchemaDto` per namespace key in `ontologySchemaByNamespaceKey` (never invalidated — restart the backend after editing an ontology file or the JSON), and indexes the property definitions by property IRI (`getPropertyDefinition`). The parsing itself is in the stateless `OntologySchemaExtractor`, which produces:

- `types`: named `owl:Class` / `rdfs:Class` in the namespace;
- `properties`: one `OntologyPropertyDto` **per (property, domain) pair**, with `kind` (`OBJECT_PROPERTY`/`DATA_PROPERTY`, inferred from the range for bare `rdf:Property` as in FOAF), resolved ranges (flattening `owl:unionOf` collections), datatype category for literals, and cardinality merged from `owl:FunctionalProperty` and `owl:Restriction` (`min/max/qualified` cardinality, with `owl:onClass`/`owl:allValuesFrom` overriding the global range for that domain);
- `hierarchy`: class URI → direct named superclasses, which is what allows the UI to offer a property declared on a superclass (e.g. an `rico:Agent` property when editing a `rico:Person`).

`GET /ontologies/catalog` (`OntologyService.getOntologyCatalog`) gives, per ontology, an `OntologyCatalogEntryDto`: the configured `mainTypeIris`/`mainTerminologyIris`/`mainPropertiesByTypeLocalName`, the types actually **used** in the project (`usedTypeIris`, SPARQL `DISTINCT ?type`), the remaining defined types (`otherDefinedTypes`), the `propertyDefinitions` and `superclassIrisByClassIri` — this single payload drives the *TypeNavigator*. A configuration section absent from `configuration.json` is `null` in the entry; with no open project, `usedTypeIris` are empty. `RdfEntityService.getByIri` also attaches the matching `OntologyPropertyDto` to each property as `propertyDefinition`, so the editor knows the widget, range and cardinality to render.

## Backend component relations

```
Controllers (thin)
  ProjectController ──▶ ProjectService ──▶ ProjectContext (static Repository)
        │                    ├─▶ RicoOntologyGraphService.ensureRicoLoaded()
        │                    └─▶ DataSourceService.createInternalDataSource()
        ├──▶ InternalDataSourceTurtleService ──▶ DataSourceService.internalDataSourceGraphIri()
        └──▶ BackupService ──▶ DataSourceService / ProjectService (graph IRIs, + ProjectService.createAndOpenEmptyProjectStore to restore)
  DataSourceController ─▶ DataSourceService ──▶ ImporterRegistry (external source import, services/importer/)
  ImporterController ──▶ ImporterRegistry
  EntityController ────▶ RdfEntityService ──▶ ProjectService (prefix, name)
                                             ├─▶ DataSourceService (internal graph, graph→shortName)
                                             └─▶ OntologyService (property schema)
  OntologyController ──▶ OntologyService (configuration.json + file parsing, in-memory)
  SparqlController ────▶ SparqlService
```

### Natural-language queries (`services/question/`)

A question typed in the header field (or the `nl-query-dialog`) is translated into SPARQL by an agent chosen in the dialog; nothing is executed by `/nl-query/translations`, the query runs through `/sparql` once the user confirms. The design is in `.claude/plans/natural-language-query-dialog.md`.

- `agent/`: `Agent` (what the drop-down lists), `LlmAgent` (the LLM loop contract), `DirectAgent` and `AgentAnswer` (the final answer, the fields of `output-schema.json`). `ClaudeAgent` (Anthropic Messages API), `OpenAiAgent` (OpenAI Responses API, stateless with encrypted reasoning) and `LocalModelAgent` (subclass of `OpenAiAgent` pointed at Ollama, final answer through a `submit_answer` tool) are the only classes importing an SDK. `agent/builtin/BuiltinAgent` is a pattern-based translator (no AI) that also replays history entries of the same shape.
- `QuestionTranslationService`: agent-neutral loop (≤ `max-turns`), tool execution (`AgentTools`, definitions in `resources/nlquery/tools.json`), answer validation (`JsonSchemaSubsetValidator` against `output-schema.json`, `SparqlGuard`: writes only in the internal graph with explicit `GRAPH`, no `WITH`/`LOAD`/`CLEAR`…, no bookkeeping triples, written subjects must exist), new-entity placeholder `<urn:fieldarchive:new:N>` (`NEW_ENTITY_PLACEHOLDER_PREFIX`) → minted IRIs, cancel/deadline/project-change check (`TranslationInterruptionCheck`).
- `AgentPromptBuilder`: static part (instructions + `RicoDigestService` text, cacheable) / project part (namespace prefixes (`NamespacePrefixes`), configuration main lists, `UsageProfileService` usage profile, sample entities (`fieldarchive.nlquery.sample-entity-types` main types), graph layout) / user message (history examples, user decisions, question).
- **Only `rico.rdf` is read by the agent layer.** Other ontologies are known to the agents only through the SPARQL usage profile of the project data (`UsageProfileService`, `find_usage`).
- `QuestionHistoryService`: `<project dir>/natural_language_query_history.json`, recorded by `SparqlController` after a successful run, included in backups by `BackupService`.
- `ApiKeyStore`: the agent's environment variable (`LlmAgent.apiKeyEnvironmentVariable()`: `ANTHROPIC_API_KEY` / `OPENAI_API_KEY`; null for an agent that needs no key), else `$FIELD_ARCHIVE_DATA/settings/llm-keys.json` (saved from the dialog). Models and limits are in `application.properties` (`fieldarchive.nlquery.*`).

`ProjectService ↔ DataSourceService` is cyclic and broken with `@Lazy` on `ProjectService`'s constructor parameter — keep that annotation if you touch those constructors. Exceptions thrown by services (`BadRequestException`, `NotFoundException`, `ConflictException`, `ServerErrorException`, `ImportException` (a file that cannot be imported, 400 with `line` / `column`), `InvalidMatchingConfigurationException` in `exception/`) are mapped to Problem Details by `exception/ApiExceptionHandler`; never throw Spring's `ResponseStatusException`. Logs go through SLF4J (`LOGGER`), never `System.out` / `System.err`.

### Importers of external data sources (`services/importer/`)

An external source is filled by an *importer*; the design is in `.claude/plans/importer-plugins.md`.

- `Importer` (`emit(ImportInput, ImportSettings, RDFHandler)`): the built-in `RdfFileImporter` (id `rdf-file`, "Sync with an RDF file", any RDF format chosen from the file name, path or upload) and `PluginImporter`, which wraps a `fr.cnrs.lacito.ricimporterplugin.RdfConverterProvider` (API `io.github.sylvainloiseau:ricimporterplugin`, a backend dependency so that the interface is shared).
- Plugins are jars in two `ricImporterPlugins` directories: the bundled one (`fieldarchive.importers.bundled-dir`, passed by Electron, else the one next to the running jar or `target/classes`, i.e. `Backend/target/ricImporterPlugins`, filled by `maven-dependency-plugin` with `lameta2rico`) and `$FIELD_ARCHIVE_DATA/ricImporterPlugins`. `ImporterPluginScanner`: each jar, or each subdirectory of jars, gets its own `URLClassLoader` (parent-first); failures become `PluginProblem`s; the user directory wins on a name clash. `ImporterRegistry` scans at startup and on rescan (read/write lock so a rescan never closes a loader in use), and resolves stored importer values (`resolveStoredImporterValue` → `ImporterResolution`: absent / `Other` → RDF file, plugin names ignoring case, anything else → MISSING).
- `DataSourceService.importIntoExternalDataSource` (creation and sync, with `ImportParameters`): one transaction — clear the graph, stream the importer's statements through `SourceGraphInserter` (`RDFInserter` with the source's graph enforced; **no file, no intermediate model**), then `app:lastSync`, `app:sourceLocation`, `app:sourceTool`, `app:importerOptions`, `app:importBaseIri`, `app:lastImport`; rollback on any failure. `ImportWarningCollector` captures the WARN logs of the importing thread (the plugin API has no warning channel).
- Tests: `ImporterPluginScannerTest` (jars built from `testplugins/`, hidden from the parent loader) and `DataSourceImportTest` (the real lameta jar on `src/test/resources/importer/lameta/Test2`).

### Data matching (`services/matching/`)

Finds, reviews and remembers the IRIs of different data sources that denote the same entity. The design and the audit of the original notebook are in `.claude/plans/data-matching.md`.

- **Configuration** (`config/`): `<project dir>/matching-configuration.json`, else the bundled `resources/matching/default-matching-configuration.json`. *Type groups* of equivalent classes, each with *concepts* (predicates + comparator + weight + required/blocking). `MatchingConfigurationLoader` accepts the notebook's short form, CURIEs, missing ids and the keys of format version 1 (`equivalentGroups`, `groupLabel`, `properties`); `MatchingConfigurationWriter` writes format 2 (`typeGroups`, `label`, `concepts`) with CURIEs; the configuration hash is computed on the format-1 key names, so the renaming did not make pairs stale; `MatchingConfigurationValidator` reports errors/warnings by JSON path; `MatchingConfigurationService` caches by file mtime and compiles to the immutable `CompiledMatchingConfiguration` (records). `MatchingVocabularyService` feeds the settings page.
- **Algorithm** (pure Java, no Spring): `profile/` (`EntityProfileLoader` reads one graph; `ValueResolver` turns values into `ComparableValue`s, a linked entity becoming its text or date; `TypeGroupResolver` decides the group under which two entities are compared), `candidate/` (`MatchingExclusions`, `BlockingIndex`, `CandidateGenerator`, `ProposalSelection`), `scoring/` (comparators, `PairScorer`: weighted mean of the comparable concepts, gated by `requiredConcepts` and `minimumComparedWeight`). `MatchingEngine` chains them; used by a run and by `MatchingPreviewService`.
- **Links** (`data_matching.json`, `MatchingFileStore`): one record per pair of nodes `(dataSourceShortName, iri)` (`EntityNode`), statuses `PROPOSED`, `ACCEPTED`, `REJECTED`, `MANUAL`, `INFERRED`. `MatchClusters` (union-find over confirmed links + identical IRIs) enforces the invariants: at most one IRI per source in a cluster, no rejected pair inside a cluster (violations → 409). `MatchReconciler` maintains the `INFERRED` links after every change. A run only replaces the `PROPOSED` links of its pair.
- `MatchingService` holds one lock for every change; it listens to `ProjectDataChangedEvent` (profile cache) and `ProjectOpenedEvent` (reconcile + rewrite the same-as graph). `IdenticalIriFinder` and `DataSourceDescriptorReader` read the store directly. Source pairs are `SourcePair` (`dataSourceShortNameA` / `B`, in canonical order).
- Tests: `src/test/java/.../services/matching/` (unit + `MatchingServiceScenarioTest` on `src/test/resources/matching/fixture.trig`, converted once from the CSV files of the original data matching notebook, since removed from the repository).

## Frontend component relations

Routes (`app.routes.ts`): `/projects` (default), `/data-sources`, `/entities`, `/sparql`, `/data-matching`, `/data-matching/settings` (guarded against leaving with unsaved changes), `/files`. All components are standalone; dialogs are opened with `MatDialog`, not routed. Routed pages end with `-page`, dialogs with `-dialog` (see *Naming* below).

- **`projects-page`** (`ProjectsPageComponent`) — project management: list/create/open/rename/delete, import a backup, export the internal source (Turtle) or a full backup (zip), the *project detail panel*. Talks to `ProjectHttpService`, which also holds the app-wide `activeProject$` `BehaviorSubject`.
- **`data-sources-page`** (`DataSourcesPageComponent`) — *ExternalDataSource* management (create, edit, delete, re-sync) via `DataSourceHttpService`. The form's "Import with" drop-down lists the importers (`ImporterHttpService`, `models/importer.model.ts`): the plugins, then "Sync with an RDF file". A plugin gets a folder or file chooser by its `inputKind` (Electron `chooseDirectoryPath`/`chooseFilePath`), an "Importer options" block (base IRI + the plugin's options) and sends a path, never an upload. A stored importer without plugin disables the drop-down and offers "Open the plugin directory" (Electron `showDirectoryInFileManager`), "Rescan" and "Turn the value to raw RDF".
- **`entities-page`** (`EntitiesPageComponent`) — the main workspace. Left: the **TypeNavigator**, built from the ontology catalog (`OntologyHttpService.getOntologyCatalog`), grouping types by ontology (RiC-O forced first, and the only one expanded at first) into main types / used types / terminologies, as a compact collapsible list, plus "Not typed" (the *untyped entities*). Right: `entity-list` for the selected type. Opens `entity-editor-dialog` as a dialog; reloads after a SPARQL update (`SparqlHttpService.sparqlUpdateApplied$`).
- **`entity-list`** (`EntityListComponent`) — table of `EntitySummary` (`models/entity-summary.model.ts`); entry point for creating an entity of the selected type and for opening one (`entityOpenRequested`).
- **`entity-editor-dialog`** (`EntityEditorDialogComponent`, largest component, ~1200 lines) — the entity editor, a dialog, opened with `{ ontologyCatalog, initialEntityIri }` (`EntityEditorDialogData`; the *ontology catalog* is the `GET /ontologies/catalog` payload). Header with the displayed entity's name (`displayedEntityName`) and IRI; "Same as" (read-only, from `EntityDto.sameAs`) and type chips (`typeChips`, one chip per type, also outside the configured ontologies: `saveDisplayedEntityToInternalSource` sends the internal chips back as the complete list of internal types); one tab per configured ontology (label with the number of properties having a value). Each tab is a property sheet: the name field (rico:name), then the main property rows built from the configured main properties (`mainPropertyRowsOfDisplayedEntityByType`, keyed by type), then the "Other properties" (`otherPropertiesOfDisplayedEntity`); the component keeps these three per namespace in `ontologyTabContentByNamespace` (`OntologyTabContent`) and only reads the ontology catalog. The value list is **one** `ng-template` (`#valueListTemplate`) used by the three sections; IRI properties get a native `select` whose options, the *range candidates*, are cached per set of ranges (`rangeCandidatesByCacheKey`, preloaded for the active tab) and a "Create" button that creates an entity of the range and links it. Property widgets are driven by the `propertyDefinition` attached to each property. Adding a property is only possible in a tab whose ontology is *defined* **and** in which the entity declares a type. Delegates to `type-selector-dialog` (types / new entity; at most one type per ontology), `property-selector-dialog` (choose a property, filtered by the kind of value), `range-type-choice-dialog` (*Choose a type*), the shared `confirm-dialog`, and `file-viewer`.
- **`type-selector-dialog`** (`TypeSelectorDialogData`: `ontologyCatalog`, and `typeChipsToEdit` to edit an entity's types, or `typeIriOfNewEntity` for a type given by the caller; the ontology helpers `ricoFirstThenByOntologyName` / `ontologyNamespaceOfType` are in `shared/utils/ontology-catalog.ts`, `localNameOfIri` in `shared/utils/iri-names.ts`), **`property-selector-dialog`** (`PropertySelectorDialogData`), **`range-type-choice-dialog`** (`RangeTypeChoiceDialogData`).
- **`file-viewer`** — previews a local image/video/audio/PDF referenced by an entity (a dialog from the editor, `{ path, readOnly }`, or the routed `/files` page, hence no suffix); picking a file uses `window.electronAPI.chooseFilePath()` (the *Electron bridge*, declared in `src/types/electron.d.ts`), so it only works inside Electron (a notice says so elsewhere).
- **`shared/ui/`** — `confirm-dialog` (title, message, label/value details, `isDestructive`) and `source-badge` (internal / external source with its `dataSourceShortName`). **`shared/utils/`** — pure helpers, mirroring the backend ones: `iri-names.ts` (`localNameOfIri`, `withoutTrailingSeparator`, `namespaceWithSeparatorOf`, `isIriInNamespace`: compare namespaces with it, never with `startsWith`), `curies.ts` (`STANDARD_NAMESPACE_BY_PREFIX`, `expandCurie`, `compactIri`), `ontology-catalog.ts`, `matching-texts.ts` (`displayNameOfEntityNode`, comparator help, stale reason labels), `backend-error-message.ts` (`backendErrorMessageOf(error, fallbackMessage)`: the one way to turn a failed call into a message, on every page), `stack.ts`. Global classes in `styles.css`: `.icon-action-button` (small icon action buttons), `.section-label`, the snackbar colours (`panelClass: ['snackbar-success' | 'snackbar-error' | 'snackbar-info']`), the animations (Tailwind theme variables), and red `color="warn"` buttons (the Material 3 prebuilt theme ignores `warn`). Tailwind v4's default border colour is `currentColor`: give borders an explicit colour (`border-gray-200`).
- **`nav-bar`** — the shared header: project name, navigation, and the *question field* (Enter opens `nl-query-dialog` with a first proposal; recent-question autocomplete; Ctrl/⌘+K).
- **`nl-query-dialog`** — agent drop-down (*agent statuses* from `/nl-query/agents`, API key fields), question, proposal (SPARQL, explanation, lookups), CLARIFY rounds (which entity / which encoding), Run / Apply changes / Open in SPARQL editor, history list. A SELECT is handed to the SPARQL page through `NlQueryService.sparqlHandOffToSparqlPage$` (the *SPARQL hand-off*); an UPDATE is run, then the target entity is opened with `EntityEditorDialogService`. The last agent used is remembered in `localStorage` (`fieldarchive.nlQuery.lastUsedAgentId`).
- **`sparql-page`** — hosts **`sparql-editor`** (`SparqlEditorComponent`).
- **`data-matching`** — the review page `data-matching-page` (opened from the Datasources page): `source-pair-list` (pairs of sources, counts, stale flag) and `matching-review-panel` (tabs by status, filters, evidence, keyboard review, bulk accept), plus the `matching-comparison-dialog`, `manual-match-dialog`, `matching-clusters-dialog` and `link-change-confirm-dialog`. Every link change goes through `MatchingActionsService`: dry run → confirmation when it has side effects → apply → snackbar with Undo.
- **`matching-settings`** — `matching-settings-page` edits the matching configuration: defaults, type groups (drag to reorder), `type-group-editor` (types, overrides, concept table with coverage, suggested predicates), `iri-chip-input`, a JSON view, import/export, and `matching-preview-panel`. Validation runs on the backend, debounced.

Services: `ProjectHttpService` (projects, import/export, snackbar error handling, `activeProject$`), `EntityHttpService` (entity summaries, one entity, writes in the internal data source), `OntologyHttpService` (the ontology catalog), `SparqlHttpService` (SELECT / UPDATE, `sparqlUpdateApplied$`), `NlQueryService` (natural-language endpoints, SPARQL hand-off, remembered agent), `EntityEditorDialogService` (opens the entity editor from anywhere: `openEntityEditor`, or `loadOntologyCatalogThenOpenEntityEditor`), `DataSourceHttpService` (data sources; `reloadDataSources()` publishes them to `dataSources$`; maps the `DataSourceDto` to the frontend `DataSource` model), `ImporterHttpService`, `MatchingHttpService` / `MatchingSettingsHttpService` / `MatchingActionsService` (data matching; models in `models/matching.model.ts`). The question dialog's models are in `models/question.model.ts`, the SPARQL run's in `models/sparql.model.ts`.

## Conventions

- **Naming**: prefer long, explicit names for variables, methods, classes and components, so that each name says what the value holds or what the method does and two different things never share a name (e.g. `rangeCandidatesOf(objectProperty)` rather than `rangeOptionsOf(property)`, `saveDisplayedEntityToInternalSource()` rather than `editEntity()`). Use the concepts of `GLOSSARY.md`; when the code implements a concept the glossary does not have, add it there and name the code after it. No single-letter names outside trivial lambdas. The backend rules (classes, variables, methods, the words reserved to one meaning) are the *Backend* table of `GLOSSARY.md`, *Naming in the code*; the frontend rules (models, services and their methods, `shared/utils`) its *Frontend* table.
  - Frontend components: a routed page ends with `-page` / `PageComponent` (`projects-page`); a component opened with `MatDialog.open()` ends with `-dialog` / `DialogComponent` (`type-selector-dialog`); a part of a page has no suffix or one saying what it is (`-list`, `-panel`, `-editor`, `-input`, `-badge`); a component that is both a page and a dialog has none (`file-viewer`). Dialog data is a typed `<Dialog>Data` interface (`TypeSelectorDialogData`); a dialog reference is `<what>DialogRef`, `dialogRef` inside the dialog.
  - Services that only make HTTP calls end with `HttpService` (`ProjectHttpService`); an injected service is named after its class (`projectHttpService`), never after what it wraps (`http`). An `@Output()` names an event (`entityOpenRequested`); booleans start with `is` / `has` / `can` / `are`; subscriptions end with `Subscription`, subjects and observables with `$`.

- **Backend packages**: `controllers` (thin, no RDF code) → `services` (all RDF4J work, transactions with `conn.begin()`/`conn.commit()`) → `dtos`; shared constants in `core` (`RdfNamespaces.APP` = `http://cnrs.lacito/app#`, `RdfNamespaces.RICO`, `RdfContexts`), Spring config in `config`, `utils` for helpers.
- **HTTP contract (DTOs and JSON)**: both tiers change together (the contract is internal to the desktop bundle), but the shapes stored on disk must keep loading.
  - URL paths are lowercase kebab-case, plural nouns for collections, a sub-path for an action that is not CRUD (`/data-sources/{shortName}/sync`); a plain identifier goes in the path, an **IRI** in a query parameter named `iri` (`/entities/by-iri?iri=…`). Query parameters and JSON properties are camelCase and have the name of the matching DTO field.
  - Classes: `…Dto` for a response or a nested object, `…Request` for a request body (`Create…Request`, `Update…Request`, `…Request` for an action), named after the glossary concept without `Rdf`/`Nl` prefixes (`EntitySummaryDto`, `QuestionTranslationRequest`). New DTOs are records; existing ones may stay classes with public fields or getters (match the class), without a field/getter name mismatch. Lombok is on the classpath but barely used. No `Map<String, Object>` as a response.
  - Field names: an IRI ends with `Iri` (`Iris` for a list), never `uri`/`url`/`key`; a CURIE ends with `Curie`; a data source's short name is `dataSourceShortName` (`…A` / `…B` for the two sides of a pair); internal / external is `dataSourceKind`; an entity's *display name* is `displayName` (`label` only for `rdfs:label` and for labels of the UI); timestamps are ISO-8601 strings named `…At`; booleans `is…` / `has…` / `was…` (public fields keep the prefix in JSON); counts `…Count`; maps `…By…` (`superclassIrisByClassIri`). A field no client reads is removed, not renamed.
  - A closed list of values is a Java enum serialised in `UPPER_SNAKE_CASE` (`DataSourceKind` INTERNAL / EXTERNAL, `ValueKind` LITERAL / IRI / OTHER, `ApiKeySource`, `ConfigurationOrigin`, `InferenceStepKind`), declared in the frontend models as a string-literal union of the same values (`models/entity.model.ts`), so that the compiler rejects a comparison with a wrong value. The values stored in the RDF keep their form (`app:sourceType` is "internal" / "external", read through `DataSourceKind.fromStoredValue`).
  - Success answers the resource or `204 No Content`, never `{status: "ok"}`. Errors are RFC 9457 Problem Details written only by `exception/ApiExceptionHandler` (`detail`, plus named extensions such as `validation`).
  - A DTO also written to disk (`QuestionHistoryEntryDto`, `QuestionClarificationDto` and `MentionedEntityDto` in the question history, `MatchLink` / `EntityNodeDto` / `MatchingRunSummaryDto` in `data_matching.json`, `LastImportDto` in `app:lastImport`) keeps reading its earlier names with `@JsonAlias`; the matching configuration loader reads every earlier format. Add a case to `StoredShapesCompatibilityTest` when renaming one.
  - The frontend models (`src/app/models`) use the DTO's field names.
- **IRI helpers inside services** follow a consistent shorthand: `pXxx()` builds a predicate IRI, `typeXxx()` a class IRI, `xxxCtx()` a named-graph IRI (`metadataGraphCtx()`, `dataSourceGraphCtx(shortName)`), `dataSourceDescriptorIri()` a data-source descriptor. A local holding a named graph is `xxxGraph` (`internalGraph`), never `ctx`. Add new vocabulary terms as such helpers rather than inlining strings.
- **Frontend**: directories and selectors are kebab-case; classes are `XxxComponent` / `XxxService`; models are interfaces and string-literal unions in `src/app/models` (a backend DTO keeps its name without `Dto`; no functions there); pure helpers are in `src/app/shared/utils`. Components are standalone with explicit `imports:`; styling mixes Angular Material and Tailwind utility classes. Backend payloads are still often handled as `any`, and services log liberally with emoji-prefixed `console.log`.
- **CSS**: layout and look are Tailwind utilities in the template; a custom class only for what utilities cannot express (keyframes, Material internals, pseudo-elements). A component's custom class lives in its `.scss` (never in a `<style>` block of the template) and is named BEM-style after the component (`projects-page__detail-panel`, `block__element--modifier`). A custom class never takes the name of a Tailwind utility. Animations are declared once in `styles.css` as Tailwind theme variables (`--animate-detail-panel-slide-in` gives `animate-detail-panel-slide-in`). Confirmations use `ConfirmDialogComponent` and messages the snackbar, never `alert()` / `confirm()`. Global classes are few, documented in `styles.css`. An empty stylesheet is deleted with its `styleUrl`.
- **Language**: comments, log messages and user-facing strings are in English, in every tier. French appears only where the application handles French on purpose: the stop words of `TextNormalizer`, the French patterns and lexicon of the built-in agent (`BuiltinAgent`, `nlquery/builtin-lexicon.json`), the French example question of the question dialog, and test data.
