# Renaming plan — the backend (`Backend/src/`)

Goal: make every name of the backend (packages, classes, methods, fields, parameters, local
variables, constants, REST path variables, the JSON field names that still break the HTTP
contract rules) say what it holds or does, with the vocabulary of `GLOSSARY.md`; adopt one
naming scheme for the backend and write it in `GLOSSARY.md` and `CLAUDE.md`.
**Pure renaming: no behaviour change.** The only non-renaming steps are listed apart, are
behaviour-neutral and can each be skipped: deleting dead code (§9), moving a few methods
between classes without changing them (§3.3), and turning closed lists sent as strings into
enums serialised with the same values (§5.2). The bugs and oddities found along the way are in
§10 and are **not** fixed here.

Status (2026-12-11): **applied**, on the branch `backend-naming`, including the three options the
user chose: the package `services.question` (with `agent`), the split of the import/export services
into `BackupService` / `InternalDataSourceTurtleService`, and the HTTP-contract phase (§5.2, frontend
included). Verification: the 52 backend tests (plus the new stored-shape cases), `ng build` and the
frontend test pass; the JSON answers of 40 endpoints of a scratch project (four sources, one imported
with `lameta2rico`, entities, matching decisions, questions) are byte-identical before and after the
renaming steps, and after §5.2 they differ only by the renamed fields (values checked equal). Every
string literal of the code is unchanged except the intended ones (path variable `{linkId}`, moved
constants, deleted dead code).

Deviations from the plan:
- `ImporterRegistry` still reads `FIELD_ARCHIVE_DATA` itself (no `userPluginDirectory()` helper on
  `ApplicationConfigurationDirectory`): injecting the directory would change its constructor and the
  tests that build it with paths.
- A local that holds exactly what the method of the same name returns keeps that name
  (`internalGraph = internalGraph()`, `projectIri = projectIri(…)`, `openProject` in
  `getOpenProject`): same meaning, not a conflation.
- The optional `toEntitySummaryDto` extraction in `RdfEntityService` was not done.
- `ImporterResolutionStatus` moved from `ImporterRegistry` to `dtos` (it is now the type of
  `DataSourceDto.importerStatus`); the new enums `ProposalKind`, `ClarificationKind`,
  `SparqlOperation`, `ConflictKind`, `PairComparisonOutcome` are in `dtos` / `dtos.matching`.
- Bug §10.1 is now visible in the code (a comment in `OntologyService.getPropertyDefinition`); it is
  still not fixed.
- `CLAUDE.md` and `.claude/plans/` are git-ignored in this repository: their updates are on disk only.

Scope:
- every Java class of `Backend/src/main/java` and `Backend/src/test/java`;
- the REST path variables (the URLs themselves do not change, §5.1);
- the DTO fields that still break the *HTTP contract* rules of `CLAUDE.md` (optional phase §5,
  with the frontend models and the few components that read them);
- `CLAUDE.md`, `GLOSSARY.md`, `README.md`, and the three design documents `CLAUDE.md` points to
  (`.claude/plans/natural-language-query-dialog.md`, `importer-plugins.md`, `data-matching.md`):
  their class names are updated, nothing else in them.

Not renamed (§7): what is stored or exchanged with the outside — RDF vocabulary in projects
(`app:sourceTool`, `app:lastSync`…), file names on disk, the keys of `configuration.json` and of
the matching configuration file, the JSON of the agents (`tools.json`, `output-schema.json`,
tool names and arguments: they are part of the prompt), `application.properties` keys, the
importer plugin API.

**Names improved recently and kept** (the two previous plans, `components-naming.md` and
`entity-editor-naming.md`, and commits `687ffde`, `c6de19d`): every DTO class and field renamed
by §12.3 of `components-naming.md`, the REST URLs of §12.2, the controller methods named there
(`listEntitySummaries`, `replaceInternalPartOfEntity`, `synchronizeExternalDataSource`,
`importRdfFileIntoInternalSource`…), `projectPropertyGraphCtx`, `internalDataSourceDescriptor`,
`internalDataSourceShortName`, `internalDataSourceGraphIri`, `recoverProjectPropertyGraphLostByRename`,
`reopenProjectAsItWas`, `validateProjectName`, `validateIriPrefix`, `RdfEntityService` (kept on
purpose by `components-naming.md`: "it is the RDF side"), and the `xxxCtx()` convention for the
helpers returning a named-graph IRI. This plan does not touch them, except where a name it
introduces must stay distinct from one of them (said in the row).

---

## 0. Naming scheme for the backend (to be written in `GLOSSARY.md` and `CLAUDE.md`)

**Done with this plan:** the rules below are written in `GLOSSARY.md`, section *Naming in the
code*, subsection *Backend*. The new concepts of §2 and the `CLAUDE.md` updates are written when
the plan is applied (they quote the new code names).

### 0.1 Packages and classes

| Kind | Rule | Examples (after this plan) |
|---|---|---|
| Package | singular or plural noun of the area, lowercase, named after the glossary | `services.question`, `services.question.agent`, `services.matching`, `exception` |
| REST controller | `<Area>Controller`, named after the root path (`/nl-query` → `NlQueryController`) | `ProjectController`, `MatchingConfigurationController` |
| Spring service doing RDF4J / file work | `<Concept>Service` | `ProjectService`, `QuestionHistoryService`, `RicoOntologyGraphService` |
| Class reading/writing one project file | `<File content>Store` | `MatchingFileStore` (`data_matching.json`), `ApiKeyStore` |
| Stateless helper (no Spring) | a noun saying what it does: `…Loader`, `…Writer`, `…Validator`, `…Extractor`, `…Resolver`, `…Builder` | `OntologySchemaExtractor`, `MatchingConfigurationLoader` |
| DTO / request body | `…Dto` / `…Request` (rules of `CLAUDE.md`, *HTTP contract*) | `EntityDto`, `QuestionTranslationRequest` |
| Record or enum internal to a class | named after the concept, never `Result`, `Info`, `Data`, `Ctx`, `Kind` alone when several exist in the package | `ImporterResolution`, `AgentTurnKind`, `ExclusionReason` |
| Exception | `…Exception`, in package `exception` only | `BadRequestException`, `ImportException` |
| No prefix | no `Rdf`, `Nl`, `Builtin`, `My`, `Simple` prefix, unless it distinguishes two classes of the same concept | `RdfFileImporter` (vs `PluginImporter`), `RdfLinkedValueLookup` (vs `LinkedValueLookup.NONE`) |

### 0.2 Members and variables

| What it holds | Name | Never |
|---|---|---|
| An IRI as `String` | `…Iri` (`typeIri`, `predicateIri`, `entityIri`), `…Iris` for a collection | `uri`, `url`, `key`, `type`, `p`, `o` |
| An RDF4J `IRI` naming a **named graph** | `…Graph` (`internalGraph`, `metadataGraph`, `dataSourceGraph`); helper methods returning one keep the `…Ctx()` suffix (`metadataGraphCtx()`) | `ctx`, `ctxMeta`, `CTX_INTERNAL` (local in capitals) |
| The subject describing a data source in the metadata graph | `…Descriptor` (`dataSourceDescriptor`); helper `dataSourceDescriptorIri(shortName)` | `ds` |
| A data source's short name | `dataSourceShortName` (`…A` / `…B` for the two sides of a source pair) | `dataSource`, `source`, `sn`, `name`, `graphName` |
| A project's name | `projectName` | `project`, `name`, `f`, `p` |
| An open project (the DTO) | `openProject` | `currentProject`, `dto`, `info` |
| A data source kind (internal / external) | `dataSourceKind` / `kind` of type `DataSourceKind`; the stored literal `storedKind` | `type`, `source` |
| An entity's name (`rico:name`, `rdfs:label`, `dcterms:title`, `foaf:name`) | `name`; with fallback (any literal, then the IRI) `displayName` | `label` (kept only for `rdfs:label` itself and for UI labels such as `Importer.label()`), `bestLabel` |
| A namespace | `namespace`; with its trailing `#`/`/` removed `normalizedNamespace`; as written in `configuration.json` `namespaceKey` | `prefix`, `namespacePrefix`, `ns` |
| A CURIE prefix → namespace map | `namespaceByPrefix` | `prefixes`, `PREFIX`, `pfx`, `base` |
| The IRI prefix of a project | `iriPrefix` / `projectIriPrefix` | `prefix` alone |
| A map | `<value>By<Key>` (`entityProfileByIri`, `graphIriByDataSourceShortName`) | `byName`, `cache`, `map`, `index` |
| A count, a size | `…Count` (`subjectCount`, `importedTripleCount`) | `subjects`, `count` alone for one of several counts |
| A boolean | `is…`, `has…`, `are…`, `was…`, `can…` | `iri`, `functional`, `plugin`, `full`, `compact`, `local()` |
| A duration | with its unit: `…InMilliseconds`, `…Seconds`, `deadlineMillis` | `started`, `deadline` |
| A cache | `cached<Content>` + `cached<Key>` | `cache`, `cached`, `c` |
| An agent's identifier | `agentId` (glossary *Agent*) | `provider` |
| Request body parameter | `request`, or what it is (`questionTranslationRequest`) | `req` |
| A JSON mapper constant | `JSON_MAPPER` | `JSON`, `MAPPER`, `mapper` |
| The RDF4J value factory | `VALUE_FACTORY` (static) | `vf`, `VF` |
| A logger | `LOGGER` | `log`, `LOG` |
| Connection, statements | `connection`, `statements` / `statement`, `queryResult`, `bindingSet` | `conn`, `st`, `stmts`, `res`, `r`, `bs` |
| Loop variable, lambda parameter | the element's name (`link`, `profile`, `typeGroup`) | one letter, except `i`/`j` indexes and a one-line lambda whose type is obvious (`l -> l.id`) |

One name, one meaning **in the whole backend**: `ctx` is no longer used (it meant a named graph, a
domain class, a comparison context and a per-request context); `prefix` only for a CURIE prefix
(`iriPrefix` for a project, `namespace` for a namespace); `type` only for an `rdf:type` class;
`key` only for a composed map key (`sourcePairKey`, `nodePairKey`), never for an IRI, a UUID or
a concept name; `label` never for an entity's name.

### 0.3 Methods

| Kind | Rule | Examples |
|---|---|---|
| Reads without side effect | `get…` for one thing that must exist (throws `NotFoundException`), `find…` returns `Optional`/null, `list…` for a collection, `…Of(x)` for a derived value | `getEntity`, `findLinkById`, `listDataSources`, `localNameOf` |
| Writes | a verb saying the effect: `create…`, `replace…`, `delete…`, `write…`, `record…`, `apply…` | `writeProjectProperties`, `recordQuestionRun` |
| Conversion | `to<Target>` | `toEntitySummaryDto`, `toMatchLinkDto` |
| Checks that throw | `require…` / `validate…` / `check…` | `requireOpenProjectName` |
| Overloads | only when the two do the same thing on two representations of the same input (`getEntity(String)` / `getEntity(IRI)`); otherwise two names | `entryOf(iri)` vs `buildEntry(model, …)` |
| Event listeners | `on<Event>` | `onProjectDataChanged`, `onProjectOpened` |

---

## 1. Why the current names mislead (the conflations to undo)

Each row is a place where **one name holds two different things**, or where a name says
something else than what it holds. These are renamed one occurrence at a time, reading each use
(never with a blind search-and-replace), because the new names differ by occurrence.

| Current name | Where | What it suggests | What it really is | New names |
|---|---|---|---|---|
| `importer` | `DataSourceService.createExternalDataSource` | an `Importer` | an `ImporterRegistry.Resolution` (status + importer + raw value); in `importIntoSource` the same name holds the `Importer` itself, next to `resolution` | `importerResolution` / `importer` |
| `prefix` | `OntologyService.extractPrefix`, `getOntologySchema(namespacePrefix)`, `OntologySchemaExtractor` (`namespacePrefix`) | a CURIE prefix | a **namespace**, with its trailing `#`/`/` removed by `extractPrefix`, kept by the configuration key | `normalizedNamespaceOf(iri)`, `namespaceKey`, `normalizedNamespace` |
| `prefix` | `DataSourceService.importIntoSource` / `defaultBaseIri` | — | the **project IRI prefix** | `projectIriPrefix` |
| `prefix` | `DataSourceService.importFailure` | — | the **start of an error message** | `failureMessageStart` |
| `PREFIX`, `prefixes`, `base`, `pfx` | `RdfEntityService`, `Prefixes`, `NlPromptBuilder`, `RicoDigestService`, `UsageProfileService`, `MatchingService`, `MatchingConfigurationLoader` | — | seven CURIE prefix → namespace maps (and `UsageProfileService.prefixes` is the `Prefixes` **component** while `profile.prefixes` is a **map**) | `namespaceByPrefix` for every map; the component `namespacePrefixes` |
| namespace with/without separator | `OntologyService.normalizeNamespace` strips `#`/`/`; `Prefixes`, `NlPromptBuilder` (×2), `UsageProfileService` **add** `#` when missing; `Prefixes.namespaceOf` keeps it | one notion | three forms of a namespace, mixed — this is the cause of bug §10.1 | `namespaceKey` (as in `configuration.json`), `normalizedNamespace` (no trailing separator), `namespaceWithSeparator` (ends with `#` or `/`); helpers `normalizedNamespaceOf(iri)`, `namespaceWithSeparatorOf(namespaceKey)` |
| `ctx`, `CTX_…`, `…Ctx` | everywhere (RDF4J *context* = named graph); `OntologySchemaExtractor.domainCtx` / `allDomainContexts` / `PropertyContextKey`; `ComparisonContext ctx` in `scoring/`; `BuiltinAgent.Ctx` | a named graph | a named graph, **a domain class**, **a comparison context**, **a per-request translation context** | `…Graph` for graphs; `domainClass`, `PropertyAndDomainKey`; `comparisonContext`; `TranslationContext` |
| `type`, `types` | `DataSourceCatalog.DataSourceInfo.type()`; `MatchingService` / `MatchingEngine.types()` / `CandidateGenerator.types` | an `rdf:type` | the stored data source **kind** literal ("internal"/"external"); a **`TypeGroupResolver`** (elsewhere `types` is a set of type IRIs: `EntityProfile.types()`, `EntityNodeDto.types`) | `storedKind`; `typeGroupResolver`; `typeIris` |
| `label`, `bestLabel`, `labelOf`, `displayName`, `linkedEntityName` | `RdfEntityService`, `EntityProfile`, `EntityProfileLoader`, `NlQueryHistoryService`, `UsageProfileService` | `rdfs:label` | four different functions: name with fallback to any literal then the IRI (`bestLabel(conn, s)`), the same but null when the entity does not exist (public `bestLabel(IRI)`), name or `""` (`linkedEntityName`), name or null (`labelOf`), name or IRI (`EntityProfile.displayName`) | `displayNameOf(connection, entity)`, `displayNameOfExistingEntity(entityIri)`, `nameOrEmptyOf(connection, entity)`, `nameOf(profile)`, `EntityProfile.nameOrIri()` (§4.3, §4.7) |
| `LABEL_PREDICATES` | `RdfEntityService` | the `rdfs:label` family | the predicates of the glossary's **Name** | `NAME_PREDICATES` |
| `iriFromKey(String entityIri, String key)` | `RdfEntityService` | builds an entity IRI from the entity IRI and a key | the **first argument is a type IRI or CURIE**, the second a **UUID** | `mintEntityIri(typeIriOrCurie, entityUuid)`; local `entityKey` → `entityUuid` |
| `key` | `MatchingConcept.key()` | a map key | the **concept name** (the key of `concepts` in the configuration file, the value of `requiredConcepts` and of `ConceptEvidenceDto.concept`) | `conceptName()` |
| `graphName` | `FileImportService.importTurtle(…, String graphName)` | a graph | a **data source short name** (and the only caller passes `""`) | removed: `importTurtleIntoInternalDataSource(turtleStream, baseIri)` (§4.2) |
| `project`, `f` | `MatchingService`, `IdenticalIriFinder`, `MatchingPreviewService`, `MatchingVocabularyService`, `DataSourceService.defaultBaseIri`; `NlQueryHistoryService` (`String f = currentProject()`) | a project object; a file | a **project name** | `projectName` |
| `dataSource` | `EntityNode.dataSource()`, `DataSourcePair`, `EntityProfiles.dataSource()`, `MatchingService.listLinks(dataSourceA…)`, `comparePair`, `searchEntities`, `removeOrphanedLinks` | a data source | its **short name** (the DTOs already say `dataSourceShortName`) | `dataSourceShortName`, `…A` / `…B` |
| `first()` / `second()` | `DataSourcePair`, `MatchingEngine.run(…, first, second)`, `CandidateGenerator` | — | the sides **A** and **B** of the source pair (canonical order), which the DTOs and `MatchLink.entityA/B` call A and B | `dataSourceShortNameA()` / `…B()`, `profilesOfSourceA` / `…B` |
| `rejected` | `MatchClusters.mergeViolations(a, b, rejected, ignoredLinkId)` | the rejected links | **any** links: `MatchingService` passes `file.links` (all of them); the method keeps the REJECTED ones | `invariantViolationsOfLinking(nodeA, nodeB, links, ignoredRejectedLinkId)` |
| `provider` | `ApiKeyStore`, `NlQueryService.deleteKey`, `LlmProvider` and its classes | an SDK provider | an **agent** (the DTOs already say `agentId`) | `agentId`; `LlmProvider` → `LlmAgent` (§3) |
| `entry(…)` | `RicoDigestService.entry(iri)` (lookup) and `entry(model, iri, kind, prefixes)` (builder) | one method | a lookup and a builder | `entryOf(iri)` / `buildEntry(…)` |
| `resolve(…)` | `ValueResolver.resolve(profile, concept)` (cached list) and `resolve(value, concept)` (one value) | one method | two levels | `comparableValuesOf(profile, concept)` / `toComparableValue(value, concept)` |
| `Guard` | `NlQueryService.Guard` and `SparqlGuard` | the same check | a cancel / deadline / project-change check, and the validation of a generated query | `TranslationInterruptionCheck` / `SparqlGuard` |
| `currentConfiguration` / `effectiveConfiguration` | `MatchingConfigurationService` | two configurations | the same configuration as a **DTO** and **compiled** (`MatchingConfiguration`) | `currentConfigurationDto()` / `compiledCurrentConfiguration()`, record `CompiledMatchingConfiguration` |
| `subjects` (a `long`), `iri` (a `boolean`) | `UsageProfileService.PredicateUsage`, `ValueCount` | a collection; an IRI | a count; a flag | `subjectCount`, `isIri` |
| `queryType` | `SparqlGuard.check(…, queryType, …)` | — | the proposal kind SELECT / UPDATE (named `queryType` because the model's JSON says so) | parameter `proposalKind` (the JSON field of `ModelOutput` keeps `queryType`) |
| `Status`, `Resolution`, `Snapshot` | `ImporterRegistry` | generic | the result of resolving a stored importer value; the importer catalog | `ImporterResolutionStatus`, `ImporterResolution`, `ImporterCatalog` |
| `importedTripleCount` (meaning) | `FileImportService.importTurtle` | triples imported | the **size of the whole graph** after the import (bug §10.5): kept, the plan only names the local `targetGraphSizeAfterImport` so that the oddity is visible | |

---

## 2. Glossary changes (`GLOSSARY.md`, written when the plan is applied)

### 2.1 New concepts

| Term | Definition | Code |
|---|---|---|
| **Open project** | The single project whose store is open; every service works on it. | `ProjectContext`, `requireOpenProjectName()` |
| **Data source descriptor** | The subject `app:/datasource/<shortName>` of the metadata graph that describes a data source (short name, display name, kind, graph, path, importer…). | `dataSourceDescriptorIri(shortName)`, `internalDataSourceDescriptor` |
| **Data source kind** | Internal or external; stored as the literal `app:sourceType` "internal" / "external". Not a type. | `DataSourceKind`, `storedKind` |
| **Internal graph / data source graph** | The named graph of the internal data source / of one data source (`urn:datasource:<shortName>`). | `internalGraph`, `dataSourceGraphCtx(shortName)` |
| **RiC-O graph** | The named graph holding the RiC-O ontology file in every project. | `NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI` |
| **Same-as graph** | The named graph of the `owl:sameAs` triples derived from the data matching. | `NamedGraphs.SAME_AS_GRAPH_IRI`, `SameAsGraphWriter` |
| **Display name** (update of *Name*) | The name of an entity (*Name*), else any literal that is not a date, else its IRI: what lists show. | `displayNameOf` |
| **Namespace key / normalized namespace** | A namespace as written in `configuration.json` (with or without its trailing `#`/`/`), and the same without it, used to compare namespaces. | `namespaceKey`, `normalizedNamespaceOf` |
| **Namespace prefixes** | The CURIE prefix → namespace map used to write prompts, CURIEs and SPARQL `PREFIX` declarations. | `NamespacePrefixes`, `namespaceByPrefix` |
| **Property definition** | The definition of a property for one of its domains (one per property and domain), from an ontology file. | `OntologyPropertyDto`, `propertyDefinitions` |
| **Stored importer value / importer resolution** | The raw `app:sourceTool` literal, and what it resolves to: *Sync with an RDF file*, a plugin, or a missing plugin. | `storedImporterValue`, `ImporterResolution`, `ImporterResolutionStatus` |
| **Plugin unit** | One jar, or one subdirectory of jars, of a plugin directory: one class loader. | `ImporterPluginScanner.loadPluginUnit` |
| **Import parameters** | What a (re-)import uses: importer, importer options, base IRI, path or uploaded file; every one missing means "as recorded". | `ImportParameters` |
| **New-entity placeholder** | `<urn:fieldarchive:new:N>`, written by an agent for an entity to create; replaced by a minted IRI. | `NEW_ENTITY_PLACEHOLDER_PREFIX` |
| **Agent turn / tool call / agent tools** | One answer of an LLM: tool calls, a final answer, a refusal or a truncation; the read-only tools it may call (`search_entities`…). | `AgentTurn`, `ToolCall`, `AgentTools` |
| **Usage profile** | How the project's data records things, per type: predicates, counts, kinds of values, recurring values. The only way an agent knows ontologies other than RiC-O. | `UsageProfileService`, `UsageProfile` |
| **RiC-O digest** | The condensed text of RiC-O given to the agents and searched by `search_ontology`. | `RicoDigestService` |
| **History example** | A question history entry given to an agent as a worked example. | `selectExampleEntries` |
| **Entity node / node snapshot** | An IRI in one data source (`dataSource:iri`); its name and types as recorded in a link. | `EntityNode`, `EntityNodeDto` |
| **Entity profile** | An entity as the data matching reads it in one data source: types, name, values of the compared predicates. | `EntityProfile` |
| **Comparable value** | A value of a concept made comparable (text, date interval, number, linked entity). | `ComparableValue` |
| **Candidate pair / blocking key** | Two profiles to score under a type group; a key shared by the profiles that are worth comparing. | `CandidatePair`, `BlockingIndex` |
| **Exclusion** | Why a candidate pair is not proposed (identical IRI, rejected, invariant). | `ExclusionReason` |
| **Inference path / reconciliation** | The confirmed links and identical IRIs joining the two nodes of an inferred link; the maintenance of the inferred links after a change. | `MatchClusters.shortestPath`, `MatchReconciler` |
| **Compiled matching configuration** | The matching configuration with CURIEs expanded and defaults applied, used by the algorithm. | `CompiledMatchingConfiguration` |
| **Matching file** | `data_matching.json`: links, last run per source pair, date of the last revoked decision. | `MatchingFile`, `MatchingFileStore` |

### 2.2 Code names in existing entries

- *Name* → code `NAME_PREDICATES`; *Same as* → `SameAsDto`, *Same-as graph*.
- *Source pair* → code `SourcePair`, `sourcePairKey`.
- *Metadata graph* → `NamedGraphs.METADATA_GRAPH_IRI`; *Project property graph* → `projectPropertyGraphCtx` (unchanged).
- *Application configuration directory* → `ApplicationConfigurationDirectory`.
- *Backup* → `BackupService`; *Internal export* → `InternalDataSourceTurtleService`.
- *Agent* → `Agent`, `LlmAgent`, `ClaudeAgent`, `OpenAiAgent`, `LocalModelAgent`, `BuiltinAgent`.
- *Question history* → `QuestionHistoryService`; *Proposal* → `QuestionProposalDto`, `QuestionTranslationService`.

### 2.3 Section *Naming in the code*

Gets the subsection *Backend* with the tables of §0 (**already written**, see §0).

---

## 3. Packages, classes and files

### 3.1 Packages

| Current | New | Content / reason |
|---|---|---|
| `exceptions` (only `ImportException`) | merged into `exception` | two packages for the same thing (`CLAUDE.md` calls the old one "a parallel, older one") |
| `services.nlquery` | `services.question` | the DTOs already dropped the `Nl` prefix for the glossary's *Question*; the REST root `/nl-query`, `NlQueryController` and the frontend `nl-query-dialog` keep their names (§7) |
| `services.nlquery.llm` | `services.question.agent` | it holds `Agent`, `DirectAgent` and `ModelOutput`, not only LLM classes |
| `services.nlquery.builtin` | `services.question.agent.builtin` | the built-in agent is an agent |
| `services.matching.cluster` (`DataSourcePair`, `EntityNode`, `MatchClusters`) | `SourcePair` and `EntityNode` move to `services.matching`; `MatchClusters` stays in `cluster` | a source pair is not a cluster concept; it is used by every sub-package |
| `utils` | unchanged | |

### 3.2 Classes (file renamed with the class; every import and every mention in docs updated)

| Current | New | Note |
|---|---|---|
| `RdfBackApplication` | `FieldArchiveApplication` | the application is FieldArchive; test `RdfBackApplicationTests` → `FieldArchiveApplicationTests` (`CLAUDE.md` command, `README.md`) |
| `config.WebConfig` | `config.CorsConfig` | it only configures CORS |
| `core.RdfContexts` | `core.NamedGraphs` | constants `CTX_META` → `METADATA_GRAPH_IRI`, `CTX_ONTO_RICO` → `RICO_ONTOLOGY_GRAPH_IRI`, `CTX_MATCHING` → `SAME_AS_GRAPH_IRI`; its Javadoc ("the properties of the ProjectContext") is rewritten: the metadata graph describes the data sources and the ontology namespaces |
| `core.ProjectContext` | unchanged | members renamed (§4.1) |
| `exceptions.ImportException` | `exception.ImportException` | |
| `exception.InvalidConfigurationException` | `exception.InvalidMatchingConfigurationException` | only the matching configuration uses it; field `report` → `validationReport` |
| `utils.ProjectsDirectory` | `utils.ApplicationConfigurationDirectory` | glossary *Application configuration directory*; `getPublicPath()` → `projectsDirectory()` (§4.1) |
| `utils.TextNormalizer.Mapped` | `TextNormalizer.FoldedText` | a folded text that maps back to the original |
| `services.BuiltinOntologyService` | `services.RicoOntologyGraphService` | it only loads RiC-O into the RiC-O graph (and "built-in" means something else for importers and agents) |
| `services.FileExportService` + `services.FileImportService` | `services.BackupService` (`writeBackupZip`, `restoreBackupZip`) + `services.InternalDataSourceTurtleService` (`writeInternalDataSourceAsTurtle`, `importTurtleIntoInternalDataSource`, `importTurtleIntoGraph`) | split by glossary concept (*Backup*, *Internal export*), methods moved unchanged (§3.3). If the split is skipped: `ProjectExportService` / `ProjectImportService` |
| `services.importer.GraphReplacingSink` | `services.importer.SourceGraphInserter` | it does not replace anything (the caller clears the graph): it forces the source's graph and counts |
| `services.importer.ImporterRegistry.Status` / `.Resolution` / `.Snapshot` | `ImporterResolutionStatus` / `ImporterResolution` / `ImporterCatalog` (nested, same file) | the DTO is already `ImporterCatalogDto` |
| `services.importer.ImporterPluginScanner.ScanResult` | `PluginScanResult` | |
| `services.nlquery.NlQueryService` | `services.question.QuestionTranslationService` | glossary *Question*, *Proposal* |
| `services.nlquery.NlQueryHistoryService` | `services.question.QuestionHistoryService` | glossary *Question history*; nested `HistoryFile` → `QuestionHistoryFile` |
| `services.nlquery.NlPromptBuilder` | `services.question.AgentPromptBuilder` | record `Prompt` → `AgentPrompt` |
| `services.nlquery.NlQueryTools` | `services.question.AgentTools` | record `Outcome` → `ToolCallOutcome` |
| `services.nlquery.Prefixes` | `services.question.NamespacePrefixes` | glossary *Namespace prefixes* |
| `services.nlquery.SchemaValidator` | `services.question.JsonSchemaSubsetValidator` | it is not an ontology schema |
| `services.nlquery.SparqlGuard.Result` / `.GuardException` | `SparqlGuard.CheckedSparql` / `SparqlGuard.SparqlGuardException` | |
| `services.nlquery.RicoDigestService.Entry` / `.Kind` / `.Digest` | `RicoTermEntry` / `RicoTermKind` / `RicoDigest` (nested) | |
| `services.nlquery.UsageProfileService.Profile` / `TypeUsage` / `PredicateUsage` / `ValueCount` | `UsageProfile` / `TypeUsage` / `PredicateUsage` / `RecurringValue` (nested) | |
| `services.nlquery.llm.LlmProvider` | `services.question.agent.LlmAgent` | nested `Kind` → `AgentTurnKind`; `ContextBudget`, `ToolSpec`, `AgentRequest`, `ToolCall`, `ToolResult`, `AgentTurn`, `AgentSession` unchanged |
| `services.nlquery.llm.ClaudeProvider` / `OpenAiProvider` / `LocalProvider` | `ClaudeAgent` / `OpenAiAgent` / `LocalModelAgent` | |
| `services.nlquery.llm.ModelOutput` | `services.question.agent.AgentAnswer` | **fields unchanged** (they mirror `output-schema.json`); nested `NewEntity`, `EncodingOption` unchanged |
| `services.nlquery.llm.DirectAgent.DirectAnswer` | `DirectAgent.DirectAgentAnswer` | components `output` → `agentAnswer`, `examples` → `exampleQuestions` |
| `services.nlquery.builtin.BuiltinAgent.Ctx` / `Stop` / `Shape` | `TranslationContext` / `StopWithAnswer` / `QuestionShape` | |
| `services.matching.MatchStore` | `services.matching.MatchingFileStore` | it reads and writes the *matching file* |
| `services.matching.DataSourceCatalog` | `services.matching.DataSourceDescriptorReader` | it reads the data source descriptors for the matching; "catalog" made it look like a second `DataSourceService`. Record `DataSourceInfo(shortName, longName, type, graph, lastChange)` → `DataSourceDescriptor(shortName, displayName, storedKind, graphIri, lastChangedAt)` |
| `services.matching.MatchReconciler.Result` | `ReconciliationResult` | components `added`, `removed`, `changed` → `inferredLinksAddedOrPromoted`, `inferredLinksRemoved`, `isMatchingFileChanged` |
| `services.matching.MatchingEngine.Result` | `MatchingEngineResult` | components `proposals`, `scores` → `proposals`, `allScoredPairs`, `summary` |
| `services.matching.MatchingService.LinkFlags` / `Mutation` / `LinkDtoCopy` | `MatchLinkDtoFactory` / `LinkChange` / (deleted: its `toDto` becomes `MatchLinkDto.copyOf(MatchLink)`) | |
| `services.matching.cluster.DataSourcePair` | `services.matching.SourcePair` | glossary *Source pair*; components `first`, `second` → `dataSourceShortNameA`, `dataSourceShortNameB` |
| `services.matching.cluster.EntityNode` | `services.matching.EntityNode` | component `dataSource` → `dataSourceShortName` |
| `services.matching.cluster.MatchClusters.Step` / `Edge` | `PathStep` / `ClusterEdge` | |
| `services.matching.candidate.MatchingExclusions.Reason` | `ExclusionReason` | |
| `services.matching.config.MatchingConfiguration` | `CompiledMatchingConfiguration` | vs `MatchingConfigurationDto` |
| `services.matching.config.MatchingConfigurationValidator.DataContext` | `ProjectVocabulary` | what the data says (defined/used types, used predicates, group ids referenced by links) |
| `services.matching.scoring.MultiValueComparison.Best` | `BestValuePair` | |
| `services.matching.scoring.PairScore.Outcome` | `PairScoreOutcome` | |
| `services.matching.scoring.ComparableValue.Kind` | `ComparableValueKind` | |
| `dtos.DataTypeCategory` | `dtos.DatatypeCategory` | the field is already `datatypeCategory` (the JSON values are unchanged) |
| `dtos.matching.ValidationReportDto.Issue` | `ValidationIssueDto` (nested) | |

Unchanged on purpose: `RdfEntityService` (decision of `components-naming.md`), `OntologyService`,
`OntologySchemaExtractor`, `DataSourceService`, `ProjectService`, `SparqlService`,
`InternalDataBookkeeping`, `ApiKeyStore`, `RicoDigestService`, `UsageProfileService`,
`BuiltinAgent`, `DirectAgent`, `Agent`, the importer classes not listed, the matching
algorithm classes not listed, every controller class.

### 3.3 Methods moved (behaviour-neutral, optional)

- `FileExportService.exportBackup` and `FileImportService.importBackup` → `BackupService`;
  `exportInternalDataSource`, `importTurtle` (both) → `InternalDataSourceTurtleService` (§3.2).
- `MatchingService.LinkDtoCopy.toDto` → `MatchLinkDto.copyOf(MatchLink)`.
- `MatchingPreviewService.node(profile)` and `MatchingService.snapshot(profile)` (identical) →
  one `EntityProfile.toNodeSnapshot()`.
- The `projectsDirectory.getPublicPath().resolve(name)[.resolve("store")]` expression, repeated about a
  dozen times, → `ApplicationConfigurationDirectory.projectDirectoryOf(projectName)` /
  `projectStoreDirectoryOf(projectName)`; `ApiKeyStore`'s `getPublicPath().getParent().resolve("settings")`
  → `settingsDirectory()`; `ImporterRegistry.defaultUserDirectory()` reads `FIELD_ARCHIVE_DATA`
  itself → `userPluginDirectory()` (same value; the registry's constructor keeps accepting a path
  for the tests).

---

## 4. Members, parameters and locals, package by package

Format: `old` → `new`. Locals of one letter or abbreviations not listed (`conn`, `st`, `stmts`,
`r`, `bs`, `q`, `e` for an element, `l`, `p`, `s`, `v`, `o`, `vf`…) follow §0.2 everywhere; the
tables list them only when their meaning is not obvious from §0.2.

### 4.1 `core`, `config`, `exception`, `utils`, application

| Class | Change |
|---|---|
| `FieldArchiveApplication` | local `dataPath` → `applicationConfigurationDirectory`, `projectsPath` → `projectsDirectory` |
| `CorsConfig` | — |
| `ProjectContext` | `set(repo, name)` → `setOpenProject(repository, projectName)`; `getRepository()` → `getOpenProjectRepository()`; `getProjectName()` → `getOpenProjectName()`; `isOpen()` → `isProjectOpen()`; `close()` → `closeOpenProject()`; fields `repository`, `projectName` → `openProjectRepository`, `openProjectName` |
| `NamedGraphs` (was `RdfContexts`) | see §3.2 |
| `RdfNamespaces` | `APP` → `APP_NAMESPACE`, `RICO` → `RICO_NAMESPACE` (French comment translated with the line) |
| `ProjectDataChangedEvent`, `ProjectOpenedEvent` | — |
| `ApiExceptionHandler` | handler methods `badRequest`… → `toBadRequestProblem`, `toNotFoundProblem`, `toConflictProblem`, `toServerErrorProblem`, `toInvalidMatchingConfigurationProblem`; parameter `ex` → `exception`; local `problem` → `problemDetail` |
| `BadRequestException`, `NotFoundException` | constructor parameter `msg` → `message` |
| `ImportException` | — |
| `ProjectJsonFile` | `MAPPER` → `JSON_MAPPER`; `type` → `valueClass`; `emptyValue` → `emptyValueSupplier`; `fileOf(projectName)` → `filePathOf(projectName)`; `lastWarning` (field and method) → `lastUnreadableFileWarning`; locals `aside` → `setAsidePath`, `tmp` → `temporaryPath`, `f` → `filePath`; `rawContent` / `restore` → deleted if §9 is applied (no caller), else `rawBytesOrNull` / `restoreFromBackup` |
| `ApplicationConfigurationDirectory` (was `ProjectsDirectory`) | `getPublicPath()` → `projectsDirectory()`; local `dataPath` → `applicationConfigurationDirectory`; new helpers of §3.3 |
| `StringSimilarity` | `normalize(s)` → `normalizeForMatching(text)` (distinct from `TextNormalizer.fold`, which keeps punctuation); `indelRatio(a, b)`, `tokenSortRatio(a, b)` unchanged (`a`/`b` are the two compared strings); `sortedTokens(s)` → `sortedTokensOf(text)`; local `ca` → `characterOfA`; `longestCommonSubsequence` unchanged |
| `TextNormalizer` | `fold(s)` → `fold(text)`; `tokens` → `foldedTokens`; `contentWords` → `foldedContentWords`; `jaccard` → `jaccardSimilarity`; `similarity` → `levenshteinSimilarity`; `levenshtein` → `levenshteinDistance`; `Mapped` → `FoldedText` (`original` → `originalText`, `folded` → `foldedText`, `origStart` → `originalIndexOfFoldedCharacter`, `original(start, end)` → `originalSubstring(foldedStart, foldedEnd)`, `of` → `of`); locals `inter` → `intersection`, `prev`/`cur`/`tmp` → `previousRow`/`currentRow`/`swappedRow` |
| `CsvFileHandler` | deleted (§9); else unchanged |

### 4.2 Controllers (paths unchanged, §5.1)

| Controller | Change |
|---|---|
| `DataSourceController` | `JSON` → `JSON_MAPPER`; `new DataSourceService.ImportRequest(…)` → `new ImportParameters(…)` |
| `EntityController` | field `service` → `rdfEntityService`; calls follow §4.3 |
| `ImporterController` | field `registry` → `importerRegistry`; `list()` → `listImporters()`; `toDto(Snapshot)` / `toDto(Importer)` → `toImporterCatalogDto` / `toImporterDto`; `string(Path)` → `absolutePathOrNull`; lambdas `p`, `i`, `o` → `pluginProblem`, `importer`, `option` |
| `MatchingConfigurationController` | `get` → `getMatchingConfiguration`; `getDefault` → `getDefaultMatchingConfiguration`; `save` → `saveMatchingConfiguration`; `reset` → `resetMatchingConfigurationToDefault`; `validate` → `validateMatchingConfiguration`; `coverage` → `computeTypeGroupCoverage`; `preview` → `previewMatching`; `export` → `exportMatchingConfiguration`; local `dto` → `parsedConfiguration`; calls follow §4.7 |
| `MatchingController` | field `service` → `matchingService`; `overview` → `getMatchingOverview`; `run` → `runMatching`; `action` → `applyLinkAction`; `bulkAction` → `applyLinkActionToLinks`; `note` → `updateLinkNote`; `createManual` → `createManualLink`; `comparePair`, `searchMatchableEntities`, `getClusters`, `getLinks`, `removeOrphanedLinks` unchanged; path variable `{id}` → `{linkId}` (§5.1); indentation of `getLinks`' parameters fixed |
| `NlQueryController` | field `service` → `questionTranslationService`, `historyService` → `questionHistoryService`; calls follow §4.6 |
| `OntologyController` | — |
| `ProjectController` | `listProjectsWithDetails` → `listProjects` (**after** deleting the dead `ProjectService.listProjects()`, §9); calls follow §4.3 |
| `SparqlController` | field `service` → `sparqlService`, `historyService` → `questionHistoryService`; locals `rows` → `resultRows`, `entitiesBefore` → `mentionedEntitiesBeforeUpdate`; the literals `"SELECT"` / `"UPDATE"` → the enum of §5.2 if applied |

### 4.3 `services` (root)

**`ProjectService`**

| Current | New |
|---|---|
| fields `dsService`, `events` | `dataSourceService`, `applicationEventPublisher` (the same two renames in **every** service: `dsService` and `events` are used in 10 classes) |
| `TYPE_PROJECT`, `PROP_PREFIX` | `TYPE_PROJECT` kept; `PROP_PREFIX` → helper `pPrefix()` (the convention of `CLAUDE.md`, like `DataSourceService`) |
| `projectSubjectIri(projectName, vf)` | `projectIri(projectName, valueFactory)` |
| `initEmptyProjectRepository(name)` | `createAndOpenEmptyProjectStore(projectName)` (used by the backup restore only) |
| `createRepository(projectName)` | `createProjectStoreRepository(projectName)`; local `dir` → `storeDirectory` |
| `createProject(name, description, prefix)`, `openProject(…)` | parameters `projectName`, `description`, `iriPrefix`; locals `repo` → `repository`, `dataSourceCreationRequest` → `internalDataSourceCreationRequest` |
| `upsertProjectMetadata` | `writeProjectProperties` (glossary *Project property graph*; "metadata" is the other graph); locals `project` → `projectIri`, `now` → `nowDateTime`, `today` → `todayDate`, `hasCreated` → `hasCreationDate` |
| `updateProject(oldName, newName, newDescription)` | `(currentProjectName, newProjectName, newDescription)`; locals `oldPath` / `newPath` → `currentProjectDirectory` / `newProjectDirectory`, `newProject` → `newProjectIri` |
| `moveProjectPropertyGraph(conn, oldName, newName)` | parameters `currentProjectName`, `newProjectName`; locals `oldProject` → `currentProjectIri`… |
| `readCurrentProject()` | `getOpenProject()` (also in `DataSourceService`, `RdfEntityService`, `FileExportService`, `FileImportService`, `ProjectController`); body: `st` → `statements` |
| `listProjectsWithDetails()` | `listProjects()` (after §9); locals `projectsDir` → `projectsDirectory`, `dirs` → `projectDirectories`, `info` → `project`, `tempRepo` → `closedProjectRepository`, `storeDir` → `storeDirectory` |
| `readMetadataFromRepo(repo, projectName, info)` | `readProjectProperties(repository, projectName, project)` |
| `getStringValue(conn, subject, predicate, graph)` | `readFirstObjectAsString(connection, subject, predicate, graph)` |
| `getCurrentProjectName()`, `listProjects()` (names only) | deleted (§9: no caller) |

**`DataSourceService`**

| Current | New |
|---|---|
| `vf` (static) | `VALUE_FACTORY` |
| `metaCtx()` | `metadataGraphCtx()` |
| `graphCtx(shortName)` | `dataSourceGraphCtx(shortName)` |
| `dsIri(shortName)` | `dataSourceDescriptorIri(shortName)` (and the convention bullet of `CLAUDE.md`) |
| `pShortName()`… `pLastImport()` | unchanged (named after the stored RDF terms), made `static` so that `internalDataSourceDescriptor` stops re-creating `app:sourceType` |
| fields `importers`, `events`, `JSON` | `importerRegistry`, `applicationEventPublisher`, `JSON_MAPPER` |
| `publishDataChanged()` | `publishProjectDataChangedEvent()` |
| `validateShortName` | `validateDataSourceShortName` |
| locals `ctxMeta`, `ds`, `ctxGraph`, `req`, `out`, `stmts`, `st` (in every method) | `metadataGraph`, `dataSourceDescriptor`, `dataSourceGraph`, `request`, `dataSources`, `statements`, `statement` |
| `getLiteral(conn, subject, predicate, ctx)` / `getIri(…)` | `readLiteralValue(connection, subject, predicate, graph)` / `readIriValue(…)` |
| `readOne(conn, ds, ctxMeta)` | `readDataSourceDto(connection, dataSourceDescriptor, metadataGraph)`; local `editable` → `storedEditable` |
| `removeSource(conn, ds, ctxGraph, ctxMeta)` | `removeDataSourceAndGraph(…)` |
| `createExternalDataSource(req, file)` | `(request, uploadedRdfFile)`; local `importer` → **`importerResolution`** (§1) |
| `ImportRequest(importer, options, baseIri, location, upload)` (nested record) | `ImportParameters(importerId, importerOptions, importBaseIri, sourceLocation, uploadedRdfFile)` (not a `…Request`: it is no HTTP body) |
| `importIntoSource(shortName, req)` | `importIntoExternalDataSource(dataSourceShortName, importParameters)`; `synchronizeExternalDataSource` (public, called by the controller) delegates to it as today |
| locals of `importIntoSource`: `storedImporter`, `resolution`, `plugin`, `upload`, `givenLocation`, `location`, `settings`, `prefix`, `userDir`, `in` | `storedImporterValue`, `importerResolution`, `isPluginImporter`, `uploadedRdfFile`, `requestedSourceLocation`, `sourceLocation`, `importSettings`, **`projectIriPrefix`**, `userPluginDirectory`, `uploadStream` |
| `runImport(conn, ds, ctxGraph, ctxMeta, importer, plugin, input, settings, newLocation)` | `runImportTransaction(connection, dataSourceDescriptor, dataSourceGraph, metadataGraph, importer, isPluginImporter, importInput, importSettings, sourceLocationToRecord)`; locals `sink` → `sourceGraphInserter`, `collector` → `importWarningCollector`, `last` → `lastImport`, `now` → `importedAt` |
| `importFailure(e, importer, input)` | `toImportFailureException(failure, importer, importInput)`; locals `where` → `lineSuffix`, **`prefix` → `failureMessageStart`** |
| `requestedImporterId(requested, stored)` | `importerIdToStore(requestedImporterId, storedImporterValue)`; local `resolution` → `importerResolution` |
| `cleanOptions(options, importer)` | `importerOptionsWorthStoring(importerOptions, importer)`; locals `out`, `defaults`, `o` → `optionsToStore`, `defaultValueByOptionName`, `optionDescriptor` |
| `readOptions` / `writeOptions` | `readImporterOptions` / `writeImporterOptions` |
| `defaultBaseIri(shortName)` | `defaultImportBaseIri(dataSourceShortName)` (the DTO field is already `defaultImportBaseIri`); locals `prefix` → `projectIriPrefix`, `p` → `trimmedProjectIriPrefix`, `project` → `sanitizedProjectName` |
| `replaceLiteral(conn, ds, predicate, value, ctxMeta)` | `replaceLiteralValue(…)` |
| `toJson`, `readJson` (×2) | unchanged |
| `getShortNameByGraph(graphIri)` | `dataSourceShortNameOfGraph(graphIri)` |
| `getGraphIri(shortName)` | `dataSourceGraphIri(dataSourceShortName)` |
| `typeExternalDataSource()` | moved next to `typeInternalDataSource()` |

**`RdfEntityService`** (class name kept)

| Current | New |
|---|---|
| `vf`, `dsService`, `bookkeeping`, `events` | `VALUE_FACTORY`, `dataSourceService`, `internalDataBookkeeping`, `applicationEventPublisher` |
| `LABEL_PREDICATES` | `NAME_PREDICATES` (also in `EntityProfileLoader`, `RdfLinkedValueLookup`, `NlPromptBuilder`, `BuiltinAgent`, `CLAUDE.md`) |
| `PREFIX` | `NAMESPACE_BY_CURIE_PREFIX` (note §10.13: its RiC-O prefix is `ric`, not `rico`) |
| `expand(iriOrCurie)` | `expandCurieToIri(iriOrCurie)`; locals `s`, `idx`, `p`, `local`, `ns` → `trimmed`, `colonIndex`, `curiePrefix`, `localName`, `namespace` |
| `iriFromKey(entityIri, key)` | **`mintEntityIri(typeIriOrCurie, entityUuid)`** (§1); locals `typeIri`, `entityTypeName`, `currentProject` → `typeIri`, `typeLocalName`, `openProject` |
| `mintIri(typeIri)` (public) | `mintNewEntityIri(typeIri)` |
| `internalCtx()` | `internalGraph()`; every local `CTX_INTERNAL` → `internalGraph` |
| `isInternalEntity` | unchanged |
| `readTypes(conn, subject)` / `typesOf(subject)` | `readTypeIris(connection, entity)` / `typeIrisOf(entity)` |
| `bestLabel(conn, subject)` (private, fallback any non-date literal then IRI) | **`displayNameOf(connection, entity)`** |
| `bestLabel(subject)` (public, null when absent) | **`displayNameOfExistingEntity(entity)`** |
| `linkedEntityName(conn, subject)` (name or `""`) | **`nameOrEmptyOf(connection, entity)`** |
| `getModificationDate` / `getCreationDate` | `readModifiedAt` / `readCreatedAt` |
| `create(req)` | `createEntity(request)`; locals `t` → `entityType`, `entityKey` → `entityUuid`, `subject` → `entity`, `createdPredicate` / `createdLiteral` → `dctermsCreated` / `createdAt` |
| `addType(conn, subject, type)` | `addInternalType(connection, entity, typeIriOrCurie)` |
| `addProperty(conn, subject, p)` / `addValue(conn, subject, pred, ctx, valueKind, v)` | `addPropertyValues(connection, entity, property)` / `addValue(connection, entity, predicate, graph, valueKind, value)`; locals `obj`, `lit`, `dt` → `objectIri`, `literal`, `datatypeIri` |
| `listByTypes(typeCuriesOrIris, includeSubtypes)` | `listEntitySummariesOfTypes(typeIrisOrCuries, includeSubtypes)`; locals `candidateTypes` → `typeIrisToList`, `seedIri` / `seeds` → `requestedTypeIri` / `typeIriWithSubtypes`, `bySubject` → `entitySummaryByEntity`, `matchedTypesBySubject` → `matchedTypeIrisByEntity`, `internal` → `isInternal`, `dto` → `entitySummary` |
| `listWithoutType()` | `listUntypedEntitySummaries()` (the summary building shared with the method above → `toEntitySummaryDto(connection, entity)`, optional) |
| `getByIri(String)` / `getByIri(IRI)` | `getEntity(String entityIri)` / `getEntity(IRI entity)`; locals `dto` → `entityDto`, `byPredicate` → `propertyByPredicateIri`, `shortNameCache` → `dataSourceShortNameByGraph`, `typesByKey` → `entityTypeByTypeIriAndKind`, `key` → `typeIriAndKindKey`, `ctxMatching` → `sameAsGraph`, `pred` / `obj` / `ctx` → `predicate` / `object` / `graph`, `fromInternal` → `isFromInternalGraph`, `source` → `dataSourceKind`, `shortName` → `dataSourceShortName`, `predKey` → `predicateIri`, `p` / `newP` / `v` → `property` / `newProperty` / `value`, `t` → `entityType` |
| `sameAs(conn, other, shortNameCache)` | `toSameAsDto(connection, sameAsEntity, dataSourceShortNameByGraph)`; locals `s`, `g`, `gi`, `name` → `sameAsDto`, `graph`, `graphIri`, `dataSourceShortName` |
| `replaceInternalPart(entityIri, req)` | `replaceInternalPartOfEntity(entityIri, request)`; locals as above, `type` → `typeIri`, `modifiedPredicate` / `modifiedLiteral` → `dctermsModified` / `modifiedAt` |
| `deleteFromInternalSource(entityIri)` | `deleteEntityFromInternalSource(entityIri)` |
| `exists(subject)` | `entityExists(entity)` |
| `searchByLabel(text, typeIri, limit)` | `searchEntitiesByName(searchText, typeIriOrCurie, limit)`; locals `queryWords` → `searchWords`, `foldedQuery` → `foldedSearchText`, `values` → `namePredicatesValuesClause`, `types` → `typeIrisValuesClause`, `bestScore` → `bestNameMatchScoreByEntity`, `bestLabelOf` → `bestMatchingNameByEntity`, `ranked` → `entitiesBestFirst`, `internal` → `internalGraph`, `m` → `candidateEntity` |
| `matchOf(subject)` | `candidateEntityOf(entity)` |
| `labelScore(foldedQuery, queryWords, label)` | `nameMatchScore(foldedSearchText, searchWords, name)`; locals `labelWords` → `nameWords`, `q`/`w`/`best`/`sum` → `searchWord`/`nameWord`/`bestWordSimilarity`/`similaritySum` |

**`OntologyService`**

| Current | New |
|---|---|
| `log` | `LOGGER` |
| `ontologyConfig` (the parsed `configuration.json`) | `ontologiesParameters` (glossary *OntologiesParameters*) |
| `loadConfig()` | `loadOntologiesParameters()`; locals `mapper`, `is` → `jsonMapper`, `parametersStream` |
| `extractPrefix(uri)` | **`normalizedNamespaceOf(iri)`** (it strips the separator, §1) |
| `extractType(uri)` | `localNameOf(iri)` (see §10.13 for the other copies) |
| `normalizeNamespace(ns)` | `normalizedNamespace(namespaceKey)` |
| `getConfiguredOntologies()` | `getOntologyParametersByNamespaceKey()` (callers: `NlPromptBuilder`, `Prefixes`, `UsageProfileService`, `MatchingVocabularyService`; loop variables `(ns, data)` → `(namespaceKey, ontologyParameters)`) |
| `configuredValues(section)` | `configuredSectionValues(configurationSection)` |
| `configuredValuesOrNullWhenAbsent` | unchanged |
| `extractConfiguredIris` / `extractConfiguredNames` | `configuredIrisOf(ontologyParameters, sectionKey)` / `configuredLocalNamesOf(…)` |
| `getOntologySchema(namespacePrefix)` | `getOntologySchema(namespaceKey)` — the parameter is a key of `configuration.json`; lambda `p` → `uncachedNamespaceKey`; local `ontologyData` → `ontologyParameters`, `file` → `ontologyFile` |
| `schemaCache` | `ontologySchemaByNamespaceKey` |
| `preloadSchemas()` | `preloadOntologySchemas()` |
| `descendantsIndex`, `buildDescendantsIndex()` | `directSubclassIrisBySuperclassIri`, `buildDirectSubclassIndex()`; locals `prefix` → `namespaceKey`, `hierarchy` → `superclassIrisByClassIri`, `child`/`supers`/`sup` → `classIri`/`superclassIris`/`superclassIri` |
| `expandWithSubtypes(typeIri)` | `typeIriAndSubtypeIris(typeIri)` (also the parameter name of the `Function` in `MatchingEngine`, `TypeGroupResolver`) |
| `getPropertyDefinitionByIri(propertyUri)` | `getPropertyDefinition(propertyIri)`; local `namespace` → `normalizedNamespace` (its call to `getOntologySchema` with a normalized namespace instead of a key is bug §10.1, kept) |
| `getOntologyCatalog()` | unchanged; locals `query`, `types`, `grouped`, `ontologies`, `t`, `u` → `usedTypesQuery`, `usedTypeIris`, `usedTypeIrisByNormalizedNamespace`, `ontologyParametersByNamespaceKey`, `typeIri`, `usedTypeIri` |
| `parseOntologyModel(classpathFile, namespace)` | parameter `namespace` → `namespaceKey`; two Javadoc blocks on it, merge them |
| `owlXmlHint`, `metaCtx()`, `ontologyType()`, `requireProjectOpen()`, `loadDefinedTypesFromFile`, the commented cache | `owlXmlHint` unchanged; the others deleted (§9: no caller) |

**`OntologySchemaExtractor`**

| Current | New |
|---|---|
| `VF` | `VALUE_FACTORY` |
| `extract(model, namespacePrefix)` | `extractOntologySchema(model, normalizedNamespace)` (and every `namespacePrefix` parameter) |
| locals `properties`, `hierarchy` | `propertyDefinitions`, `superclassIrisByClassIri` |
| `extractTypes`, `extractProperties` | unchanged |
| `extractHierarchy` | `extractSuperclassIrisByClassIri`; `subIri` / `superIri` → `classIri` / `superclassIri` |
| `PropertyContextKey(property, domainClass)` | `PropertyAndDomainKey(propertyIri, domainClass)` |
| `restrictionCardinalities`, `restrictionRangeOverride` | `cardinalityByPropertyAndDomain`, `rangeOverrideByPropertyAndDomain` (also the parameters of `collectRestrictions`) |
| `globalRanges`, `globalRangeForDatatype` | `declaredRangeIris`, `firstDeclaredRangeIri` |
| `restrictionContexts`, `allDomainContexts`, `domainCtx`, `ctxKey` | **`restrictionKeysOfProperty`, `domainClassesOfProperty`, `domainClass`, `propertyAndDomainKey`** |
| `effectiveRanges`, `rangeDtos`, `dto` | `effectiveRangeIris`, `rangeTypes`, `propertyDefinition` |
| `hostLinks`, `link`, `hostClass` | `subclassOrEquivalentStatements`, `statement`, `restrictedClass` |
| `applyCardinality(…, isMin)` | `applyMinimumOrMaximumCardinality(…, isMinimum)` |
| `applyDatatypeInfo(dto, range)`; local `uri` | `applyDatatype(propertyDefinition, datatypeIri)`; `datatypeIri` |
| `XSD_CATEGORY_MAP`, `buildXsdMap`, `put`, `ln` | `DATATYPE_CATEGORY_BY_XSD_IRI`, `buildDatatypeCategoryByXsdIri`, `putDatatypeCategory`, `xsdLocalName` |
| `getFirstIri` / `getFirstResource` / `firstLabel` / `localName(uri)` | `firstIriObject` / `firstResourceObject` / `firstEnglishOrFrenchLabel` / `localNameOf(iri)` |
| commented `//result.sort(…)` | deleted |

**`InternalDataBookkeeping`**

| Current | New |
|---|---|
| `vf`, `DCTERMS_CREATED`, `DCTERMS_MODIFIED` | `VALUE_FACTORY`; the two constants kept (read by `SparqlGuard`, `UsageProfileService`) |
| `touchInternalDataSource(conn)` | `refreshInternalDataSourceModifiedDate(connection)`; locals `ctxMeta`, `ds` → `metadataGraph`, `internalDataSourceDescriptor` |
| `afterUpdate(conn, internalCtx, changedSubjects, existedBefore)` | `writeBookkeepingTriplesAfterSparqlUpdate(connection, internalGraph, changedSubjects, subjectsInInternalGraphBeforeUpdate)`; locals `s`, `existsNow` → `changedSubject`, `isStillInInternalGraph` |

**`SparqlService`**

| Current | New |
|---|---|
| `DEFAULT_SELECT_SECONDS` | `SPARQL_PAGE_SELECT_TIME_LIMIT_SECONDS` |
| `dsService`, `bookkeeping`, `events` | as above |
| `parse(sparql)` | `parseSparqlOperation(sparql)` (also in `SparqlGuard`, `NlQueryTools`) |
| `update(sparql)` | `runSparqlUpdate(sparql)`; locals `repo`, `internalCtx`, `listener`, `notifying`, `src`, `nsc`, `updateQuery`, `touched`, `before` → `repository`, `internalGraph`, `changedSubjectCollector`, `notifyingSailConnection`, `sailRepositoryConnection`, `sailConnection`, `sparqlUpdate`, `changedSubjectsSnapshot`, `connectionNotSeeingUpdate` |
| `select(sparql)`, `select(sparql, maxExecutionSeconds)` | `runSparqlSelect(…)`; locals `res`, `vars`, `b`, `v`, `out` → `queryResult`, `bindingNames`, `bindingSet`, `bindingName`, `resultRows` |

**`BackupService` and `InternalDataSourceTurtleService`** (were `FileExportService`, `FileImportService`)

| Current | New |
|---|---|
| `exportInternalDataSource(out)` | `writeInternalDataSourceAsTurtle(outputStream)`; local `ctxInternal` → `internalGraph`; the unused `projectName` local deleted |
| `exportBackup(zipOut)` | `writeBackupZip(outputStream)`; locals `zip`, `ctxInternal`, `ctxMeta`, `history`, `name`, `file` → `zipStream`, `internalGraph`, `metadataGraph`, `questionHistoryFile`, `matchingFileName`, `matchingFile` |
| `importTurtle(ttlStream, baseURI, graphName)` | **`importTurtleIntoInternalDataSource(turtleStream, baseIri)`** (§1: the only caller passes `""`); the unused `projectName` local deleted |
| `importTurtle(ttlStream, baseURI, ctxName)` | `importTurtleIntoGraph(turtleStream, baseIri, targetGraph)`; local `inserter` → `graphInserter` |
| `importBackup(zipStream)` | `restoreBackupZip(zipStream)`; locals `trigContent`, `historyContent`, `matchingFiles`, `slash`, `buffer`, `f` → `trigBytes`, `questionHistoryBytes`, `matchingFileBytesByFileName`, `lastSlashIndex`, `entryBytes`, `matchingFileEntry` |
| fields `dsService`, `events`, `builtinOntologyService` | `dataSourceService`, `applicationEventPublisher`, `ricoOntologyGraphService` |

**`RicoOntologyGraphService`** (was `BuiltinOntologyService`)

| Current | New |
|---|---|
| `metaCtx()`, `ricoCtx()`, `ontologyType()`, `ricoOntologyIri()` | `metadataGraphCtx()`, `ricoOntologyGraphCtx()`, `typeOntologyNamespace()`, `ricoNamespaceIri()` |
| `RICO_LABEL`, `RICO_RESOURCE_PATH` | unchanged |
| `ensureRicoLoaded()` | unchanged; locals `ctxMeta`, `ctxRico`, `rico`, `graphLoaded`, `metadataReady` → `metadataGraph`, `ricoOntologyGraph`, `ricoNamespace`, `isRicoGraphLoaded`, `isRicoDescriptorWritten` |
| `loadRicoGraphFromClasspath(conn, ctxRico)` | parameters `connection`, `ricoOntologyGraph` |
| `upsertRicoMetadata(…)` | `writeRicoOntologyDescriptor(…)` |

### 4.4 `services.importer`

| Class | Change |
|---|---|
| `SourceGraphInserter` (was `GraphReplacingSink`) | `count` / `count()` → `insertedStatementCount` / `insertedStatementCount()`; `inserter(conn, graph)` → `newInserterIntoGraph(connection, dataSourceGraph)` |
| `Importer` | `location()` → `pluginLocation()` (the DTO field is `pluginLocation`); `options()` → `optionDescriptors()`; `emit` unchanged |
| `ImporterOrigin` | — |
| `ImportInput(path, stream, fileName)` | `(path, uploadedStream, uploadedFileName)`; `label()` → `pathOrFileName()` (it fills `LastImportDto.inputPathOrFileName`) |
| `ImportSettings(baseIri, options)` | `(baseIri, importerOptions)` |
| `ImportWarningCollector` | `dropped` → `droppedWarningCount`; `root` → `rootLogger` |
| `PluginImporter` | `loader` / `loader()` → `pluginClassLoader`; `name` unchanged; local `directory` → `isDirectory`; `thread` / `previous` → `currentThread` / `previousContextClassLoader` |
| `PluginProblem(location, message, error)` | `(pluginLocation, message, isError)` (like `PluginProblemDto`) |
| `RdfFileImporter` | `formatFor(fileName)` → `rdfFormatForFileName(fileName)`; `base` → `baseIri`; `parse(parser, in, base)` → `parseStream(parser, inputStream, baseIri)` |
| `ImporterPluginScanner` | `parent` → `parentClassLoader`; `ScanResult(plugins, problems, loaders)` → `PluginScanResult(plugins, pluginProblems, pluginClassLoaders)`; `scan` unchanged; `units(directory, problems)` → `pluginUnitsOf(directory, pluginProblems)`; `load(unit, …)` → `loadPluginUnit(pluginUnit, …)`; `key(name)` → `nameKey(pluginName)`; locals `byName`, `found`, `same`, `p`, `replaced`, `jars`, `it`, `urls` → `pluginByNameKey`, `pluginsByNameKey`, `pluginsWithSameName`, `plugin`, `replacedPlugin`, `jarPaths`, `providerIterator`, `jarUrls`; `describe(e)` → `describeThrowable(throwable)`; `version(jars)` → `pluginVersionOf(jarPaths)`; `props` → `pomProperties` |
| `ImporterRegistry` | `LOG` → `LOGGER`; `DIRECTORY_NAME` → `PLUGIN_DIRECTORY_NAME`; `LEGACY_RDF_FILE` → `LEGACY_RDF_FILE_VALUE`; nested types §3.2 with components `ImporterResolution(status, importer, storedImporterValue)` (`rawValue` → `storedImporterValue`, `id()` → `importerIdToShow()`), `ImporterCatalog(importers, pluginProblems, bundledPluginDirectory, userPluginDirectory)`; fields `snapshot` → `importerCatalog`, `loaders` → `pluginClassLoaders`, `lock` → `pluginClassLoaderLock`, `bundledDirectory` / `userDirectory` → `bundledPluginDirectory` / `userPluginDirectory`; constructor parameters `bundledDir` / `userDir` → `bundledPluginDirectoryProperty` / `userPluginDirectoryProperty`; `snapshot()` → `importerCatalog()`; `find(id)` → `findImporterById(importerId)`; `resolve(stored)` → `resolveStoredImporterValue(storedImporterValue)`; `use(work)` → `runWithPluginsLoaded(importWork)`; `defaultUserDirectory` / `defaultBundledDirectory` → `defaultUserPluginDirectory` / `defaultBundledPluginDirectory`; locals `next` / `previous` → `newCatalog` / `previousClassLoaders` |

### 4.5 `dtos` (Java side only; JSON names in §5)

| Class | Change |
|---|---|
| `CardinalityDto.toString` | locals `mi`, `ma` → `minimumText`, `maximumText` |
| `DataSourceKind.of(isInternal)` | `fromIsInternal(isInternal)` |
| `DatatypeCategory` (was `DataTypeCategory`) | values unchanged |
| `ValidationReportDto` | `error(…)` / `warning(…)` → `addError(…)` / `addWarning(…)`; `Issue` → `ValidationIssueDto` |
| `ImportResultDto.success(count)` | `successful(importedTripleCount)` |
| `MatchLinkDto` | gains `copyOf(MatchLink)` (§3.3) |
| `CreateInternalDataSourceRequest` | the French example comments translated with the lines touched |

### 4.6 `services.question` (was `services.nlquery`)

**`QuestionTranslationService`** (was `NlQueryService`)

| Current | New |
|---|---|
| `log`, `JSON` | `LOGGER`, `JSON_MAPPER` |
| fields `agents`, `tools`, `dsService`, `keys`, `maxTurns`, `cancelled` | `agentById`, `agentTools`, `dataSourceService`, `apiKeyStore`, `maxAgentTurns`, `cancelledTranslationRequestIds` (a `Set` from `ConcurrentHashMap.newKeySet()`, same behaviour) |
| constructor `agentBeans`, `byId`, `a`, `id` | `agents`, `agentByIdUnordered`, `agent`, `agentId` |
| `getAgentStatuses()` | unchanged |
| `saveKey(req)` | `saveApiKey(request)`; local `p` → `llmAgent` |
| `deleteKey(provider)` | `deleteSavedApiKey(agentId)` |
| `cancel(requestId)` | `cancelTranslation(translationRequestId)` |
| inner class `Guard` (`requestId`, `deadline`, `repo`, `agentName`, `check()`) | `TranslationInterruptionCheck` (`translationRequestId`, `deadlineMillis`, `repositoryWhenStarted`, `agentLabel`, `throwIfCancelledTimedOutOrProjectChanged()`) |
| `translate(req)` | `translateQuestion(request)`; locals `st`, `direct`, `answer`, `dto`, `checked` → `agentStatus`, `directAgent`, `directAgentAnswer`, `proposal`, `checkedSparql` |
| `withAgent(dto, agent)` | `withAgentIdAndModel(proposal, agent)` |
| `runLoop(provider, req, clarifications, internalGraph)` | `runAgentLoop(llmAgent, request, clarifications, internalGraph)`; locals `compact`, `toolChars`, `session`, `t`, `o`, `results`, `lastSparql` → `isCompactContext`, `maxToolResultCharacters`, `agentSession`, `agentTurn`, `toolCallOutcome`, `toolResults`, `lastRejectedSparql` |
| `parseOutput(json)` | `parseAgentAnswer(answerJson)`; locals `node`, `s`, `problems` → `answerNode`, `trimmedJson`, `schemaProblems` |
| `exists(iri)` | `entityExists(entityIri)` |
| `validate(o, internalGraph)` | `validateAgentAnswer(agentAnswer, internalGraph)`; locals `r`, `declared`, `ne`, `used`, `d` → `checkedSparql`, `declaredPlaceholders`, `newEntity`, `usedPlaceholder`, `declaredPlaceholder` |
| `finish(o, checked, dto)` | `toProposalWithMintedIris(agentAnswer, checkedSparql, proposal)`; locals `m`, `opt`, `e`, `minted`, `target`, `written` → `candidateEntity`, `encodingOption`, `encodingOptionDto`, `mintedIriByPlaceholder`, `targetEntityIri`, `isTargetWrittenByUpdate` |
| `AGENT_ORDER` | `AGENT_IDS_IN_DISPLAY_ORDER` |

**`QuestionHistoryService`** (was `NlQueryHistoryService`)

| Current | New |
|---|---|
| `PLACEHOLDER_PREFIX` | `NEW_ENTITY_PLACEHOLDER_PREFIX`, moved to `QuestionTranslationService` (it is the agents' convention; `SparqlGuard`, `BuiltinAgent` and this class read it) |
| `IRI_REF` | `BRACKETED_IRI_PATTERN` |
| `file`, `HistoryFile` | `historyJsonFile`, `QuestionHistoryFile` |
| `fileOf(projectName)` | deleted (§9) or `historyFilePathOf` |
| `currentProject()` | `requireOpenProjectName()` |
| `read` / `write` | `readHistory` / `writeHistory`; local `h` → `history` |
| `rawContent`, `restore` | deleted (§9) |
| `list()` | `listEntriesMostRecentFirst()` |
| `delete(id)` | `deleteEntry(historyEntryId)`; **local `f` (a project name) → `projectName`** |
| `record(nl, queryRun, queryType, resultCount[, entitiesBefore])` | `recordQuestionRun(questionContext, executedSparql, sparqlOperation, resultCount[, mentionedEntitiesBeforeUpdate])`; locals `f`, `h`, `normalizedRun`, `e`, `edited`, `ref`, `x`, `ex` → `projectName`, `history`, `normalizedExecutedSparql`, `entry`, `wasEdited`, `mentionedEntity`, `alreadyMentioned`, `failure` |
| `entitiesIn(sparql)` | `entitiesMentionedIn(sparql)` |
| `isVocabulary(iri)` | `isVocabularyIri(iri)` |
| `normalizeSparql(sparql)` | `collapseWhitespace(sparql)` |
| `isDecision(e)` | `hasEncodingDecision(entry)` |
| `selectExamples(question, n)` | `selectExampleEntries(question, maxEntryCount)` |
| `search(text, n)` | `searchEntries(searchText, maxEntryCount)` |
| `rank(text, entries)` | `rankBySimilarityToQuestion(text, entries)`; locals `q`, `score`, `newest`, `s` → `questionContentWords`, `scoreByEntry`, `newestLastUsedAt`, `entryScore` |
| `render(entries)` | `renderForPrompt(entries)`; local `ents` → `entityLines` |
| `withPlaceholders(sparql, createdIris)` | `replaceCreatedIrisWithPlaceholders(sparql, createdEntityIris)` |

**`AgentPromptBuilder`** (was `NlPromptBuilder`)

| Current | New |
|---|---|
| fields `ricoDigest`, `usageProfile`, `history`, `dsService`, `sampleEntities` | `ricoDigestService`, `usageProfileService`, `questionHistoryService`, `dataSourceService`, `sampleEntitiesProperty` (see §10.16: an int used as on/off) |
| record `Prompt(staticSystem, projectSystem, userMessage, prefixes, examples)` | `AgentPrompt(staticSystemPart, projectSystemPart, userMessage, namespaceByPrefix, historyExamples)` (the `AgentRequest` fields `staticSystem` / `projectSystem` follow) |
| `build(question, clarifications, budget)` | `buildPrompt(question, clarifications, contextBudget)`; local `full` → `isFullContext` |
| `staticPart(full)` / `projectPart(profile, full)` / `userPart(…)` | `buildStaticSystemPart(isFullContext)` / `buildProjectSystemPart(usageProfile, isFullContext)` / `buildUserMessage(…)` |
| locals `labelOrder`, `internal`, `ds`, `samples` | `namePredicateCuries`, `internalGraphIri`, `dataSource`, `sampleEntitiesText` |
| `configuration(prefixes)` | `configurationSection(namespaceByPrefix)`; locals `ns`, `data`, `namespace`, `rico`, `props`, `mp`, `ps` → `namespaceKey`, `ontologyParameters`, `namespaceWithSeparator`, `isRico`, `mainPropertyLines`, `mainPropertiesByType`, `mainPropertyCuries` |
| `configuredList(section, namespace, rico, prefixes)` | `configuredSectionCuries(configurationSection, namespaceWithSeparator, isRico, namespaceByPrefix)`; locals `raw`, `o`, `s` → `configuredValues`, `configuredValue`, `configuredText` |
| `samples(profile)` | `sampleEntitiesSection(usageProfile)`; locals `shown`, `fullest`, `t`, `e`, `lines` → `shownTypeCount`, `fullestEntityIri`, `typeUsage`, `fullestEntity`, `shownValueCount` |

**`AgentTools`** (was `NlQueryTools`)

| Current | New |
|---|---|
| `JSON`, `HAS_LIMIT` | `JSON_MAPPER`, `LIMIT_CLAUSE_PATTERN` |
| fields `ricoDigest`, `usageProfile`, `history`, `specs`, `schemaByName` | `ricoDigestService`, `usageProfileService`, `questionHistoryService`, `toolSpecs`, `parametersSchemaByToolName` |
| `specs()` | `toolSpecs()` |
| `Outcome(content, isError, trace)` | `ToolCallOutcome(contentForAgent, isError, traceForUser)` |
| `run(name, argumentsJson, maxChars, prefixes)` | `runTool(toolName, argumentsJson, maxCharacters, namespaceByPrefix)`; locals `args`, `problems` → `arguments`, `argumentProblems` |
| `trim(s, maxChars)` / `quote(s)` | `truncateToMaxCharacters(text, maxCharacters)` / `quoteShortened(text)` |
| `searchEntities`, `describeEntity`, `runSelect`, `searchOntology`, `findUsage`, `searchHistory` | unchanged (named after the tools); locals `type` → `typeIriOrCurie`, `matches` → `candidateEntities`, `m` → `candidateEntity`, `e` / `ex` → `entity` / `failure`, `q` → `selectWithLimit`, `entries` → `ricoTermEntries` / `historyEntries`, `out` → `toolOutput` |
| **tool names and argument names** (`search_entities`, `text`, `type`, `text_or_property`…) | **unchanged**: they are in `tools.json` and in the prompt |

**`NamespacePrefixes`** (was `Prefixes`)

| Current | New |
|---|---|
| field `base` / method `base()` | `standardAndConfiguredNamespaceByPrefix` / `standardAndConfigured()` |
| constructor locals `ns`, `data`, `name`, `namespace` | `namespaceKey`, `ontologyParameters`, `configuredPrefix`, `namespaceWithSeparator` |
| `forData(dataNamespaces)` | `withGeneratedPrefixesFor(dataNamespaces)`; local `i` → `generatedPrefixNumber` |
| `namespaceOf(iri)` (keeps `#`/`/`) | `namespaceWithSeparatorOf(iri)` |
| `localName(iri)` | `localNameOf(iri)` |
| `curie(iri, prefixes)` / `curie(iri)` | `toCurieOrBracketedIri(iri, namespaceByPrefix)` / `toCurieOrBracketedIri(iri)` |
| `expand(curieOrIri, prefixes)` / `expand(curieOrIri)` | `expandCurie(curieOrIri, namespaceByPrefix)` / `expandCurie(curieOrIri)` |
| `declarations(prefixes)` | `sparqlPrefixDeclarations(namespaceByPrefix)` |

**`JsonSchemaSubsetValidator`** (was `SchemaValidator`): `check(v, schema, path, errors)` →
`checkNode(value, schema, jsonPath, problems)`; locals `props`, `r`, `n`, `e`, `ok` →
`propertySchemas`, `requiredProperty`, `propertyName`, `allowedValue`, `isAllowed`.

**`SparqlGuard`**

| Current | New |
|---|---|
| `Result(writtenSubjects, placeholdersUsed)` | `CheckedSparql(writtenSubjectIris, newEntityPlaceholdersUsed)` |
| `check(sparql, queryType, internalGraph, exists)` | `check(sparql, proposalKind, internalGraph, entityExists)`; locals `op`, `expr`, `ds`, `m`, `d`, `sp`, `s` → `parsedOperation`, `updateExpression`, `datasetOfExpression`, `modify`, `dataBlockUpdate`, `statementPattern`, `writtenSubjectIri` |
| `checkQuad(subject, predicate, context, …)` | `checkWrittenPattern(subjectVariable, predicateVariable, graphVariable, …)` |
| `checkPredicate(predicate)` | `rejectBookkeepingPredicate(predicateIri)` |
| `checkDataBlock(block, …)`; locals `st`, `ctx` | `checkDataBlock(dataBlock, …)`; `statement`, `graph` |
| `collectPlaceholders`; local `m` | `collectNewEntityPlaceholders`; `placeholderMatcher` |
| `GuardException` | `SparqlGuardException` |

**`RicoDigestService`**

| Current | New |
|---|---|
| `log`, `RICO_FILE`, `withScopeNotes`, `digest` | `LOGGER`, `RICO_FILE`, `areScopeNotesIncluded`, `cachedDigest` |
| `Entry` fields `supers`, `domains`, `ranges`, `inverse`, `functional`, `text`, `scopeWords` | `RicoTermEntry`: `superIris`, `domainIris`, `rangeIris`, `inverseIri`, `isFunctional`, `renderedText`, `scopeNoteWords` (`iri`, `curie`, `kind`, `labelEn`, `labelFr`, `allLabels`, `definition`, `scopeNote`, `labelWords`, `definitionWords` unchanged) |
| `Kind` | `RicoTermKind` |
| `Digest(text, byIri, typeSubclasses)` | `RicoDigest(text, entryByIri, ricoTypeAndSubclassIris)` |
| `digest()` | `digestBuiltOnce()` |
| `text()` / `entry(iri)` / `entries()` / `typeSubclasses()` | `digestText()` / **`entryOf(iri)`** / `allEntries()` / `ricoTypeAndSubclassIris()` |
| `search(text, limit)` | `searchEntries(text, limit)` |
| `propertiesFor(text, limit)` | `propertyIrisRelatedTo(text, limit)`; locals `scores`, `props`, `en`, `p` → `scoreByEntry`, `scoreByPropertyIri`, `matchedEntry`, `propertyEntry` |
| `scoreAll(text)` | `scoreByEntryFor(text)` |
| `build()` | `buildDigest()`; locals `d`, `prefixes`, `grew` → `digest`, `namespaceByPrefix`, `hasGrown` |
| `depth(c, byIri, seen)` | `hierarchyDepth(classEntry, classEntryByIri, visitedIris)` |
| `entry(model, iri, kind, prefixes)` | **`buildEntry(model, termIri, kind, namespaceByPrefix)`**; locals `e`, `v`, `lit`, `superPredicate`, `i`, `r`, `l`, `sb` → `entry`, `labelValue`, `label`, `superPropertyOrClassPredicate`, `inverseIri`, `inverseSubject`, `labelText`, `renderedText` |
| `curies(iris, prefixes)` | `joinedCuries(iris, namespaceByPrefix)` |
| `joinEnglish(model, iri, predicates)` | `englishTextOf(model, termIri, predicates)` |
| `classesOf(model, property, predicate)` | `namedClassIrisOf(model, propertyIri, domainOrRangePredicate)`; locals `list`, `cur`, `guard`, `fi`, `rr` → `unionList`, `listNode`, `visitedNodeCount`, `memberClass`, `restNode` |

**`UsageProfileService`**

| Current | New |
|---|---|
| `MAX_TYPES`, `MAX_PREDICATES`, `MAX_VALUES`, `MAX_LITERAL_LENGTH`, `QUERY_SECONDS` | `MAX_TYPE_COUNT`, `MAX_PREDICATE_COUNT_PER_TYPE`, `MAX_RECURRING_VALUE_COUNT`, `MAX_RECURRING_LITERAL_LENGTH`, `QUERY_TIME_LIMIT_SECONDS` |
| fields `dsService`, `ricoDigest`, `prefixes` | `dataSourceService`, `ricoDigestService`, **`namespacePrefixes`** (§1) |
| `dataVersion`, `cached`, `CachedProfile(repo, version, profile)` | `dataChangeCount`, `cachedUsageProfile`, `CachedUsageProfile(repository, dataChangeCount, usageProfile)` |
| `onDataChanged(event)` | `onProjectDataChanged(event)` (same rename in `MatchingService`, `IdenticalIriFinder`, `MatchingVocabularyService`) |
| `ValueCount { value, iri, label, count }` | `RecurringValue { value, isIri, entityName, occurrenceCount }` |
| `PredicateUsage { predicate, subjects, kinds, values, sources }` | `{ predicateIri, subjectCount, valueKinds, recurringValues, dataSourceLabels }` |
| `TypeUsage { type, count, predicates }` | `{ typeIri, entityCount, predicateUsages }` |
| `Profile { types, dataPredicates, prefixes }` | `UsageProfile { typeUsages, dataPredicateIris, namespaceByPrefix }` |
| `profile()` | `currentUsageProfile()`; locals `repo`, `c`, `p` → `repository`, `cached`, `usageProfile` |
| `compute()` | `computeUsageProfile()`; locals `graphs`, `g`, `namespaces`, `typeRows`, `t` → `dataSourceLabelByGraphIri`, `graphValuesClause`, `namespacesSeen`, `typeRows`, `typeUsage` |
| `dataGraphs()` | `dataSourceLabelByGraphIri()` (value: "internal" or the external short name) |
| `values(iris)` | `sparqlIriList(iris)` |
| `EXCLUDED_PREDICATES` | `EXCLUDED_PREDICATES_FILTER` |
| `select(conn, sparql)` / `longOf(bs, name)` | `selectRows(connection, sparql)` / `longValueOf(bindingSet, bindingName)` |
| `describeType(conn, g, graphs, type, onlyPredicate, vocabularyTypes, namespaces)` | `predicateUsagesOfType(connection, graphValuesClause, dataSourceLabelByGraphIri, typeIri, onlyPredicateIri, vocabularyTypeIris, namespacesSeen)`; locals `subject`, `base`, `byPredicate`, `pu`, `k`, `parts`, `dt`, `lang`, `kind`, `ot`, `o` → `typedSubjectPattern`, `subjectAndGraphPattern`, `predicateUsageByPredicateIri`, `predicateUsage`, `valueKindKey`, `valueKindParts`, `datatypeIri`, `languageTag`, `valueKind`, `objectTypeIri`, `objectIri` |
| `addValue(pu, o, count)` | `addRecurringValue(predicateUsage, object, occurrenceCount)`; local `vc` → `recurringValue` |
| `vocabularyTypes()` | `vocabularyTypeIris()` |
| `render(p, maxTypes)` / `renderPredicate(sb, pu, typeCount, pfx)` | `renderForPrompt(usageProfile, maxTypeCount)` / `renderPredicateUsage(text, predicateUsage, typeEntityCount, namespaceByPrefix)`; local `vs` → `recurringValueTexts` |
| `findUsage(textOrProperty, typeFilter)` | unchanged (tool name); locals `p`, `pfx`, `t`, `expanded`, `words`, `pred`, `localWords`, `lw`, `w`, `rico`, `e`, `types`, `shown`, `usage`, `line` → `usageProfile`, `namespaceByPrefix`, `searchedText`, `expandedIri`, `searchWords`, `predicateIri`, `localNameWords`, `localNameWord`, `searchWord`, `ricoPropertyIri`, `ricoEntry`, `typeIris`, `shownPredicateCount`, `predicateUsages`, `renderedLine` |

**`ApiKeyStore`**

| Current | New |
|---|---|
| `ENV_VARS` | `ENVIRONMENT_VARIABLE_BY_AGENT_ID` |
| `mapper` | `JSON_MAPPER` |
| `file()` | `savedApiKeysFile()` (with §3.3: `applicationConfigurationDirectory.settingsDirectory().resolve(FILE_NAME)`) |
| `key(provider)` / `keySource(provider)` / `envKey(provider)` | `apiKeyOf(agentId)` / `apiKeySourceOf(agentId)` / `apiKeyFromEnvironmentOf(agentId)` |
| `readAll()` / `writeAll(all)` | `readSavedApiKeyByAgentId()` / `writeSavedApiKeyByAgentId(savedApiKeyByAgentId)` |
| `save(provider, key)` / `delete(provider)` | `saveApiKey(agentId, apiKey)` / `deleteSavedApiKey(agentId)` |
| locals `env`, `saved`, `var`, `v`, `f`, `tmp`, `all` | `apiKeyFromEnvironment`, `savedApiKey`, `environmentVariable`, `environmentValue`, `savedApiKeysFile`, `temporaryFile`, `savedApiKeyByAgentId` |

**`services.question.agent`** (was `llm`)

| Class | Change |
|---|---|
| `Agent` | — (comment `claude \| openai \| local \| builtin` kept) |
| `LlmAgent` (was `LlmProvider`) | `Kind` → `AgentTurnKind`; `AgentRequest(staticSystem, projectSystem, userMessage, tools, outputSchema, cacheKey)` → `AgentRequest(staticSystemPart, projectSystemPart, userMessage, toolSpecs, outputSchema, promptCacheKey)`; `AgentTurn(kind, toolCalls, finalJson, usage)` → `AgentTurn(kind, toolCalls, finalAnswerJson, tokenUsageSummary)`; `ToolCall(id, name, argumentsJson)` → `ToolCall(callId, toolName, argumentsJson)`; `ToolSpec(name, …)` → `ToolSpec(toolName, …)`; `validateKey(apiKey)` → `validateApiKey(apiKey)`; `start(request)` → `startSession(agentRequest)`; `AgentSession.next()` → `nextTurn()`, `addUserText` → `addUserMessage` |
| `ClaudeAgent` (was `ClaudeProvider`) | `JSON` → `JSON_MAPPER`; `keys` → `apiKeyStore`; `fallbacks` → `isServerSideFallbackEnabled`; `client`, `clientKey`, `client()`, `build(key)` → `cachedClient`, `apiKeyOfCachedClient`, `clientForCurrentApiKey()`, `buildClient(apiKey)`; `readable(e)` → `toReadableBadRequestException(failure)`; `asJsonValues` unchanged; locals `s`, `c`, `props`, `system`, `u`, `usage`, `stop`, `calls`, `tu`, `args`, `t`, `r`, `blocks`, `se` → `agentStatus`, `anthropicClient`, `propertySchemas`, `systemBlocks`, `tokenUsage`, `tokenUsageSummary`, `stopReason`, `toolCalls`, `toolUse`, `argumentsJson`, `textBlock`, `toolResult`, `toolResultBlocks`, `serviceException` |
| `OpenAiAgent` (was `OpenAiProvider`) | `SUBMIT_ANSWER` → `SUBMIT_ANSWER_TOOL_NAME`; `keys` → `apiKeyStore`; `local()` → `isLocalModel()`; `agentName()` → `agentShortName()` (vs `label()`); `readable(e)` → `toReadableBadRequestException(failure)`; `functionTool(name, …)` → `functionToolOf(toolName, …)`; locals `b`, `c`, `submitted`, `refused`, `fc`, `m`, `part`, `r`, `output` → `requestBuilder` / `toolBuilder`, `openAiClient`, `submittedAnswerJson`, `isRefused`, `functionCall`, `outputMessage`, `contentPart`, `toolResult`, `toolOutputJson`; `errorJson` / `userItem` → `toolErrorJson` / `userInputItem` |
| `LocalModelAgent` (was `LocalProvider`) | `localModel` (duplicate of the parent's `model`), `localTimeoutSeconds`, `localTotalTimeoutSeconds` → `localModelName`, `requestTimeoutSeconds`, `translationTimeoutSeconds`; `localClient` → `cachedOllamaClient`; `ollamaRoot()` → `ollamaRootUrl()`; locals `s`, `http`, `r`, `tags`, `m`, `installed` → `agentStatus`, `httpClient`, `tagsResponse`, `installedModels`, `installedModel`, `isModelInstalled` |
| `AgentAnswer` (was `ModelOutput`) | fields unchanged (JSON of the agents) |
| `DirectAgent` | `translate(question, clarifications)` → `translateQuestion(question, clarifications)`; record §3.2 |

**`BuiltinAgent`** (`services.question.agent.builtin`)

| Current | New |
|---|---|
| `NAME`, `PLACEHOLDER`, `EXAMPLES`, `ARTICLE`, `LITERAL` | `RICO_NAME_IRI`, `NEW_ENTITY_PLACEHOLDER_PREFIX` (the shared constant), `EXAMPLE_QUESTIONS`, `OPTIONAL_ARTICLE_PATTERN`, `QUOTED_LITERAL_PATTERN` |
| fields `ricoDigest`, `usageProfile`, `history`, `dsService`, `prefixes`, `lexiconTypes`, `lexiconProperties` | `ricoDigestService`, `usageProfileService`, `questionHistoryService`, `dataSourceService`, `namespacePrefixes`, `typeIriByLexiconPhrase`, `propertyIriByLexiconPhrase`; constructor local `lex` → `lexicon` |
| `Ctx` (`profile`, `internal`, `n(iri)`, `header()`, `typeCount`, `usage`) | `TranslationContext` (`usageProfile`, `internalGraph`, `curieRecordingPrefix(iri)`, `prefixDeclarations()`, `entityCountOfType`, `predicateUsageOf`) |
| `Stop(output)` | `StopWithAnswer(agentAnswer)` |
| `out(queryType, sparql, explanation)` | `newAgentAnswer(proposalKind, sparql, explanation)` |
| `Shape`, `shapes()` | `QuestionShape`, `questionShapes()` |
| `match(regex, folded)` / `group(mapped, m, name)` / `esc(literal)` | `fullMatchOrNull(regex, foldedQuestion)` / `capturedOriginalText(foldedQuestion, matcher, groupName)` / `escapeSparqlStringLiteral(literal)` |
| `singular(w)` / `key(phrase)` | `singularOf(word)` / `phraseKey(phrase)` |
| `typeFor(ctx, phrase)` / `propertyFor(ctx, phrase, types)` | `typeIriForPhrase(context, phrase)` / `propertyIriForPhrase(context, phrase, typeIris)` |
| `resolve(ctx, name, typeIri)` / `sameName(label, name)` | `resolveEntityByName(context, name, typeIri)` / `isSameName(entityName, requestedName)` |
| shapes `create`, `rename`, `addValue`, `setValue`, `delete`, `count`, `filterNamed`, `filterContains`, `list`, `show` | `translateCreate`, `translateRename`, `translateAddValue`, `translateSetValue`, `translateDelete`, `translateCount`, `translateFilterByName`, `translateFilterByContainedText`, `translateList`, `translateShow` |
| `propertyValue(ctx, propPhrase, value, name, replace)` | `translatePropertyValue(context, propertyPhrase, value, entityName, isReplacing)` |
| `nameColumn(ctx)` | `nameColumnPattern(context)` |
| `fromHistory(ctx)` | `replayHistoryEntryOfSameShape(context)` |
| `newEntitiesOf(sparql)` | unchanged |
| locals `q`, `mp`, `m`, `e` (a `CandidateEntityDto`, a history entry, a `Map.Entry`), `o`, `ne`, `g`, `s`, `p`, `vc`, `ph`, `sp`, `c` | `normalizedQuestion`, `foldedQuestion`, `matcher`, `entity` / `historyEntry` / `lexiconEntry`, `agentAnswer`, `newEntity`, `internalGraphClause`, `entityIriTerm` / `slot`, `predicateCurie`, `recurringValue`, `placeholder`, `span`, `clarification` |

### 4.7 `services.matching`

**`MatchingService`**

| Current | New |
|---|---|
| `vf`, `store`, `catalog`, `lock` | `VALUE_FACTORY`, `matchingFileStore`, `dataSourceDescriptorReader`, `matchingFileLock` |
| `profileCache`, `profileCacheKey` | `entityProfilesByDataSourceShortName`, `entityProfilesCacheKey` |
| `onDataChanged` | `onProjectDataChanged` |
| `requireProject()` | `requireOpenProjectName()` (also in `MatchingConfigurationService.currentProject`, `MatchingVocabularyService.requireProject`) |
| every local `project` / `file` / `out` | `projectName` / `matchingFile` / what is built (`overview`, `runSummaries`, `linkChangeResult`, `comparison`, `matchableEntities`, `clusterDtos`) |
| `getOverview()` | `getMatchingOverview()`; locals `sources`, `byName`, `hash`, `s`, `d`, `orphans`, `flags`, `pairs`, `names`, `p`, `po`, `st`, `dto`, `revoked` → `dataSourceDescriptors`, `dataSourceDescriptorByShortName`, `configurationHash`, `dataSourceDescriptor`, `dataSourceSummary`, `orphanDetector`, `matchLinkDtoFactory`, `sourcePairByKey`, `dataSourceShortNames`, `sourcePair`, `sourcePairOverview`, `matchStatus`, `linkDto`, `confirmedLinksRevokedAt` |
| `staleReasons(po, p, sources, hash, revoked)` | `addStaleReasons(sourcePairOverview, sourcePair, dataSourceDescriptorByShortName, configurationHash, confirmedLinksRevokedAt)`; locals `ran`, `changed` → `lastRunStartedAt`, `lastChangedAt` |
| `runMatching(request)` | unchanged |
| `runPair(project, configuration, pair, sources)` | `runMatchingOnSourcePair(projectName, configuration, sourcePair, dataSourceDescriptors)`; locals `started`, `identical`, `graphs`, `result`, `first`, `second`, `values`, `identicalInPair`, `existing`, `s`, `l` → `startMillis`, `dataSourceShortNamesByIdenticalIri`, `graphIriByDataSourceShortName`, `engineResult`, `profilesOfSourceA`, `profilesOfSourceB`, `valueResolver`, `identicalIriCountInPair`, `nodePairKeysOfLinks`, `pairScore`, `link` |
| `refreshSnapshot(node, profiles)` | `refreshNodeSnapshot(node, profilesOfNodeSource)` |
| `linkFrom(s, status, origin)` | `newLinkFromPairScore(pairScore, status, origin)` |
| `snapshot(p)` | `EntityProfile.toNodeSnapshot()` (§3.3) |
| `profiles(conn, dataSource, graphs, configuration)` | `entityProfilesOf(connection, dataSourceShortName, graphIriByDataSourceShortName, configuration)`; locals `key`, `graph` → `cacheKey`, `dataSourceGraph` |
| `listLinks(dataSourceA, dataSourceB, statuses, typeGroupId, minScore, q, …)` | `listLinks(dataSourceShortNameA, dataSourceShortNameB, statuses, typeGroupId, minimumScore, searchText, …)` (the controller's names); locals `pair`, `needle`, `items`, `from`, `to` → `sourcePair`, `foldedSearchText`, `linkDtos`, `pageStart`, `pageEnd` |
| `matches(l, needle)` | `linkMatchesSearchText(link, foldedSearchText)` |
| `Mutation` / `mutate(dryRun, mutation)` | `LinkChange` / `applyLinkChange(isDryRun, linkChange)`; locals `identical`, `changed`, `after`, `r` → `dataSourceShortNamesByIdenticalIri`, `changedLinks`, `clustersAfterChange`, `reconciliation` |
| `changeLinkStatus(linkId, action, note, dryRun)` | `applyLinkAction(linkId, linkAction, note, isDryRun)` |
| `changeLinkStatusBulk(linkIds, action, dryRun)` | `applyLinkActionToLinks(linkIds, linkAction, isDryRun)`; local `current` → `currentClusters` |
| `updateNote(linkId, note)` | `updateLinkNote(linkId, note)` |
| `applyAction(file, clusters, l, action)` | `applyActionToLink(matchingFile, clusters, link, linkAction)`; locals `before`, `after` → `statusBefore`, `clustersAfterRejection` |
| `createManualLink(request, dryRun)` | parameters `request`, `isDryRun`; locals `n`, `a`, `b`, `scored`, `existing` → `requestedNode`, `nodeA`, `nodeB`, `scoredComparison`, `existingLink` |
| `removeOrphanedLinks(pairKey, dataSource, dryRun)` | `(sourcePairKey, dataSourceShortName, isDryRun)`; locals `it`, `orphans`, `removed` → `linkIterator`, `orphanDetector`, `removedLinks` |
| `fillMissingSnapshots(links)` | `fillMissingNodeSnapshots(links)` |
| `comparePair(dataSourceA, iriA, dataSourceB, iriB)` | `comparePair(dataSourceShortNameA, iriA, dataSourceShortNameB, iriB)`; locals `prefixes`, `pa`, `pb`, `values`, `group`, `aFirst`, `first`, `second`, `s`, `e`, `swap`, `c`, `inA`, `inB`, `na`, `nb` → `namespaceByPrefix`, `profileA`, `profileB`, `valueResolver`, `comparisonTypeGroup`, `isAFirstOfSourcePair`, `profileOfSourceA`, `profileOfSourceB`, `pairScore`, `conceptEvidence`, `swappedValue`, `concept`, `predicateIrisWithValueInA`, `…InB`, `nodeA`, `nodeB` |
| `side(conn, p, graph, prefixes, lookup)` | `toEntitySideDto(connection, profile, dataSourceGraph, namespaceByPrefix, linkedValueLookup)`; locals `byPredicate`, `pv`, `x` → `propertyValuesByPredicateIri`, `propertyValues`, `newPropertyValues` |
| `display(v, prefixes, lookup)` | `displayTextOf(value, namespaceByPrefix, linkedValueLookup)` |
| `searchEntities(dataSource, q, typeGroupId, unmatchedWith, limit)` | `searchMatchableEntities(dataSourceShortName, searchText, typeGroupId, unmatchedWithDataSourceShortName, limit)`; locals **`types` → `typeGroupResolver`**, `group` → `typeGroup`, `needle`, `d`, `t`, `m` → `foldedSearchText`, `matchableEntity`, `typeIri`, `clusterNode` |
| `getClusters(minSize)` | `getClusters(minimumClusterSize)`; locals `snapshots`, `c`, `nodes` → `nodeSnapshotByNode`, `clusterDto`, `sortedNodes` |
| `LinkFlags` (fields `orphans`, `rejected`, `byId`, `snapshots`, `types`; method `toDto(l)`) | `MatchLinkDtoFactory` (`orphanDetector`, `rejectedLinks`, `linkById`, `nodeSnapshotByNode`, **`typeGroupResolver`**; `toMatchLinkDto(link)`; locals `d`, `a`, `b`, `s`, `step`, `via` → `linkDto`, `nodeA`, `nodeB`, `pathStep`, `inferenceStep`, `linkOfStep`) |
| `chain(file, clusters, l)` / `describePath(file, path)` / `name(snapshots, n)` / `describe(l)` | `describeInferencePathOf(matchingFile, clusters, link)` / `describePath(matchingFile, path)` / `nodeDisplayName(nodeSnapshotByNode, node)` / `describeLink(link)` |
| `snapshots(file)` / `clusters(file)` / `typeResolverOrNull()` | `nodeSnapshotByNodeOf(matchingFile)` / `buildClusters(matchingFile)` / `typeGroupResolverOrNull()` |
| `pairOf(a, b)` / `graphs(sources)` | `sourcePairOf(dataSourceShortNameA, dataSourceShortNameB)` / `graphIriByDataSourceShortNameOf(dataSourceDescriptors)` |
| `countTypedEntities`, `parseInstant` | unchanged |

**Other classes of `services.matching`**

| Class | Change |
|---|---|
| `MatchingFileStore` (was `MatchStore`) | `file` → `matchingJsonFile`; `read` / `write` → `readMatchingFile` / `writeMatchingFile`; local `f` → `matchingFile`; `lastWarning()` → `lastUnreadableFileWarning()`; `rawContent` / `restore` deleted (§9); `pairOf(l)` → `sourcePairOf(link)`; `canonicalize(l)` → `putNodesInSourcePairOrder(link)`; `find(f, linkId)` / `findByNodes(f, x, y)` → `findLinkById(matchingFile, linkId)` / `findLinkByNodes(matchingFile, nodeX, nodeY)`; `nodePairKey(x, y)`: parameters `nodeX`, `nodeY`, locals `swap`, `a`, `b` → `isSwapped`, `firstNode`, `secondNode` |
| `MatchingFile` | — |
| `MatchReconciler` | `ReconciliationResult` (§3.2); locals `byNodes`, `snapshots`, `it`, `x`, `y`, `existing`, `steps`, `l` → `linkByNodePairKey`, `nodeSnapshotByNode`, `linkIterator`, `nodeX`, `nodeY`, `existingLink`, `pathEdgeIds`, `inferredLink`; `copy(n)` → `copyNodeSnapshot(nodeSnapshot)` |
| `OrphanDetector` | `vf` → `VALUE_FACTORY`; `graphBySource` → `graphIriByDataSourceShortName`; `cache` → `isOrphanByNode` |
| `IdenticalIriFinder` | `catalog` → `dataSourceDescriptorReader`; `cache`, `cachedProject` → `cachedDataSourceShortNamesByIri`, `cachedProjectName`; `identicalIris()` → `dataSourceShortNamesByIdenticalIri()` (callers: `MatchingService`, `MatchingPreviewService`; `MatchClusters.build(links, identicalIris)` parameter likewise); locals `graphToSource`, `values`, `all`, `sources` → `dataSourceShortNameByGraphIri`, `graphValues`, `dataSourceShortNamesBySubjectIri`, `dataSourceShortNames` |
| `DataSourceDescriptorReader` (was `DataSourceCatalog`) | record §3.2; `list()` → `listDataSourceDescriptors()`; `get` / `find` → `getDataSourceDescriptor` / `findDataSourceDescriptor`; `graphIri(String)` deleted (§9); `instant(v)` → `instantOrNull(value)`; `latest(x, y)` → `laterOf(instantX, instantY)`; locals `sn`, `change`, `previous`, `sync`, `mod` → `shortName`, `lastChangedAt`, `previousDescriptor`, and SPARQL variables `?shortName ?kind ?graph ?label ?lastSync ?modified` |
| `SameAsGraphWriter` | `vf` → `VALUE_FACTORY`; `graph()` → `sameAsGraphIri()`; `rewrite(clusters)` → `rewriteSameAsGraph(clusters)`; locals `ctx`, `count`, `list`, `x`, `y` → `sameAsGraph`, `writtenTripleCount`, `clusterIris`, `iriX`, `iriY` |
| `MatchingEngine` | `types` / `types()` → `typeGroupResolver` / `typeGroupResolver()`; `values` → `valueResolver`; `comparators` → `comparatorRegistry`; `scorer(clusters)` → `newPairScorer(clusters)`; `run(pair, first, second, links, clusters, identicalIriCount)` → `run(sourcePair, profilesOfSourceA, profilesOfSourceB, links, clusters, identicalIriCount)`; constructor parameter `expandWithSubtypes` → `typeIriAndSubtypeIris`; locals `scores`, `proposable`, `s`, `p` → `allScoredPairs`, `proposablePairs`, `pairScore`, `proposal` |
| `MatchingPreviewService` | `store`, `catalog`, `vocabularyService` → `matchingFileStore`, `dataSourceDescriptorReader`, `matchingVocabularyService`; `preview(request)` → `previewMatching(request)`; `diff(file, pair, proposals)` → `proposalDiffOf(matchingFile, sourcePair, proposals)`; `agreement(…)` → `decisionAgreementOf(…)`; `sample(s, status)` → `previewSampleOf(pairScore, status)`; `node(p)` → shared `EntityProfile.toNodeSnapshot()`; locals `project`, `dto`, `pair`, `graphs`, `file`, `identical`, `out`, `values`, `first`, `second`, `identicalInPair`, `bin`, `d`, `current` → `projectName`, `configurationDto`, `sourcePair`, `graphIriByDataSourceShortName`, `matchingFile`, `dataSourceShortNamesByIdenticalIri`, `preview`, `valueResolver`, `profilesOfSourceA`, `profilesOfSourceB`, `identicalIriCountInPair`, `histogramBin`, `proposalDiff`, `currentProposalByNodePairKey` |
| `SourcePair` (was `cluster.DataSourcePair`) | components §3.2; `of(a, b)` → `of(dataSourceShortNameX, dataSourceShortNameY)`; `fromKey(key)` → `fromSourcePairKey(sourcePairKey)`; `key()` → `sourcePairKey()`; `contains(dataSource)` → `containsDataSource(dataSourceShortName)`; `other(dataSource)` → `otherDataSourceShortName(dataSourceShortName)`; local `i` → `separatorIndex` |
| `EntityNode` | component `dataSource` → `dataSourceShortName`; `of(dto)` → `of(entityNodeDto)` |
| `cluster.MatchClusters` | `IDENTICAL_PREFIX` → `IDENTICAL_IRI_EDGE_PREFIX`; `Step(edgeId, from, to)` → `PathStep(edgeId, fromNode, toNode)` (`isIdentical()` → `isIdenticalIriEdge()`); `Edge(id, other)` → `ClusterEdge(edgeId, otherNode)`; `parent` → `parentNodeByNode`; `adjacency` → `edgesByNode`; `nodesByIri` unchanged; `members` / `members()` → `clusterMembersByRoot` / `clusterMembersByRoot()`; `build(links, identicalIris)` → `build(links, dataSourceShortNamesByIdenticalIri)`; `find(n)` → `findRoot(node)`; `union` unchanged; `clusterOf` unchanged; `sameCluster(x, y)` → `areInSameCluster(nodeX, nodeY)`; `memberIn(n, dataSource)` → `nodeOfSameClusterIn(node, dataSourceShortName)`; `sameEntity(iri1, iri2)` → `denoteSameEntity(iriX, iriY)`; `clusters(minSize)` → `clustersOfMinimumSize(minimumClusterSize)`; `path(from, to)` → `shortestPath(fromNode, toNode)`; **`mergeViolations(a, b, rejected, ignoredLinkId)` → `invariantViolationsOfLinking(nodeA, nodeB, links, ignoredRejectedLinkId)`** (§1); `conflicts(links)` → `conflictsIn(links)`; locals `c`, `rx`, `ry`, `m`, `reachedBy`, `seen`, `ca`, `cb`, `x`, `y`, `r`, `ra`, `rb`, `bySource` → `matchClusters`, `rootX`, `rootY`, `clusterMembers`, `stepReachingNode`, `visitedNodes`, `clusterOfA`, `clusterOfB`, `nodeOfA`, `nodeOfB`, `rejectedLink`, `rejectedNodeA`, `rejectedNodeB`, `nodesByDataSourceShortName` |
| `candidate.BlockingIndex` | `KEYED` → `BLOCKABLE_COMPARATOR_KINDS`; `MAX_YEARS` → `MAX_YEAR_KEYS`; `group` → `typeGroup`; `resolver` → `valueResolver`; `all` → `allProfiles`; `unkeyed` → `profilesWithoutBlockingKey`; `byKey` → `profilesByBlockingKey`; `applies(group)` → `isApplicableTo(typeGroup)`; `build` unchanged; `candidatesFor(p)` → `candidatesFor(profile)`; `keysOf(p)` → `blockingKeysOf(profile)`; locals `n`, `from`, `to`, `y` → `normalizedExactValue`, `firstYear`, `lastYear`, `year` |
| `candidate.CandidateGenerator` | `types`, `values` → `typeGroupResolver`, `valueResolver`; `generateCandidatePairs(first, second, exclusions, summary, sink)` → `(profilesOfSourceA, profilesOfSourceB, exclusions, runSummary, candidatePairConsumer)`; `emit(a, b, g, …)` → `emitUnlessExcluded(profileA, profileB, typeGroup, …)`; `eligible(profiles, otherSource, exclusions, summary, isA)` → `eligibleProfiles(profiles, otherDataSourceShortName, exclusions, runSummary, isSourceA)`; locals `byGroupB`, `g`, `groupA`, `groupB`, `blocking`, `index`, `shared`, `reason` → `eligibleProfilesOfBByTypeGroup`, `typeGroup`, `profilesOfAInTypeGroup`, `profilesOfBInTypeGroup`, `isBlockingUsed`, `blockingIndex`, `comparisonTypeGroup`, `exclusionReason` |
| `candidate.CandidatePair` | `(a, b, group)` → `(profileA, profileB, typeGroup)`; `key()` deleted (§9) |
| `candidate.MatchingExclusions` | `Reason` → `ExclusionReason`; `pair` / `pair()` → `sourcePair` / `sourcePair()`; `rejectedPairs` → `rejectedIriPairKeys`; `forPair(pair, links, clusters)` → `forSourcePair(sourcePair, links, clusters)`; `isMatchedIn(p, otherSource)` → `hasCounterpartIn(profile, otherDataSourceShortName)`; `reasonFor(a, b)` → `exclusionReasonFor(profileA, profileB)`; locals `e`, `na`, `nb` → `exclusions`, `nodeA`, `nodeB` |
| `candidate.ProposalSelection` | `BEST_FIRST` unchanged; `keepBestProposalsPerEntity(scored, maxPerEntity)` → `(proposablePairs, maxProposalsPerEntity)`; locals `rank`, `ra`, `rb` → `keptProposalCountByNode`, `rankForA`, `rankForB` |
| `profile.EntityProfile` | `types` / `types()` → `typeIris` / `typeIris()`; `label` / `label()` / `setLabel` → `name` / `name()` / `setName`; `displayName()` → `nameOrIri()`; `resolved` → `comparableValuesByConcept`; `addValue(predicate, value)` / `valuesOf(predicate)` → `addValue(predicateIri, value)` / `valuesOf(predicateIri)`; gains `toNodeSnapshot()` (§3.3) |
| `profile.EntityProfileLoader` | `vf` → `VALUE_FACTORY`; parameters `dataSource` → `dataSourceShortName`, `graph` → `dataSourceGraph`; locals `out`, `byIri`, `wanted` → `profiles`, `profileByIri`, `predicateIrisToRead`; `predicatesToRead` → `predicateIrisToRead`; `labelOf(p)` → `nameOf(profile)` |
| `profile.EntityProfiles` | `dataSource` / `dataSource()` → `dataSourceShortName` / `dataSourceShortName()`; `byIri` → `profileByIri`; `all()` → `allProfiles()`; `get(iri)` → `profileOf(iri)` |
| `profile.LinkedValueLookup`, `profile.RdfLinkedValueLookup` | `RdfLinkedValueLookup`: `vf`, `TEXT_PREDICATES`, `NORMALIZED_DATE`, `EXPRESSED_DATE`, `BEGINNING`, `END`, `BEGINNING_LITERAL`, `END_LITERAL` → `VALUE_FACTORY`, `TEXT_PREDICATES`, `NORMALIZED_DATE_VALUE`, `EXPRESSED_DATE`, `HAS_BEGINNING_DATE`, `HAS_END_DATE`, `BEGINNING_DATE`, `END_DATE`; `graphs` → `dataGraphs`; `texts` / `dates` → `textByIri` / `dateByIri`; `boundary(subject, literalPredicate, entityPredicate)` → `boundaryDateOf(entity, literalDatePredicate, dateEntityPredicate)`; locals `d`, `begin`, `end`, `nested`, `l` → `date`, `beginningDate`, `endDate`, `dateOfDateEntity`, `textPredicates` |
| `profile.TypeGroupResolver` | `expandedTypes` (field and method) → `expandedTypeIrisByTypeGroup` / `expandedTypeIrisOf(typeGroup)`; `groupsCache` / `primaryCache` → `typeGroupsByTypeIris` / `primaryTypeGroupsByTypeIris`; constructor parameter `expandWithSubtypes` → `typeIriAndSubtypeIris`; `groupsOf(types)` → `typeGroupsOf(typeIris)`; `primaryGroups(types)` → `primaryTypeGroupsOf(typeIris)`; `sharedGroup(typesA, typesB)` → `comparisonTypeGroupOf(typeIrisA, typeIrisB)`; `mostSpecific(groups)` → `mostSpecificTypeGroup(typeGroups)`; `isStrictlyNarrower(narrow, wide)` unchanged; locals `g`, `h`, `t`, `ts`, `types`, `n`, `w`, `untypedA`, `primaries`, `candidates` → `typeGroup`, `otherTypeGroup`, `typeIri`, `typeIriSet`, `expandedTypeIris`, `narrowTypeIris`, `wideTypeIris`, `isAUntyped`, `primaryTypeGroups`, `candidateTypeGroups` |
| `profile.ValueResolver` | `DATE_TYPES` / `NUMBER_TYPES` → `DATE_DATATYPES` / `NUMBER_DATATYPES`; `lookup` → `linkedValueLookup`; **`resolve(profile, concept)` / `resolve(v, concept)` → `comparableValuesOf(profile, concept)` / `toComparableValue(value, concept)`**; `auto(v)` → `autoComparableValueOf(value)`; `asText`, `asDate`, `asNumber` → `asTextValue`, `asDateValue`, `asNumberValue` |
| `scoring.ComparableValue` | `Kind` → `ComparableValueKind`; `display` → `displayText`; factories unchanged |
| `scoring.ComparisonContext` | `sameEntity` → `denoteSameEntity`; every parameter `ctx` → `comparisonContext` |
| `scoring.ValueComparator` and the comparators | `compare(a, b, ctx)` → `compare(valueA, valueB, comparisonContext)`; `AutoComparator` fields `string`, `date`, `number`, `linked` → `stringComparator`, `dateComparator`, `numberComparator`, `linkedEntityComparator`, locals `ka`, `kb`, `other` → `kindA`, `kindB`, `isComparableAsEntity`; `DateComparator` `da`, `db`, `partial` → `dateA`, `dateB`, `partialOverlapScore`; `ExactComparator` `va`, `vb` → `normalizedA`, `normalizedB`; `NameComparator.similarity` → `nameSimilarity` (`na`, `nb` → `normalizedA`, `normalizedB`); `LinkedEntityComparator` `same`, `factor` → `isSameEntity`, `labelFactor` |
| `scoring.ComparatorRegistry` | `comparators` → `comparatorByKind`; `of(kind)` → `comparatorFor(comparatorKind)` |
| `scoring.DateInterval` | `dayPrecise` → `isDayPrecise` (record component) |
| `scoring.MultiValueComparison` | `Best` → `BestValuePair`; `bestOver(valuesA, valuesB, comparator, ctx)` → `bestValuePairOf(…, comparisonContext)`; locals `la`, `lb`, `s` → `limitedValuesA`, `limitedValuesB`, `valueScore` |
| `scoring.PairScore` | `(pair, group, score, comparedWeight, evidence, requiredConceptsCovered)` → `(candidatePair, typeGroup, score, comparedWeight, evidence, areRequiredConceptsCovered)`; `Outcome` → `PairScoreOutcome` |
| `scoring.PairScorer` | `resolver`, `comparators`, `sameEntity` → `valueResolver`, `comparatorRegistry`, `denoteSameEntity`; `scorePair(pair)` → `scorePair(candidatePair)`; locals `compared`, `weighted`, `ctx`, `best`, `e`, `requiredCovered` → `comparedConceptNames`, `weightedScoreSum`, `comparisonContext`, `bestValuePair`, `conceptEvidence`, `areRequiredConceptsCovered`; `round(v)` → `roundToFourDecimals(value)` |
| `scoring.PartialDate` | locals `dt`, `m`, `d`, `ym`, `y`, `exact` → `dateTimeMatcher`, `matcher`, `day`, `yearMonth`, `year`, `isDayPrecise` |

**`services.matching.config`**

| Class | Change |
|---|---|
| `ComparatorKind` | `OptionType` → `ComparatorOptionType`; `options()` → `optionTypeByName()`; `fromJson(name)` → `fromJsonName(jsonName)` |
| `MatchingConcept` | **`key` → `conceptName`** (§1); `predicates` → `predicateIris`; `blocking` → `isBlocking`; `numberOption` / `booleanOption` unchanged (`v` → `optionValue`) |
| `CompiledMatchingConfiguration` (was `MatchingConfiguration`) | `groups` → `typeGroups`; `group(id)` → `typeGroup(typeGroupId)`; `hash` → `configurationHash`; `source` → `configurationDto`; `allPredicates()` → `allPredicateIris()` |
| `MatchingDefaults` | `blockingMinimumPairs` → `blockingMinimumPairCount` (the record only; the file key and the DTO field are unchanged, §7) |
| `TypeGroup` | `equivalentTypes` → `equivalentTypeIris`; `requiredConcepts` → `requiredConceptNames`; `order` → `configurationOrder` (the record only; the file keys are unchanged) |
| `MatchingConfigurationLoader` | `IMPLICIT_PREFIXES` → `IMPLICIT_NAMESPACE_BY_PREFIX`; `CANONICAL` → `CANONICAL_JSON_MAPPER`; `parse(json)` / `parse(root)` unchanged; `parseGroup` → `parseTypeGroup`; `normalize(dto)` → `toFullForm(configurationDto)` (it expands CURIEs and fills ids); `isAbsoluteIri(s)` unchanged; `expand(iriOrCurie, prefixes)` / `expandAll` → `expandCurie(iriOrCurie, namespaceByPrefix)` / `expandCuries`; `slug(label)` → `typeGroupIdFromLabel(label)`; `hash(dto)` → `configurationHashOf(configurationDto)`; `compile(dto)` → `compile(configurationDto)`; `copy(dto)` → `deepCopy(configurationDto)`; `orDefault(v, d)` / `doubleOr` → `valueOrDefault(value, defaultValue)` / `doubleOrFallback`; locals `prefixes`, `defaults`, `d`, `groups`, `g`, `e` → `prefixesNode`, `defaultsNode`, `defaultsDto`, `typeGroupsNode`, `typeGroupNode`, `prefixEntry` |
| `MatchingConfigurationWriter` | `toFileJson(dto)` → `toFileJson(configurationDto)`; `compacted(dto)` → `withCuries(configurationDto)`; `compact(iri, prefixes)` → `compactToCurie(iri, namespaceByPrefix)`; `compactAll` → `compactAllToCuries` |
| `MatchingConfigurationValidator` | `DataContext` → `ProjectVocabulary` (`definedTypes()`, `usedTypes()`, `usedPredicates()`, `referencedGroupIds()` → `definedTypeIris()`, `usedTypeIris()`, `usedPredicateIris()`, `typeGroupIdsReferencedByLinks()`); `validate(dto, data)` → `validate(configurationDto, projectVocabulary)`; `validateDefaults(d, r)`, `validateGroup(g, …)` → `validateDefaults(defaultsDto, report)`, `validateTypeGroup(typeGroupDto, …)`; `checkUnit` → `checkUnitInterval`; `label(g)` → `typeGroupLabelOf(typeGroupDto)`; locals `r`, `ids`, `typeToGroup`, `t`, `other`, `referenced` → `report`, `typeGroupIds`, `typeGroupLabelByTypeIri`, `typeIri`, `otherTypeGroupLabel`, `referencedTypeGroupId` |
| `MatchingConfigurationService` | `FILE_NAME` unchanged; `defaultConfiguration` (field and method) → `defaultConfigurationDto`; `cachedProject`, `cachedModified`, `cachedDto`, `compiled` → `cachedProjectName`, `cachedFileModifiedTime`, `cachedConfigurationDto`, `cachedCompiledConfiguration`; `fileOf(projectName)` → `configurationFileOf(projectName)`; `origin()` → `currentConfigurationOrigin()`; **`currentConfiguration()` → `currentConfigurationDto()`; `effectiveConfiguration()` → `compiledCurrentConfiguration()`** (§1); `envelope(dto, origin, data)` → `toEnvelopeDto(configurationDto, configurationOrigin, projectVocabulary)`; `save(dto)` → `saveConfiguration(configurationDto)`; `reset()` → `resetToDefault()`; `exportBytes()` → `exportFileBytes()`; `parseImport(json)` → `parseUploadedConfiguration(json)`; `rawContent`, `restore` deleted (§9); `currentProject()` → `requireOpenProjectName()` |
| `MatchingVocabularyService` | `catalog`, `store`, `configurationService` → `dataSourceDescriptorReader`, `matchingFileStore`, `matchingConfigurationService`; `usedTypesCache`, `usedPredicatesCache`, `cacheProject` → `cachedUsedTypeIris`, `cachedUsedPredicateIris`, `cachedProjectName`; `onDataChanged` → `onProjectDataChanged`; `dataContext()` → `projectVocabulary()`; `usedTypes()` / `usedPredicates()` → `usedTypeIris()` / `usedPredicateIris()`; `refreshCaches()` unchanged; `types()` → `listTypeCandidates()`; `definedTypes()` (IRI → `String[]{label, namespace}`) → `definedTypeByIri()` returning a record `DefinedType(label, namespaceKey)` instead of the array (behaviour-neutral); `predicates(typeIris)` → `listPredicateCandidates(typeIris)`; `newPredicate(iri, prefixes)` → `newPredicateCandidate(predicateIri, namespaceByPrefix)`; `suggestComparator(d)` → `suggestComparatorFor(predicateCandidate)`; `coverage(request)` → `computeTypeGroupCoverage(request)`; `prefixes()` → `namespaceByPrefix()`; `expandTypes(typeIris, prefixes, subclasses)` → `expandTypeIris(typeIris, namespaceByPrefix, areSubclassesIncluded)`; `withAncestors(types)` → `withSuperclassIris(typeIris)`; `values(iris)` → `sparqlIriList(iris)`; `select` / `count` / `longValue` / `total` → `selectRows` / `countResult` / `longValueOf` / `totalUsageCount`; `requireProject()` → `requireProjectOpen()`; locals `defined`, `referenced`, `ns`, `c`, `l` → `definedTypeIris`, `referencedTypeGroupIds`, `namespaceKey`, `ontologyType`, `link` |

### 4.8 Tests

Test classes follow the classes they test: `RdfBackApplicationTests` → `FieldArchiveApplicationTests`;
`MatchClustersTest`, `MatchingConfigurationLoaderTest`, `MatchingServiceScenarioTest`,
`PartialDateTest`, `StringSimilarityTest`, `TypeGroupResolverTest`, `ProjectServiceTest`,
`DataSourceImportTest`, `ImporterPluginScannerTest`, `StoredShapesCompatibilityTest` keep their
names; their bodies follow the renames (`PROJECT` constant → `PROJECT_NAME`, `repo` →
`repository`). `PluginJars`, `testplugins/PluginHelper`, `testplugins/SampleProviders` unchanged.
The test classes are also checked against §0.2 for one-letter names, but no assertion changes.

---

## 5. REST paths and the HTTP contract

### 5.1 Paths (applied with the plan)

The URLs and query parameters already follow the rules of `CLAUDE.md` and **do not change**. Only
a path variable name changes, which is invisible on the wire:

| Endpoint | Change |
|---|---|
| `POST /matching/links/{id}/actions`, `PUT /matching/links/{id}/note` | `{id}` → `{linkId}` (Java parameter `linkId`) |

### 5.2 Contract leftovers (optional phase, both tiers in one commit)

These DTO fields still break the *HTTP contract* rules of `CLAUDE.md` after `components-naming.md`.
Each one changes the backend DTO, the frontend model and its readers together; the stored ones
get a `@JsonAlias` for the old name and a case in `StoredShapesCompatibilityTest`.

| DTO | Field | New | Rule broken | Stored? | Frontend readers |
|---|---|---|---|---|---|
| `MatchingRunSummaryDto` | `notInAnyGroupA/B`, `untypedA/B`, `excludedMatchedA/B` | `notInAnyTypeGroupCountA/B`, `untypedEntityCountA/B`, `alreadyMatchedEntityCountA/B` | counts end with `Count` | **yes** (`data_matching.json`, `runs`) | `models/matching.model.ts` only |
| `ProposalDiffDto` | `added`, `removed`, `unchanged` | `addedCount`, `removedCount`, `unchangedCount` | counts | no | `matching.model.ts`, `matching-preview-panel` |
| `DecisionAgreementDto` | `confirmedAbove`, `confirmedBelow`, `rejectedAbove`, `rejectedBelow` | `confirmedAboveThresholdCount`, `confirmedBelowThresholdCount`, `rejectedAboveThresholdCount`, `rejectedBelowThresholdCount` | counts | no | `matching.model.ts`, `matching-preview-panel` |
| `ConceptCoverageDto` | `entitiesWithValue`, `percent` | `entityWithValueCount`, `percentageOfEntities` | counts | no | `matching.model.ts`, `type-group-editor` |
| `SourceCoverageDto` | `concepts` | `coverageByConceptName` | maps are `…By…` | no | idem |
| `GroupCoverageDto` | class; `sources` | `TypeGroupCoverageDto`; `coverageOfDataSources` | glossary *Type group* | no | idem |
| `CoverageRequest` | `group` | `typeGroup` | idem | no | `matching-settings-http.service.ts` |
| `ConceptEvidenceDto` | `concept` | `conceptName` | it is the concept's name | **yes** (in `MatchLink.evidence`) | `matching-evidence`, `matching-comparison-dialog` |
| `PropertyValuesDto` | `predicate` | `predicateIri` | IRIs end with `Iri` | no | `matching-comparison-dialog` |
| `EntitySideDto` | `properties` | `propertyValues` | | no | idem |
| `EntityNodeDto` | `types` | `typeIris` | IRIs end with `Iris` | **yes** (every link) | `matching.model.ts` and the components showing node types |
| `TypeCandidateDto` / `PredicateCandidateDto` | — | — | already fine | | |
| closed lists sent as `String` | `DataSourceDto.importerStatus`, `ImporterDto.inputKind` / `origin`, `QuestionProposalDto.proposalKind` / `clarificationKind`, `QuestionClarificationDto.kind`, `QuestionHistoryEntryDto.sparqlOperation`, `ConflictDto.kind`, `PairComparisonDto.outcome` | Java enums **serialised with the same values** (`ImporterResolutionStatus`, `InputKind`, `ImporterOrigin`, `ProposalKind`, `ClarificationKind`, `SparqlOperation`, `ConflictKind`, `PairScoreOutcome` + `NO_SHARED_GROUP`); the frontend models become string-literal unions of the same values | closed lists are enums | `sparqlOperation`, `kind` (clarification) stored: same values, nothing to alias | the files listed by `grep importerStatus\|proposalKind\|…` (data-sources-page, nl-query-dialog, nl-query.service, matching components) |

Not renamed: `CardinalityDto.min` / `max` (the usual names of cardinality bounds, read by the
entity editor), `MatchingDefaultsDto` and `TypeGroupDto` fields (they are the keys of the
matching configuration file, exchanged by users, §7), `EncodingOptionDto.id` (it mirrors the
agents' output schema), the `label` fields of `EntitySummaryDto`, `CandidateEntityDto`,
`SameAsDto`, `MentionedEntityDto`, `EntityNodeDto` (an entity's *display name*; renaming them in
the frontend would reopen the components renamed by the two previous plans — possible follow-up).

---

## 6. Documentation

- `GLOSSARY.md`: §2 (new concepts, code names); the *Backend* naming subsection is already there.
- `CLAUDE.md`: every class, package and constant renamed above (the tables *Data model*,
  *Backend component relations*, the sections *Natural-language queries*, *Importers*, *Data
  matching*, *Ontology handling*); the convention bullet "IRI helpers inside services" (`dsIri()` →
  `dataSourceDescriptorIri()`, and `…Graph` for locals); the *Naming* bullet points to the backend
  table of `GLOSSARY.md`; the *Repository layout* table loses `RDF_Back/` and
  `Backend/src/.../example/` (they no longer exist) and `utils/CsvFileHandler.java` if §9 is
  applied; the paragraph on `config/Rdf4jConfig` is deleted (the class no longer exists, §10.12);
  the test command `RdfBackApplicationTests#contextLoads` → `FieldArchiveApplicationTests#contextLoads`.
- `README.md`: `RdfBackApplication`.
- The three design documents `CLAUDE.md` points to (`natural-language-query-dialog.md`,
  `importer-plugins.md`, `data-matching.md`): class names only, with a line at the top
  "Class names updated by `backend-naming.md`". The applied renaming plans
  (`components-naming.md`, `entity-editor-naming.md`) and the other plans are history and stay
  as they are.

---

## 7. Not renamed, and why

| What | Why |
|---|---|
| RDF terms stored in projects (`app:sourceTool`, `app:lastSync`, `app:sourceType`, `app:prefix`, graph IRIs) and their helpers `pSourceTool()`… | stored data; the helper is named after the term |
| File names (`data_matching.json`, `matching-configuration.json`, `natural_language_query_history.json`, `llm-keys.json`, `project-backup.trig`) | on users' disks and in backups |
| `configuration.json` keys, matching configuration file keys (`typeGroups`, `equivalentTypes`, `requiredConcepts`, `maxProposalsPerEntity`, `blockingMinimumPairs`…) | exchanged by users; the format was renamed once already (`components-naming.md` §12.5) |
| `tools.json`, `output-schema.json`, the tool names and arguments, the fields of `AgentAnswer` (`queryType`, `clarifyKind`…) | part of the prompt and of the model's answer: renaming them changes what the agents do |
| `application.properties` keys (`fieldarchive.nlquery.*`, `fieldarchive.importers.*`) | user and Electron configuration |
| The plugin API (`RdfConverterProvider`, `ConverterOptions`, `InputKind`, `OptionDescriptor`) | external library |
| REST URLs, `NlQueryController`, `/nl-query` | consistent with the frontend `NlQueryService` / `nl-query-dialog` renamed recently |
| `RdfEntityService`, `projectPropertyGraphCtx` and the other recent names listed at the top | decided by the previous plans |
| User-facing messages in French ("Aucun projet ouvert.") | `CLAUDE.md`: prefer English for new text, do not mass-translate; they change only when their line is renamed anyway, and then the text is kept |

---

## 8. Order of work and verification

Each line is one commit. After each: `cd Backend && mvn -q compile && mvn test -Dtest='*Test'`
(every test must still pass), and `grep` for the old names (zero hits expected outside the aliases and the
history plans). Renames done with the IDE's *Rename* refactoring (class, method, field,
parameter: it updates every reference and the file name), **never** with a global
search-and-replace for the names of §1: each of those occurrences is renamed by reading it.

1. **Glossary and naming scheme** — `GLOSSARY.md` *Backend* subsection (done with this plan), then §2.
2. **Dead code** (§9), one commit; `mvn test`. Must come before step 4 (`listProjects`).
3. **Packages and classes** (§3.1, §3.2) without touching members; then the docs of §6 for the
   class names. `mvn -q compile`, tests, `grep -rn "RdfContexts\|CTX_META\|NlQueryService\|LlmProvider\|DataSourcePair\|MatchStore\|DataSourceCatalog\|BuiltinOntologyService\|FileImportService\|FileExportService\|GraphReplacingSink\|ProjectsDirectory\|RdfBackApplication" Backend CLAUDE.md README.md`.
4. **`core`, `utils`, controllers, root services** (§4.1–§4.3), the §1 rows of these packages first
   (`importer` → `importerResolution`, the three `prefix`, `iriFromKey`, `graphName`, the name
   functions). Then the method moves of §3.3 (backup split, directory helpers).
5. **Importers** (§4.4).
6. **Questions** (§4.6). Check: `tools.json` / `output-schema.json` untouched (`git diff --stat`
   shows no resource change).
7. **Matching** (§4.7), the §1 rows first (`project`, `dataSource`, `first/second`, `types`,
   `rejected`, `key`, `resolve`, `currentConfiguration` / `effectiveConfiguration`).
   `MatchingServiceScenarioTest` and `StoredShapesCompatibilityTest` must pass unchanged.
8. **DTO Java-side renames** (§4.5) and `CLAUDE.md` conventions bullet.
9. **Optional: HTTP contract leftovers** (§5.2) with the frontend; `ng build`, `npm test`, a
   serialisation check of each changed DTO (`curl` the endpoint), and a `data_matching.json`
   written by the current version read back (aliases).

Behaviour checks after step 7 (and after 9), with the backend and the frontend running:
- create a project, rename it, open another one, reopen it; import a backup, export one;
- create, edit and delete an entity; the editor shows the same values, badges and *Same as*;
- create an external source with `lameta2rico` and with an RDF file; re-sync; a missing plugin
  still shows "⚠" and *Rescan*;
- a question with each available agent (at least the built-in one), Run and Apply; the history
  lists it;
- a matching run, accept / reject / undo, a manual link, the clusters dialog, the settings page
  (validate, preview, export, import);
- the SPARQL page: a SELECT and an UPDATE (bookkeeping triples written).

The renamed code must give **byte-identical** JSON answers on these endpoints (except the
optional §5.2): record a few answers before step 3 (`GET /projects`, `/data-sources`,
`/entities?typeIri=…`, `/entities/by-iri`, `/ontologies/catalog`, `/matching/overview`,
`/matching/links`, `/nl-query/agents`, `/importers`) and `diff` them after step 8.

---

## 9. Dead code to delete (separate commit, behaviour-neutral, optional)

Verified by searching for callers in `Backend/src/main` and `Backend/src/test`:

- `ProjectService.listProjects()` (project names only) and `ProjectService.getCurrentProjectName()`
  (it also builds a `ProjectDto` it never uses).
- `OntologyService.loadDefinedTypesFromFile`, the commented-out `definedTypesCache` /
  `getDefinedTypes`, `metaCtx()`, `ontologyType()`, `requireProjectOpen()`.
- `OntologySchemaExtractor`: the commented `//result.sort(…)`.
- `ProjectJsonFile.rawContent` / `restore`, and their wrappers `NlQueryHistoryService.rawContent` /
  `restore` / `fileOf`, `MatchStore.rawContent` / `restore`, `MatchingConfigurationService.rawContent`
  / `restore` (the backup reads and writes the files with `Files` directly, see §10.8).
- `DataSourceCatalog.graphIri(String)`, `CandidatePair.key()`.
- `utils/CsvFileHandler` (a `@Service` nothing injects; `CLAUDE.md` lists it as a leftover).
- `MatchingExclusions.Reason.ALREADY_MATCHED` is never returned by `reasonFor` (rule 1 is checked
  by `isMatchedIn`): keep the value, it documents rule 1 — or delete it; either is neutral.

---

## 10. Bugs and oddities: description and fix

> **Status (2026-12-12): all 27 fixed** on branch `backend-naming`, one commit per line of §10.5
> (995b875, 2eba5e4, efdef77, b858713, d9a85a8, c62d84b, 6b23e77, 978b325, 489b922, 66006b8,
> 93fb6fa, 95ccd93), each with unit tests (79 backend tests pass, `ng build` passes); item 12 by
> versioning `CLAUDE.md` and `.claude/` (only `.claude/settings.local.json` stays ignored).
> Where the fix differs from the text below:
> - 1: the "better still" solution (`propertyDefinitionByPropertyIri`, built at startup);
>   `getOntologySchema` returns an empty schema, **not cached**, for anything but a key.
> - 2: the frontend also wrote `'internal'` in the type selector (two places, one in a request body
>   the backend ignores, now removed); the source badges show no name for internal values, so no
>   visible change.
> - 6: an unknown position (`-1`) is left out of the `line` / `column` extensions.
> - 8: the files that cannot be restored go to `ImportResultDto.warnings` (the existing list),
>   and `ImportResultDto.message`, set by no code, is removed with `isSuccess` (23). The restore
>   endpoint answers the `ProjectDto`, so these warnings are only logged for the user.
> - 9: the Projects page sent the project's `iriPrefix` back when opening it: it now sends only the
>   name (with 10, `OpenProjectRequest` / `CreateProjectRequest` in both tiers).
> - 10: the Projects page compared the date strings: it now compares instants (old projects keep
>   dates with an offset).
> - 13: the standard namespaces went into the existing `core/RdfNamespaces`
>   (`STANDARD_NAMESPACE_BY_PREFIX` and one constant per namespace) rather than a new
>   `KnownNamespaces`; `MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX` is that map.
>   `IriNames` also has `withoutTrailingSeparator` (the former `OntologyService.normalizedNamespace`).
>   The RiC-O digest keeps its three prefixes (so that it stays byte-identical); the prompts list
>   the standard prefixes first, in the map's order (rico was first).
> - 14: checked byte-identical: the digest (with and without scope notes) and the RiC-O schema; a
>   project's RiC-O graph has the statements and prefixes of the file.
> - 15: without the variable, `main` logs one line and exits with status 1.
> - 16: the fallback maps the former switch to its meaning (0 → none, else 5), not to its value.

Found while auditing and renaming; **none is fixed by the renaming**. Each item gives the problem
(with the code names *after* the renaming), the fix, how to check it, and its risk. "Verified" means
traced through the code; items 1–5 are real bugs, the others oddities or latent problems. Unless said
otherwise a fix touches the backend only and keeps the HTTP contract.

### 10.1 Correctness

1. **No property definition for any non-RiC-O property** (verified). `OntologyService.getPropertyDefinition`
   computes `normalizedNamespace(normalizedNamespaceOf(propertyIri))` (no trailing `#` / `/`) and
   passes it to `getOntologySchema`, which looks it up as a **namespace key** of `configuration.json`.
   Every key except RiC-O's keeps its separator (`http://xmlns.com/foaf/0.1/`, `…/skos/core#`…): the
   lookup fails, an empty `OntologySchemaDto` is cached under the normalized key, and
   `EntityPropertyDto.propertyDefinition` is null for every FOAF, SKOS, PNV, BIO, BIBO and BIBFRAME
   property (no range, datatype nor cardinality in the editor). A comment marks the place.
   **Fix.** In `OntologyService`, build once (after `preloadOntologySchemas`) a
   `Map<String, String> namespaceKeyByNormalizedNamespace` from the keys of `configuration.json`, and
   in `getPropertyDefinition` look the schema up with
   `getOntologySchema(namespaceKeyByNormalizedNamespace.get(normalizedNamespace))` (null → null).
   Better still, index the property definitions once: `propertyDefinitionsByPropertyIri` built at
   preload, and `getPropertyDefinition` reads it. Remove the comment. Never call `getOntologySchema`
   with anything but a key (its Javadoc says so), so that no empty schema is cached under a wrong key.
   **Test.** Unit test on `OntologyService`: `getPropertyDefinition("http://xmlns.com/foaf/0.1/name")`
   is not null and has its domain; same for a SKOS property; RiC-O unchanged. Browser: an entity with
   a `foaf:` property shows the widget of its range.
   **Risk.** The editor starts rendering these properties with their definitions (cardinality may now
   limit the number of values shown as editable): check a FOAF entity in the editor.

2. **Wrong `dataSourceShortName` for internal values and types** (verified). `RdfEntityService.getEntity`
   sets `dataSourceShortName = "internal"` for every statement of the internal graph, whereas the
   internal source is named `<projectName>_internal` (and `SameAsDto.dataSourceShortNames`,
   `CandidateEntityDto.dataSourceShortName` give real short names). The frontend writes the same literal
   `'internal'` on the values it creates (`entity-editor-dialog.component.ts`, five places), so the
   badges agree today, but the field does not hold a short name.
   **Fix.** In `getEntity`, use `dataSourceService.internalDataSourceShortName()` (read once per call,
   with `dataSourceShortNameByGraph`) instead of the literal. In the frontend, the five places use the
   short name of the internal source, read once with the data sources (`DataSourceHttpService`, kind
   `INTERNAL`); the source badge already shows *internal* from `dataSourceKind`, so its text does not
   change. Same in `UsageProfileService.dataSourceLabelByGraphIri`, where `"internal"` is a label for
   the prompt and stays: rename nothing there, it is not a short name.
   **Test.** `GET /entities/by-iri` of an internal entity: its values carry `<project>_internal`.
   Browser: add a value, save, reopen: same badges.
   **Risk.** Low; grep the frontend for `dataSourceShortName === 'internal'` before changing (none
   today).

3. **500 when a property is sent with `values: null`** (verified).
   `RdfEntityService.replaceInternalPartOfEntity` calls `property.values.isEmpty()` before testing
   `property.values != null`, and removes the property twice.
   **Fix.** One `connection.remove(entity, predicate, null, internalGraph)`, then
   `if (property.values != null && !property.values.isEmpty()) addPropertyValues(...)`.
   **Test.** `PUT /entities/by-iri` with `{"properties":[{"predicateIri":…,"valueKind":"LITERAL","values":null}]}`
   answers 200 and removes the property's internal values.
   **Risk.** None.

4. **Connection leaked by every backup restore** (verified). `BackupService.restoreBackupZip` ends
   with `ImportResultDto.successful(repository.getConnection().size())`: the connection is never closed
   (the native store keeps it until shutdown).
   **Fix.** Read the size inside a try-with-resources:
   `try (RepositoryConnection connection = repository.getConnection()) { size = connection.size(); }`.
   **Test.** Restore a backup twice, then delete the project: no "connection still open" warning in
   the log at shutdown.
   **Risk.** None.

5. **`importedTripleCount` of a Turtle import is the size of the whole graph** (verified).
   `InternalDataSourceTurtleService.importTurtleIntoGraph` answers `connection.size(targetGraph)` after
   the import (the local is now named `targetGraphSizeAfterImport` to make it visible), not the number
   of triples read.
   **Fix.** Wrap the `RDFInserter` in a counting handler, as `SourceGraphInserter` does (reuse it:
   `new SourceGraphInserter(connection, targetGraph)` then `insertedStatementCount()`), and answer that
   count; rename the local accordingly.
   **Test.** Import a 3-triple Turtle file into a non-empty internal source: `importedTripleCount` is 3.
   **Risk.** The snackbar of the Projects page shows a smaller number (the right one).

6. **Export failures are not Problem Details.** `BackupService.writeBackupZip` and
   `InternalDataSourceTurtleService.writeInternalDataSourceAsTurtle` throw `ImportException` (for an
   export, and for "No project opened"); `ApiExceptionHandler` has no handler for it and the controller
   does not catch it on these two endpoints: the client gets Spring's default 500.
   **Fix.** "No project opened" → `BadRequestException` (400, as everywhere else); a write failure →
   `ServerErrorException("Export failed", e)`. Then `ImportException` is only an import error: add
   `@ExceptionHandler(ImportException.class)` → 400 with its message (and its line/column as Problem
   Detail extensions `line`, `column` when present), and remove the `catch (ImportException e)` blocks of
   `ProjectController` that do the same by hand.
   **Test.** `GET /projects/current/backup` with no project open answers 400 `application/problem+json`.
   **Risk.** None for the UI (it already shows the `detail` of any error).

7. **`deleteDataSource` bypasses `ApiExceptionHandler`.** Refusing to delete the internal source throws
   `ResponseStatusException(CONFLICT, "La source interne ne peut pas être supprimée")`; every other
   conflict uses `ConflictException`, which also carries a redundant `@ResponseStatus`.
   **Fix.** `throw new ConflictException("The internal data source cannot be deleted.")`; compare with
   the internal source's short name exactly (not `equalsIgnoreCase`, short names are case-sensitive
   elsewhere); remove `@ResponseStatus` from `ConflictException`.
   **Test.** `DELETE /data-sources/<project>_internal` answers 409 Problem Details.
   **Risk.** The message becomes English (the UI shows it as is).

### 10.2 Data and storage

8. **Two ways to read and write the project files.** `ProjectJsonFile` writes atomically under a lock,
   but `BackupService` reads the history and matching files with `Files.readAllBytes` and restores them
   with `Files.write` (not atomic, no lock), and swallows a failed history restore with `System.err`.
   **Fix.** Give `ProjectJsonFile` back two methods used only by `BackupService`: `rawBytesOrNull(projectName)`
   and `restoreFromBackup(projectName, bytes)` (temporary file + atomic move, synchronized), exposed by
   `QuestionHistoryService`, `MatchingFileStore` and `MatchingConfigurationService` (the latter is not a
   `ProjectJsonFile`: give it the same two methods over its file). `BackupService` iterates over these
   three instead of naming file names. A failed restore is logged with SLF4J and reported in the
   answer (§10.23).
   **Test.** Backup → restore round trip (existing manual check); a unit test that a restore leaves no
   `.tmp` file.
   **Risk.** Low.

9. **`iriPrefix: "NOT_FOUND"` sent as a prefix.** `ProjectService.listProjects` puts this sentinel in
   `ProjectDto.iriPrefix` when a store cannot be read.
   **Fix.** `iriPrefix = null` and a new field `ProjectDto.isUnreadable` (true in that case); the
   Projects page shows "unreadable store" in the list and disables *Open*. (HTTP contract: add the
   field to `models/project.model.ts`.)
   **Test.** A project directory with a corrupted `store/` is listed with `isUnreadable: true`.
   **Risk.** Low.

10. **Opening a project changes its `modifiedAt`.** `openProject` → `writeProjectProperties` rewrites
    `dcterms:modified` on every open (and overwrites description and prefix when the open request
    carries them; the UI sends neither).
    **Fix.** Split `writeProjectProperties` into `writeNewProjectProperties` (creation: label,
    created, modified, description, prefix) and `refreshProjectLabel` (open: the label only, in case of
    a rename); `openProject` ignores `description` and `iriPrefix` (and `OpenOrCreateProjectRequest` is
    split into `OpenProjectRequest {projectName}` and `CreateProjectRequest {projectName, description,
    iriPrefix}`). `dcterms:modified` of the project is then written by `updateProject` and by
    `InternalDataBookkeeping.refreshInternalDataSourceModifiedDate` (same date as the internal source).
    **Test.** Open a project twice: `modifiedAt` unchanged; edit an entity: `modifiedAt` changes.
    **Risk.** The default sort of the Projects page ("modified") changes meaning (last edit instead of
    last open): say so in the release notes.

11. **`GET /ontologies/catalog` with no open project fails with a 500** (null repository).
    **Fix.** In `OntologyService.getOntologyCatalog`, when `!ProjectContext.isProjectOpen()`, answer the
    catalog with empty `usedTypeIris` (the rest does not depend on a project) — or throw
    `BadRequestException("No project is open.")`. The first is better: the catalog is also useful
    before opening a project.
    **Test.** `GET /ontologies/catalog` after `POST /projects/close` answers 200.
    **Risk.** None.

12. **`CLAUDE.md` described code that no longer existed** (`config/Rdf4jConfig`, `RDF_Back/`,
    `example/`). **Fixed** with the renaming (§6). Remaining: `CLAUDE.md` and `.claude/` are
    git-ignored, so the documentation of the code is not versioned with it. **Fix (decision for the
    owner):** stop ignoring `CLAUDE.md` (it is the developer documentation) and keep ignoring
    `.claude/` settings only, or move the design notes to `Doc/`.

13. **Helpers duplicated with different rules.** Seven CURIE prefix → namespace maps
    (`RdfEntityService.NAMESPACE_BY_CURIE_PREFIX` maps **`ric`**, so `rico:Person` is refused by the
    entity endpoints while `ric:Person` works; `NamespacePrefixes`; `AgentPromptBuilder` and
    `RicoDigestService` ad-hoc maps; `MatchingConfigurationLoader.IMPLICIT_NAMESPACE_BY_PREFIX`;
    `MatchingService` / `MatchingVocabularyService` per call), and five local-name functions that cut
    after the first `#` (`OntologyService.localNameOf`, `OntologySchemaExtractor.localNameOf`) or after
    the last `#` or `/` (`NamespacePrefixes.localNameOf`, `RdfEntityService.mintEntityIri`).
    **Fix.** A `core/KnownNamespaces` class: the standard prefixes (`rdf`, `rdfs`, `owl`, `xsd`,
    `dcterms`, `skos`, `foaf`, `rico`) as one immutable `NAMESPACE_BY_PREFIX`, used by all of them
    (each adds its own: configured ontologies, data namespaces, the configuration file's prefixes).
    `RdfEntityService` keeps accepting `ric:` (old clients) and accepts `rico:`. A `core/IriNames` class
    with one `localNameOf(iri)` (after the last `#`, else after the last `/`), one
    `namespaceWithSeparatorOf(iri)` and one `normalizedNamespaceOf(iri)`, used everywhere.
    **Test.** Unit tests of `IriNames` on `http://x/a#b`, `http://x/a/b`, `urn:x:y`, `http://x/a#b/c`;
    `POST /entities` with type `rico:Person` succeeds.
    **Risk.** The local name of an IRI with a `/` after a `#` changes in the catalog (none in the shipped
    ontologies; check with a test over the parsed files that no local name changes).

14. **RiC-O is parsed three times** (into each project by `RicoOntologyGraphService`, for its schema by
    `OntologyService`, for the digest by `RicoDigestService`, the last one with an empty base IRI).
    **Fix.** A `RicoOntologyModel` component parses `ontologies/rico.rdf` once (base IRI = the RiC-O
    namespace) and holds the `Model`; the three services read it (`RicoOntologyGraphService` adds it to
    the RiC-O graph with `connection.add(model, graph)`).
    **Test.** The catalog, the digest (`RicoDigestService.digestText()` byte-identical) and a new
    project's RiC-O graph size are unchanged.
    **Risk.** Startup memory slightly lower; none functional.

15. **`FIELD_ARCHIVE_DATA` read in three places, and checked too late.** `FieldArchiveApplication.main`
    checks it after `SpringApplication.run`, i.e. after every bean (the importer registry included)
    has started; `ApplicationConfigurationDirectory` and `ImporterRegistry.defaultUserPluginDirectory`
    read it again.
    **Fix.** Check it first in `main` (before `run`), and make `ApplicationConfigurationDirectory` the
    only reader (`applicationConfigurationDirectory()`, `projectsDirectory()`, `settingsDirectory()`,
    `userPluginDirectory()`); `ImporterRegistry`'s Spring constructor receives it (the
    `Path, Path` constructor of the tests stays).
    **Test.** Starting without `FIELD_ARCHIVE_DATA` fails at once with the message, before any bean log.
    **Risk.** None.

### 10.3 Natural-language questions

16. **`fieldarchive.nlquery.sample-entities` is an int used as a switch** (`> 0`); the prompt shows at
    most 5 types, one entity each, whatever its value.
    **Fix.** Use it as the number of sample types (replace the hard-coded `5` in
    `AgentPromptBuilder.sampleEntitiesSection`), rename the field `sampleEntityTypeCount` and the
    property `fieldarchive.nlquery.sample-entity-types` (keep reading the old property name as a
    fallback: `@Value("${fieldarchive.nlquery.sample-entity-types:${fieldarchive.nlquery.sample-entities:1}}")`).
    Default 5 keeps today's prompts identical.
    **Test.** With the property set to 2, the project part of the prompt has 2 samples (debug log).
    **Risk.** None with the default.

17. **Invalid characters accepted in a data source short name.** `validateDataSourceShortName` only
    refuses spaces; `/`, `#`, `<`, `>`, `"` end up in `urn:datasource:<shortName>` and in
    `app:/datasource/<shortName>`.
    **Fix.** The same rule as project names: `[A-Za-z0-9_-]+`, with a readable 400. Existing sources
    with other names keep working (the check applies to creation only: call it in
    `createInternalDataSource` / `createExternalDataSource`, and a lighter non-blank check elsewhere).
    **Test.** `POST /data-sources/external` with short name `a/b` answers 400.
    **Risk.** None for existing data.

18. **A second internal source can be created** with `POST /data-sources/internal`;
    `internalDataSourceDescriptor` then returns whichever comes first. Only the frontend prevents it
    (`data-sources-page`, `hasInternalDataSource`, which lets a project without one create it).
    **Fix.** Keep the endpoint (the Datasources page uses it to give a project its internal source
    back); `createInternalDataSource` refuses with a `ConflictException` (409) when
    `internalDataSourceDescriptor(connection)` is not null, inside the same connection as the write.
    **Test.** A second `POST /data-sources/internal` answers 409 Problem Details; on a project whose
    internal source was removed by hand from the metadata graph, the page can still create one.
    **Risk.** None.

19. **`System.out` / `System.err` / `printStackTrace`** in `ProjectJsonFile`, `ApiKeyStore`,
    `BackupService`, `AgentPromptBuilder`, `RicoDigestService`, `QuestionHistoryService`, `BuiltinAgent`,
    `MatchingService`, `OntologyService.loadOntologiesParameters`.
    **Fix.** A `LOGGER` (SLF4J) in each class, `LOGGER.warn(message, exception)`; `printStackTrace` →
    `LOGGER.error`. In packaged mode the log file is then the only place (Electron already captures
    stdout, nothing lost).
    **Test.** `grep -rn "System\.\(out\|err\)\|printStackTrace" Backend/src/main` → nothing.
    **Risk.** None.

20. **Agent ids hard-coded** (`"claude"`, `"openai"`) in `QuestionTranslationService.saveApiKey` /
    `deleteSavedApiKey` and `ApiKeyStore.ENVIRONMENT_VARIABLE_BY_AGENT_ID`, besides each agent's `id()`.
    **Fix.** Add `String apiKeyEnvironmentVariable()` to `LlmAgent` (`null` for `LocalModelAgent`);
    `QuestionTranslationService` accepts a key for an agent iff it is an `LlmAgent` with a non-null
    variable; `ApiKeyStore.apiKeyOf(agentId, environmentVariable)` takes the variable from the agent.
    **Test.** Saving a key for `local` or `builtin` answers 400 as today; for `claude` works.
    **Risk.** None.

21. **Target IRI compared untrimmed.** `QuestionTranslationService.toProposalWithMintedIris` tests
    `checkedSparql.writtenSubjectIris.contains(agentAnswer.targetEntityIri)` with the raw value but
    trims it everywhere else: a target written with spaces by a model is replaced by the first written
    subject.
    **Fix.** Use the trimmed `targetEntityIri` local in that test.
    **Test.** Unit test of `toProposalWithMintedIris` (make it package-private) with
    `targetEntityIri = " <iri> "`-like padding: the target is kept.
    **Risk.** None.

### 10.4 Data model consistency

22. **Dates in three forms, and two rules for `dcterms:created`.** Entities get `xsd:dateTime`
    literals (`Instant.toString()`), data sources plain strings (`OffsetDateTime.toString()`), the
    project's `dcterms:created` a plain `LocalDate` string; a SPARQL update adds `dcterms:created` only
    to subjects having an `rdf:type`, the editor always.
    **Fix.** One `InternalDataBookkeeping.nowLiteral()` (`xsd:dateTime`, `Instant` in UTC) used by every
    writer (entities, data sources, project, imports' `app:lastSync`); readers already read
    `stringValue()`, so both forms keep being read (`DataSourceDescriptorReader.instantOrNull` accepts
    both). Decide the `created` rule: an entity is created when it first gets statements in the internal
    graph, typed or not — so drop the `rdf:type` condition in
    `writeBookkeepingTriplesAfterSparqlUpdate` (the editor cannot create an untyped entity anyway).
    **Test.** Unit test: after create / SPARQL insert / import, every date literal of the internal and
    metadata graphs is an `xsd:dateTime`.
    **Risk.** Old projects mix both forms until rewritten: harmless (strings compare the same way).

23. **`ImportResultDto.isSuccess` is always true** (a failure is an exception).
    **Fix.** Remove the field (backend and `ImportResult` model of the frontend; no reader tests it —
    check with grep), or give it a meaning: `isPartial` when there are warnings. Prefer removing.
    Use the freed `message` for the restore warnings of §10.8.
    **Test.** `ng build`; the snackbars after imports unchanged.
    **Risk.** None.

24. **`PUT /projects/{name}` may answer 200 with an empty body.** `ProjectController.updateProject`
    looks the renamed project up in `listProjects()` and answers `orElse(null)`.
    **Fix.** `ProjectService.updateProject` returns the `ProjectDto` it wrote (read with
    `readProjectProperties` on the repository it already holds); the controller answers it.
    **Test.** Rename a project that is not open: the answer is its `ProjectDto` with the new name.
    **Risk.** None.

25. **`createManualLink` opens one repository connection per node** in its validation loop.
    **Fix.** One `try (RepositoryConnection connection = …)` around the loop.
    **Test.** Existing `MatchingServiceScenarioTest` manual-link case.
    **Risk.** None.

26. **Outcome and pseudo-statuses.** `PairComparisonOutcome` adds `NO_SHARED_GROUP` to the three values
    of `PairScoreOutcome` (now explicit since §5.2, fine); `SourcePairOverviewDto.linkCountByStatus`
    mixes `MatchStatus` names with `toReview`, `superseded`, `orphaned`.
    **Fix.** Split the map: `linkCountByStatus` (`Map<MatchStatus, Integer>`) and three fields
    `toReviewLinkCount`, `supersededLinkCount`, `orphanedLinkCount`; frontend `source-pair-list` and
    `matching-review-panel` read them. (HTTP contract change, both tiers.)
    **Test.** `GET /matching/overview`: same numbers, new places; review-panel tab counts unchanged.
    **Risk.** Low (two components).

27. **`ExclusionReason.ALREADY_MATCHED` is never returned** by `exclusionReasonFor` (rule 1 is checked
    by `hasCounterpartIn`, counted as `alreadyMatchedEntityCountA/B`).
    **Fix.** Delete the value, and say in the Javadoc of `MatchingExclusions` that rule 1 is applied
    per entity by `CandidateGenerator.eligibleProfiles`, rules 2–4 per pair.
    **Test.** Compile; `MatchingServiceScenarioTest`.
    **Risk.** None.

### 10.5 Order of work

Each line is one commit, with `mvn test` (and `ng build` + `npm test` when the frontend changes):

1. Bugs 3, 4, 21, 25 (one-line fixes, no visible change).
2. Bug 1 (property definitions), with its test; browser check of a FOAF and a SKOS entity.
3. Bugs 6, 7, 11, 24 (error answers and endpoints), with `curl` checks.
4. Bug 5 (Turtle import count) and 23 (`isSuccess`, frontend).
5. Bugs 2 (internal short name, frontend) and 9 (unreadable store, frontend).
6. Bugs 17, 18 (data source short names, second internal source).
7. Bugs 13, 14, 15 (shared helpers: `KnownNamespaces`, `IriNames`, `RicoOntologyModel`, the data
   directory), with the "no local name changes" test first.
8. Bugs 8, 19 (project files, logging), 20 (agent keys), 16 (sample entities), 27.
9. Bugs 10 and 22 (dates: decide the meaning of *modified* first), 26 (overview counts, frontend).
10. Item 12: decision on versioning `CLAUDE.md` and the design notes.
