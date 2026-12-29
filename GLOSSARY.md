# Glossary

The concepts implemented by FieldArchive and reflected in its pages, dialogs and parameters.
Terms in *italics* inside a definition have their own entry. Code names (components, files,
RDF terms) are given in `code` so that a term can be found in the sources.

- [Aim and core objects](#aim-and-core-objects)
- [Projects and storage](#projects-and-storage)
- [Data sources](#data-sources)
- [Importers](#importers)
- [Ontologies](#ontologies)
- [Ontology parameters](#ontology-parameters)
- [Entities and editing](#entities-and-editing)
- [Data matching](#data-matching)
- [Files](#files)
- [Questions in natural language](#questions-in-natural-language)
- [Pages](#pages)
- [Dialogs](#dialogs)

## Aim and core objects

- **FieldArchive** — a desktop application for describing the archives of linguistic
  fieldwork (recording sessions, recordings and their files, participants, places,
  languages…) as RDF, mainly with the *RiC-O* ontology. It brings together metadata already
  produced by other tools (*external data sources*) and lets the user complete and link it
  in an editable source of their own (the *internal data source*), within one *project*.
- **RDF** — the data model of the application: every piece of information is a *triple*
  (subject, predicate, object). Subjects and predicates are IRIs; objects are IRIs or
  literals (text, dates, numbers…).
- **Triple** (statement) — one RDF assertion, e.g. "this recording — has creator — this
  person". The *Datasources* page shows the number of triples of each data source.
- **IRI** — the global identifier of an *entity*, a type or a property, e.g.
  `https://www.ica.org/standards/RiC/ontology#Person`. The entity editor shows the IRI of the
  entity under its name.
- **Named graph** (context) — a named subset of the triples of a project. The application
  keeps each *data source* in its own named graph, and its own bookkeeping in *metadata
  graphs*, so that each triple can be traced back to where it comes from.
- **Triple store** — the RDF database of a project (an RDF4J native store on disk). There is
  one store per project and no other database.
- **RiC-O** (Records in Contexts – Ontology) — the archival description ontology of the
  International Council on Archives, the reference ontology of FieldArchive. It is always
  loaded in every project, comes first in the *TypeNavigator* and in the *ontology tabs*,
  and is the only ontology read by the *agents* of the natural-language questions.
- **Saved query** (code: `SavedQuery`, `SavedQueryDto`, `SavedQueryService`) — a SPARQL text (SELECT or UPDATE)
  with a unique name (case and surrounding spaces ignored), a description, its *query placeholders* and its *query
  run statistics*, kept in the project file `saved_sparql_queries.json` (part of the backup). The rules of names
  and replacements are those of the manual, *Saved queries*.
- **Query run statistics** (code: `firstRunAt`, `lastRunAt`, `runCount`) — of a saved query: a run counts whenever
  the name field of the SPARQL page holds its name (`savedQueryName` in `SparqlRunRequest`), whatever the text.
- **Demo query** (code: `DemoQuery`, `DemoQueryDto`, `DemoQueryService`) — a sample query shipped with the
  application (`resources/sparql/demo-queries.json`); loading one leaves the name empty.
- **Query placeholder** (code: `QueryPlaceholder`, `QueryPlaceholderDto`, `QueryPlaceholderKind`,
  `shared/utils/query-placeholders.ts`) — a value left for the user in a query, written `{{name}}`, of a kind
  (ENTITY, TYPE, PROPERTY, DATA_SOURCE, TEXT) declared by the query or guessed from the name; replaced by the SPARQL
  term of its value before the run.
- **SPARQL result table** (code: `sparql-result-table`, `SparqlSelectResultDto`, `SparqlResultCellDto`) — the typed
  result of a SELECT: per cell its value kind, datatype, language and, for an IRI that is an entity (a subject in a
  data source), its display name, which opens the entity editor; sorted, filtered, exported as CSV, TSV or SPARQL
  results JSON.
- **Prefix declarations** (code: `PrefixDeclarationDto`, `SparqlPrefixService`, `GET /sparql/prefix-declarations`)
  — the prefixes the SPARQL page can declare: standard, configured, `app:`, and generated for the other namespaces
  of the project's data, each marked as used in the project or not.
- **SPARQL** — the query language of RDF. The *SPARQL page* runs SELECT queries (read) and
  UPDATE operations (write); the *natural-language questions* are translated into SPARQL.

## Projects and storage

- **Project** — a self-contained archive description: its own *triple store*, its
  *internal data source*, its *external data sources* and its data matching. Only one
  project is open at a time; opening a project closes the previous one. Its name appears in
  the header.
- **Project prefix** — the IRI namespace of a project (`app:prefix`, e.g.
  `http://demo.local`). IRIs of new entities are built from it
  (`<prefix>/<type>/<uuid>`), and so is the default *base IRI* of an external data source.
- **Project property graph** — the named graph of a project that describes the project
  itself: its name (`rdfs:label`), description, creation and modification dates and *project
  prefix*. Graph IRI: `http://cnrs.lacito/app#/projects#<name>/metadata`. The modification date
  is that of the last change of the project's data or of its name or description; opening the
  project does not change it. It also holds what must not be in the data: the absolute path (`rdf:value`) and the
  settings of the *defined folders*, and the *files settings*. It is part of the *backup*, not of the *internal export*.
- **Metadata graph** — the named graph that describes the content of the project: the
  descriptor of each *data source* (short name, graph, kind, editability, path, *importer*,
  *importer options*, *base IRI*, last synchronisation, *last import*) and the declared
  ontology namespaces. Graph IRI: `http://cnrs.lacito/app#/context/metadata`. Not to be
  confused with the *project property graph*.
- **Application configuration directory** (data directory, `FIELD_ARCHIVE_DATA`, code:
  `ApplicationConfigurationDirectory`) — the
  per-user directory where FieldArchive keeps its data, at the standard location of the
  operating system for application data (`~/Library/Application Support/…` on macOS,
  `%APPDATA%\…` on Windows, `~/.config/…` on Linux). It contains `projects/` (one directory
  per project), `ricImporterPlugins/` (the *user plugin directory*) and `settings/` (the API
  keys saved from the question dialog). The ontology files and the *ontology parameters*
  are **not** there: they are shipped inside the application.
- **Project directory** — `projects/<name>/` in the *application configuration directory*:
  the triple store (`store/`), the *matching links* (`data_matching.json`), the *matching
  configuration* (`matching-configuration.json`, when it differs from the default) and the
  *question history* (`natural_language_query_history.json`). These three files are the
  *backed-up project files* (code: `BackedUpProjectFile`): a backup carries them as they are.
- **Backup** (code: `BackupService`, `ProjectHttpService.exportProjectBackupZip` / `restoreProjectBackupZip`) — a zip of a project, made and restored from the *Projects* page: the
  *internal data source*, both metadata graphs and the `owl:sameAs` graph of the data
  matching as TriG, plus the matching links and configuration and the question history.
  External data sources and RiC-O are not in a backup: after a restore, the external sources
  must be *re-synchronised* (until then their matching links show as *orphaned*).
- **Internal export** (code: `InternalDataSourceTurtleService`) — the *internal data source* alone, as a
  Turtle file.

- **Open project** (code: `ProjectContext`) — the single project whose store is open; every
  service works on it, and a request without one is refused (`requireOpenProjectName`).
- **Active project** (code: `ProjectHttpService.activeProject$`, `reloadActiveProject()`) — the *open
  project* as the frontend knows it, published to every page; `null` when none is open.

## Data sources

- **Data source** — a set of triples of a project kept in its own *named graph*, with a
  descriptor in the *metadata graph*. Identified by its *short name*. Each value shown in
  the entity editor carries a *source badge* naming the data source it comes from.
- **Short name** — the identifier of a data source, unique in the project. It names the
  graph (`urn:datasource:<shortName>`) and cannot be changed once the source exists.
- **Internal data source** — the single editable data source of a project, named
  `<projectName>_internal`. Everything created or edited in FieldArchive (entities, types,
  property values, SPARQL updates) is written there, and only there.
- **External data source** — a read-only data source filled by an *import* from data
  produced by another tool: an RDF file, or a folder or file read by an *importer plugin*
  (e.g. a lameta project). Its triples are never edited in FieldArchive; they are replaced
  as a whole at each *re-synchronisation*. An entity may have triples in an external source
  and in the internal source at once: the external values are shown read-only, and the user
  completes the entity in the internal source.
- **Synchronisation** (re-sync, re-import) — replacing the content of an external data
  source with a new import from its recorded *path* (or a new file). It runs in one
  transaction: if the import fails, the previous content is kept.
- **Path** (source location) — the file or folder an external data source was imported
  from, recorded so that it can be re-synchronised without choosing it again. A source imported
  from a *defined folder* has no path of its own: it refers to the folder (`app:definedFolder`), whose
  path is read at each synchronisation.
- **Editable** — the property of a data source whose triples can be changed in the
  application: the internal data source is editable, external data sources are not.
  Likewise, an *entity* is editable when it has at least one triple in the internal source.

- **Data source descriptor** — the subject `app:/datasource/<shortName>` of the *metadata graph*
  that describes a data source: short name, display name, kind, graph, path, importer… (code:
  `dataSourceDescriptorIri`, `internalDataSourceDescriptor`, `DataSourceDescriptorReader`).
- **Data source kind** — internal or external (`DataSourceKind`), stored as the literal
  `app:sourceType` "internal" / "external". Not a *type*.
- **Internal graph / data source graph** — the named graph of the internal data source, of one data
  source (`urn:datasource:<shortName>`); in the code `internalGraph`, `dataSourceGraphCtx(shortName)`.
- **Published data sources** (code: `DataSourceHttpService.dataSources$`, `reloadDataSources()`) — the
  list of data sources the *Datasources* page shows, published again after every change.
- **External data source to create** (code: `ExternalDataSourceToCreate`) — what the Datasources form
  gives to create an external source: the form value, the file to upload, the *importer settings*.

## Importers

- **Importer** — the way an external data source is filled, chosen in the *Import with*
  drop-down of the *Datasources* page: an *importer plugin*, or *Sync with an RDF file*.
  Recorded in the source's descriptor (`app:sourceTool`).
- **Sync with an RDF file** — the built-in importer: reads an RDF file (Turtle, RDF/XML,
  N-Triples, TriG, JSON-LD…, the format being guessed from the file extension). Triples of
  a quad file are all moved into the source's graph.
- **Importer plugin** — a jar that converts the data of another tool into RDF (RiC-O) for
  FieldArchive, implementing the *ricImporterPlugin* API (`RdfConverterProvider`). Its
  output is streamed directly into the source's graph, with no intermediate file. The
  plugin `lameta2rico`, for lameta projects, is bundled with the application.
- **Plugin input kind** — whether a plugin reads a file, a folder or either
  (`InputKind`); it decides whether the form offers *Choose file…* or *Choose folder…*.
- **Plugin directories** — the two directories scanned for plugins, at startup and on
  *Rescan*: the bundled one (`ricImporterPlugins` next to the backend, shipped with the
  application) and the *user plugin directory*, `ricImporterPlugins/` in the *application
  configuration directory*. When both contain a plugin with the same name, the user's one
  is used. Each jar (or each subdirectory of jars) is one plugin.
- **Rescan** — reloads the plugin directories without restarting the application, e.g.
  after dropping a plugin in the user plugin directory.
- **Plugin problem** — a jar that could not be loaded (not a valid jar, no plugin inside,
  duplicate or reserved name, missing classes); listed on the *Datasources* page instead
  of stopping the application.
- **Missing plugin** — an external data source whose recorded importer matches no loaded
  plugin (for instance a plugin removed, or an older value such as "Gramps"). Marked "⚠" in
  the source list; its edit panel disables the drop-down and offers *Open the plugin
  directory*, *Rescan* and *Turn the value to raw RDF* (switch the source to *Sync with an
  RDF file*).
- **Importer options** — the parameters declared by a plugin (name, description, default
  value), edited per data source; only the values that differ from the default are stored.
  An importer that declares `definedFolderIri` is imported from a *defined folder*, chosen in place of a
  path (`isDefinedFolderRequired`); this folder is not shown among the options.
- **Base IRI** — the namespace a plugin uses to build the IRIs of the entities it creates.
  Prefilled with `<project prefix>/source/<shortName>` and editable, it should not change
  after the first import: the same input then always yields the same IRIs, which keeps the
  internal triples and the matching links that point to them valid. A warning is shown when
  it is changed.
- **Last import** — what the last import recorded: importer and its version, number of
  triples, date, input, and the *import warnings*. Shown in the detail panel of the source.
- **Import result** (code: `ImportResult`, `ImportResultDto`) — what one import answers: the
  number of triples imported and the *import warnings*. (*Last import* is the recorded one;
  the import result is shown right after an import.)
- **Import warnings** — the problems reported by a plugin while converting (e.g. a field it
  could not interpret); the import still succeeds. Shown after the import and in *Last
  import*.

- **Stored importer value / importer resolution** — the raw `app:sourceTool` literal of a source,
  and what it resolves to: *Sync with an RDF file*, a loaded plugin, or a *missing plugin*
  (`storedImporterValue`, `ImporterResolution`, `ImporterResolutionStatus`).
- **Plugin unit** — one jar, or one subdirectory of jars, of a plugin directory: it gets its own
  class loader (`ImporterPluginScanner.loadPluginUnit`).
- **Import parameters** (code: `ImportParameters`) — what one (re-)import uses: importer, importer
  options, base IRI, path or uploaded file; each one left out means "as recorded for the source".
- **Importer settings** (code: `ImporterSettings`) — the importer, its options and base IRI chosen in
  the form, sent on creation and on sync.

## Ontologies

- **Ontology** (vocabulary) — a set of types (classes) and properties identified by a
  namespace, e.g. RiC-O, FOAF, SKOS. Types are given to entities with `rdf:type`.
- **DefinedOntologies** — the ontologies the application understands: those having
  **both** an ontology file (OWL/RDFS) and an entry in the *ontology parameters* file, both
  shipped with the application (`Backend/src/main/resources/ontologies/`). An ontology with
  only one of the two is ignored. Currently: RiC-O, FOAF, SKOS, PNV, BIO, BIBO, BIBFRAME, and the Dublin Core
  vocabularies: the fifteen elements (`dc`), the DCMI Metadata Terms (`dcterms`) and the DCMI Type Vocabulary
  (`dcmitype`).
  Only their types and properties can be offered in the *TypeSelectorDialog* and the
  *PropertySelectorDialog*, because the application knows them from the parsed file
  (domains, ranges, cardinalities, class hierarchy). Adding one means adding both the file
  and the parameters, then restarting the application.
- **UsedOnlyOntologies** — the ontologies found in the data of a project (typically brought
  by an *external data source*) that are not *DefinedOntologies*. Their values are shown in
  the entity editor, but none of their types or properties can be added, since nothing is
  known about them. Their types are not listed in the *TypeNavigator* either.
- **ProjectOntologies** — the ontologies a project uses: RiC-O (always loaded), plus the
  ontologies whose types (objects of `rdf:type`) or properties occur in the data, whether
  defined or used only. An external data source may bring any ontology, so the project
  ontologies cannot be known in advance. A *DefinedOntology* not found in the data is not
  a project ontology, but remains available for editing.
- **Class hierarchy** — the superclasses of each type, read from the ontology file. It lets
  the editor offer, for an entity of a type, the properties declared on its superclasses
  (e.g. the `rico:Agent` properties for a `rico:Person`).
- **Domain / range** — the type a property applies to, and the type (or literal datatype)
  of its values. The domain decides which properties are offered for an entity; the range
  decides the widget (text, date, number, list of entities) and the type of entity that
  *Create* makes for a value.
- **Object property / data property** — a property whose values are entities (IRIs) or
  literals (text, dates…).
- **Text or link property** (code: `TEXT_OR_LINK_PROPERTY`) — a property declared without a range (no
  `rdfs:range`) and neither `owl:ObjectProperty` nor `owl:DatatypeProperty`: nothing is known about its values, so
  each of them is a literal or an IRI. A new value starts as a literal; the switch button (🔗, then T to switch
  back) turns a new or edited value into a link, chosen among the entities of any type, or an IRI outside the
  project ("Use this IRI" in the *term picker*). The fifteen Dublin Core elements, most DCMI terms (a
  `dcam:rangeIncludes` is only a suggestion, not read), the SKOS labels and notes, `foaf:membershipClass`.
  `owl:AnnotationProperty` says nothing about the kind of the values.

- **RiC-O graph** — the named graph holding the RiC-O ontology file in every project
  (`NamedGraphs.RICO_ONTOLOGY_GRAPH_IRI`, `RicoOntologyGraphService`). The file is parsed once for
  the whole application (`RicoOntologyModel`), and read from there by the RiC-O graph, the RiC-O
  schema and the RiC-O digest.
- **Namespace key / normalized namespace** — a namespace as written in `configuration.json` (with or
  without its trailing `#` / `/`), and the same without it, the form in which namespaces are compared
  (`namespaceKey`, `IriNames.normalizedNamespaceOf`, `IriNames.withoutTrailingSeparator`; frontend
  `withoutTrailingSeparator`, `RICO_NORMALIZED_NAMESPACE` in `shared/utils/iri-names.ts`).
- **Local name** — the part of an IRI after its separator: the last `#`, else the last `/`
  (`IriNames.localNameOf`; `namespaceWithSeparatorOf` gives the rest; frontend `localNameOfIri`).
- **Standard prefixes** — `rdf`, `rdfs`, `owl`, `xsd`, `dcterms`, `dc`, `dcmitype`, `skos`, `foaf`, `rico`: the
  CURIE prefixes every reader knows (`RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX`, and its frontend copy
  `STANDARD_NAMESPACE_BY_PREFIX` in `shared/utils/curies.ts`); each reader
  adds its own (the configured ontologies, the data's namespaces, a configuration file's prefixes).
- **Property definition** (code: `OntologyPropertyDto`) — the definition of a property for one of its
  domains, read from an ontology file: kind, range types or datatype, cardinality.

## Ontology parameters

- **OntologiesParameters** (`ontologies/configuration.json`) — the parameter file of the
  *DefinedOntologies*, keyed by namespace. For each ontology it declares that it can be used
  for editing (with its file, name, description and URL) and how it is presented, through
  the blocks below. Shipped with the application and read at startup.
- **mainTypes** — the most important types of an ontology, offered first: in the
  *TypeNavigator* (even when no entity has them yet), in the *TypeSelectorDialog*, and as
  the first range filters of the *PropertySelectorDialog*. For RiC-O: Activity, Person,
  Record, Instantiation, Place.
- **mainTerminologies** — the types whose entities form controlled vocabularies of
  reusable values, e.g. `rico:ActivityType`, `rico:ContentType`, `rico:Language`: a value
  is created once and then chosen in the lists of the entity editor. They have their own
  section in the TypeNavigator and the TypeSelectorDialog.
- **mainProperties** — per type (by local name), the properties to show for every entity of
  that type or of a subtype, even before they have a value: a form template for the type.
  Shown in the entity editor under the name, before the *other properties*.
- **hiddenPropertyLocalNames** (formerly *removeProperty*) — the properties (by local name) never offered in the
  *PropertySelectorDialog*, typically inverse properties that duplicate another one (e.g.
  `rico:isCreatorOf`, inverse of `rico:hasCreator`).
- **Borrowed properties** (`borrowedProperties` of `configuration.json`; code: `borrowedPropertyIris`) — properties of another
  vocabulary used with an ontology, which no loaded ontology defines: they are described in the configuration (label,
  inverse label, domains, range, read-only) and shown in the *ontology tab* of the ontology that borrows them. Two
  settings depend on the type of the entity: `isReadOnly` (the value cannot be changed on an entity of the domains, since
  only the *Files page* writes it there) and `isShownForDomainsOnly` (for a property that has other uses: on an entity of
  no such type, it is in the *Unknown ontologies tab*). With PREMIS:
  - *includes* (`relSubType:inc`): in the PREMIS tab on any entity; read-only on a `premis:Representation`;
  - `rdf:value`: in the PREMIS tab, read-only, on a `premis:StorageLocation` (a path) or a `premis:Fixity` (a checksum)
    only; in the *Unknown ontologies tab* on any other entity.
- **datatypeHints** (code: `datatypeChoiceByPropertyLocalName`) — per property (by local name), the
  *datatype choice* offered first for its new values when its range leaves the datatype free (`rdfs:Literal`):
  the RiC-O date properties (`birthDate`, `beginningDate`, `date`…) get *Date*, `normalizedDateValue` gets
  *EDTF date*. A hint, not a constraint: the value's datatype can still be changed. Applies to every project.
- **mainRelations** (code: `mainRelationClassIris`, `mainPropertiesByRelationClassLocalName`) — the *relation
  classes* shown on every page whose entity can be their source (or one of their connected entities), even with no
  *relation entity* yet, keyed by class local name or IRI: `{ "PerformanceRelation": { "mainProperties": [...],
  "label": "…" } }`. `mainProperties` are the *main properties of the relation*, shown in its *relation sub-form*
  and, when the relation entity is opened by itself, instead of the mainProperties of its types; `label` replaces
  the class's `rdfs:label`. Checked at startup (an unknown class or property is logged and skipped). Replaces the
  former *contextProperty*, which nothing read. These classes also form the *Relation types* of the TypeNavigator.
- **arePropertiesApplicableToAnyType** — `true` for an ontology whose properties are meant for any resource (Dublin
  Core `dc` and `dcterms`): its properties declared without a domain are offered by the *PropertySelectorDialog* for
  any entity, and its tab offers "+ Add property" even to an entity with no type of the ontology. Absent: false.

## Entities and editing

- **Entity** — anything described in a project, identified by an IRI: a person, a session,
  a recording, a place, a language… It is the subject of triples, possibly in several data
  sources at once; the editor shows them merged.
- **Type** — a class given to an entity with `rdf:type`. An entity may have several types,
  at most one per ontology. *Not typed* entities have none.
- **Name** — the label of an entity, read from `rico:name`, `rico:title`, `rdfs:label`, `dcterms:title` or
  `foaf:name`, in that order (code: `NAME_PREDICATES`); shown in the editor header and the entity
  choices.
- **Display name** (code: `displayNameOf`) — the *name*, else for a *relation entity* the names of the entities
  it links ("Session 3 → Abigael Kelele", "Cleo — Hugo"), else for a *File* its original name and for a *storage
  location* its *relative path*, else any literal that is not a date, else the IRI: what
  lists show.
- **Internal / external value** — a value stored in the internal data source (editable) or
  in an external one (read-only, with the *source badge* of its source).
- **Source badge** — the small label next to a value or a type naming the data source it
  comes from.
- **Same as** — the IRIs of other data sources that denote the same entity, from the *data
  matching*; shown read-only in the entity editor header.
- **Ontology tab** — one tab of the entity editor per *DefinedOntology*, labelled with the
  number of properties having a value (after →) and of the properties of its *incoming statements* (after ←). Its
  property card is titled "Triples having the entity as subject", with its properties, triples and, apart, the
  relations of which the entity is the source or a connected entity (stored from the relation, the entity being their
  object); the *incoming statements section* gives its properties and triples. A property can be
  added in a tab only when the entity has a type of that ontology, or when the ontology's properties apply to any
  type (*arePropertiesApplicableToAnyType*). The *Unknown ontologies tab* comes last.
- **Other properties** — the properties of an entity not listed in the *mainProperties* of
  its types.
- **Bookkeeping triples** — dates maintained by the application whatever the way of writing
  (editor, SPARQL update, question): `dcterms:created` and `dcterms:modified` on internal
  entities, and the modification date of the internal data source and of the project. An
  entity is *created* when it first gets statements in the internal graph, typed or not. Every
  date the application writes is an `xsd:dateTime` in UTC (`InternalDataBookkeeping.nowLiteral()`). The entity
  endpoints ignore them in the requests (`isBookkeepingPredicate`); the editor shows them read-only ("automatic") in
  the `dcterms` tab (frontend `BOOKKEEPING_PREDICATE_IRIS`).
- **Literal datatype** (code: `core/LiteralDatatypes`, `shared/utils/literal-datatypes.ts`) — the datatype
  of one literal value (`"1948"^^xsd:gYear`), or its language tag (`"Paris"@fr`); none for plain text. In
  RDF it belongs to each value, not to the property: RiC-O gives almost every datatype property the range
  `rdfs:Literal`, which accepts any. `rdfs:Literal` is a class, never written as a datatype; `xsd:string` is
  plain text. The backend refuses a value whose lexical form does not fit its datatype (the XSD built-ins and
  EDTF).
- **Datatype choice** (code: `LiteralDatatypeChoiceId`) — an entry of the datatype list of a literal value in
  the entity editor (its *datatype chip*): Text, Text in a language, Date, EDTF date, Date and time, Whole
  number, Decimal number, Yes / no, Web address, Other datatype. Also the values of the *datatypeHints*.
- **Datatype chip** — the small label after a literal value giving its datatype ("year", "date", "EDTF",
  "integer", the language tag). In edit mode it opens the list of *datatype choices*, unless the property's
  range fixes the datatype (*fixed datatype*: the chip is read-only and the datatype is applied when the value
  is edited). Red with ⚠ when the value does not fit its datatype or lacks the fixed one.
- **Automatic date precision** — the *Date* choice writes `xsd:gYear`, `xsd:gYearMonth` or `xsd:date`
  according to what is typed (`1948`, `1948-03`, `1948-03-08`); `xsd:dateTime` would require a time.
- **EDTF date** — a date in the Extended Date/Time Format of the Library of Congress, for what XSD cannot
  express: approximate or uncertain dates (`1948~`, `1948?`), unspecified digits (`194X`), intervals
  (`1948/1950`, `1948/..`), sets (`{1550,1553}`). Written with the datatype
  `http://id.loc.gov/datatypes/edtf/EDTF`; RiC-O recommends it for `rico:normalizedDateValue`.
- **File link** — a property value holding the path of a local file (recording, image,
  PDF…), which can be previewed in the *File viewer*.
- **Displayed entity** — the entity currently shown in the *entity editor*.
- **Entity navigation history** — the entities shown before the displayed entity in the
  entity editor (by following a linked entity or a *Same as*), for its *Back* button.
- **Type chip** — one type of the displayed entity in the editor header, with its *source
  badge* when it is external. The internal type chips are the complete list of internal
  types saved with the entity.
- **Name field** — the dedicated field for `rico:name` at the top of the RiC-O *ontology
  tab*, shown (empty if need be) whether or not the entity has a name.
- **Main property row** — a row of an ontology tab built from the *mainProperties* of the
  entity's types (or their superclasses), shown even when the entity has no value for it
  yet (an empty placeholder).
- **Linked entity** — the entity an IRI value of an *object property* points to; clicking it
  opens it in the editor.
- **Range candidates** — the entities offered in the drop-down of an object property: those
  whose type is in the property's *range* (or a subtype of it), grouped by type, loaded once
  per set of ranges; for a link value of a *text or link property*, the entities of any type. At most the *maximum
  drop-down size* are loaded (one more, to know whether there are more): beyond it the row offers the *term picker*
  instead of the drop-down (`RangeCandidates.isLongerThanDropDown`).
- **Maximum drop-down size** (code: `maximumDropDownSize`) — an *application preference*, 30 by default: the most
  entities a drop-down of the entity editor lists.
- **Application preferences** (code: `ApplicationPreferencesService`, `ApplicationPreferencesDto`,
  `ApplicationPreferencesHttpService`) — the settings of the application, not of a project, in
  `$FIELD_ARCHIVE_DATA/settings/application-preferences.json` (never in an export nor a backup), edited in the
  *Preferences* dialog of the header (`GET` / `PUT /preferences`). A missing or invalid value gives the default.
- **Value kind** (code: `ValueKind`) — whether one value is a literal, an IRI or another RDF term (a blank node).
  It belongs to each value (`EntityPropertyValueDto.valueKind`): a property may hold literals and IRIs. The
  property's own `valueKind` is the kind of its first value read, and in a request the default of its values.
- **Entity summary** (code: `EntitySummary`, `EntitySummaryDto`) — one row of the entity list:
  IRI, name, internal or external, editable, creation and modification dates. What
  `GET /entities` returns.
- **Untyped entities** (*Not typed*) — the entities without `rdf:type`; the last entry of the
  TypeNavigator (`loadUntypedEntitySummaries`).
- **Preselected type / fixed type** (of a new entity) — the type the *TypeSelectorDialog*
  receives when it creates an entity: *preselected* when it comes from the type chosen in the
  TypeNavigator (it can still be removed and others added), *fixed* when it comes from
  *Create* next to a property (the type chosen among the property's range, not editable).
- **Value-kind filter** — the filter of the *PropertySelectorDialog*: *a literal*, *a relation* (the relation
  classes the entity can be the source of), or *an entity of type X* (the main types first, then the other range
  types).
- **Range type** — one of the types in the range of an object property; *Choose a type* asks
  for one when there are several.
- **Relation class** (code: `RelationClassDto`, `RelationClass`; `RelationClassExtractor`) — a subclass of
  `rico:Relation` whose shape is known, read once from RiC-O. *Directed*: it has a **source type** and a
  **target type** (its `owl:Restriction`s on `rico:relationHasSource` / `relationHasTarget`); *connecting*: it has
  **connected types** (`rico:relationConnects`, e.g. SiblingRelation, KnowingRelation). RiC-O 1.0.1 has 36 directed
  and 11 connecting ones; `rico:Relation` itself is neither.
- **Relation entity** — an instance of a relation class, an unnamed holder of statements about a link between
  entities (like an RDF-star annotation): its **source** and **target**, or its **connected entities**, then its own
  values (a certainty, a role, dates, a context).
- **Side of an entity in a relation** (code: `RelationSide`) — `SOURCE`, `TARGET` or `CONNECTED`. The relations
  linking an entity come with it (`EntityDto.relations`), whichever side it is on, asserted from the relation or
  from the entity (`thingIsSourceOfRelation`…).
- **Equivalent property** (of a relation class) — the direct property its `owl:propertyChainAxiom` says is
  equivalent (`rico:isOrWasPerformedBy` for PerformanceRelation); the **inverse equivalent property** goes from the
  target to the source (`rico:performsOrPerformed`). Every RiC-O relation class has one.
- **Direct link** — a triple whose predicate is the equivalent (or inverse equivalent) property of a relation
  class. **Turning a direct link into a relation** replaces it by a relation entity linking the same entities (the
  object becomes the source for an inverse property); **turning a relation into direct links** writes one direct
  link per pair of linked entities and deletes the relation (and the values it held, after a confirmation). Both
  are the ⇄ button of the entity editor.
- **Symmetric property** (code: `isSymmetric`) — a property declared `owl:SymmetricProperty` (`rico:hasSibling`):
  `A P B` means `B P A`. Read for every property of every DefinedOntology; the equivalent properties of the
  connecting relation classes are all symmetric.
- **Relation-valued property** (code: `relationValuedPropertyIris`) — a role property of a relation class
  (`performanceRelation_role`) or a property whose range is a relation (`thingIsSourceOfRelation`, `evidences`):
  never shown nor offered, since the *relation rows* replace them.
- **Relation row** — in the entity editor, the row of one relation class on an entity's page: the class label,
  then one bullet per relation entity with its **relation sub-form** (the target line, or "connected with", then the
  relation's main and other properties, "+ Add property"). A **new-relation bullet** has only the target drop-down:
  choosing a target creates the relation. On the target's page, the row is read-only, named after the inverse
  equivalent property, and shown in the *incoming statements section*.
- **Incoming statements section** (triples having the entity as object; code: `incoming-statements-section`,
  `IncomingStatement…`; plan: `.claude/plans/incoming-statements-section.md`) — the read-only area of each
  *ontology tab* of the entity editor, under the property card and before *Delete entity*, titled "Triples having
  the entity as object": the **incoming statements** of the displayed entity, i.e. the triples of the data sources
  whose object it is (an Activity `rico:isOrWasPerformedBy` this Agent), grouped by predicate and labelled in the
  direction of the displayed entity (the inverse property, the stored predicate under it), each subject a *linked
  entity*; then the read-only *relation rows* of which the entity is the target. Left out: `rdf:type`, the relation
  wiring and *relation-valued properties* (shown as relation rows), self statements, and the same-as, metadata and
  ontology graphs.
- **Unknown ontologies tab** (code: `UNKNOWN_ONTOLOGIES_TAB_KEY`; plan: `.claude/plans/incoming-statements-section.md`)
  — the last tab of the entity editor, present when the displayed entity has outgoing or incoming statements whose
  predicate belongs to no *DefinedOntology* (`rdfs:label`, a *UsedOnlyOntology*…) and is not a *borrowed property* of one
  for this entity. Its card lists the outgoing ones, labelled by CURIE, whose internal values can only be
  deleted (×); its *incoming statements section* lists the incoming ones.
- **Ontology catalog** (code) — the description of the DefinedOntologies sent by the backend
  (`GET /ontologies/catalog`, one `OntologyCatalogEntryDto` per namespace): parameters, types,
  properties and *class hierarchy*. It feeds the TypeNavigator and the entity editor; an ontology's
  displayed name is its `name` in `configuration.json`.

## Data matching

- **Data matching** — finding, reviewing and recording the IRIs of different data sources
  that denote the same entity (e.g. the same speaker in a lameta project and in another
  catalogue). The result is written as `owl:sameAs` triples, so that queries can follow
  an entity across sources.
- **Source pair** (code: `SourcePair`, `sourcePairKey`) — two data sources compared by a *matching run*; the *Data matching* page
  lists them with their counts of links. A pair is *stale* when one of its sources changed
  after its last run.
- **Matching run** — the automatic comparison of the entities of a source pair, producing
  *proposed* links with a score. A new run replaces only the proposed links of the pair;
  decisions are kept.
- **Match link** — a recorded relation between two IRIs of two data sources. Its status is
  *proposed* (by a run, to be reviewed), *accepted*, *rejected*, *manual* (made by the user)
  or *inferred* (deduced from the others: if A = B and B = C, then A = C).
- **Cluster** — the set of IRIs linked together by confirmed links: they all denote one
  entity. A cluster holds at most one IRI per data source and never two IRIs whose link was
  rejected; a change that would break this is refused.
- **Orphaned link** — a link to an IRI that no longer exists in its data source (e.g. after
  a re-import or before re-syncing a restored backup).
- **Score** — the similarity of two entities, the weighted mean of the scores of their
  comparable *concepts*.
- **Matching configuration** — how entities are compared, edited on the *Matching settings*
  page; the default one is shipped with the application, a modified one is stored in the
  project.
- **Type group** — a set of equivalent types across ontologies (e.g. `rico:Person` and
  `foaf:Person`): only entities of the same group are compared (`typeGroups` in the
  configuration file, `equivalentGroups` in its format version 1).
- **Concept** — one aspect compared within a type group (the `concepts` of a type group in the
  configuration file, `properties` in its format version 1): name, birth date…, with the
  predicates that carry it, a *comparator*, a weight, and whether it is *required* (no
  match without it) or *blocking* (used to pick the candidate pairs, so that not every
  pair of entities has to be compared).
- **Comparator** — how two values of a concept are compared: exact, string, name, text,
  date, number, linked entity (compared through its name or date), or automatic
  (chosen from the kind of values). Their help texts: `HELP_TEXT_BY_COMPARATOR_NAME`.

- **Same-as graph** (code: `NamedGraphs.SAME_AS_GRAPH_IRI`, `SameAsGraphWriter`) — the named graph of
  the `owl:sameAs` triples derived from the matching links; rewritten after every change.
- **Matching file** (code: `MatchingFile`, `MatchingFileStore`) — `data_matching.json`: the links,
  the last run of each source pair, the date of the last revoked decision.
- **Entity node / node snapshot** (code: `EntityNode`, `EntityNodeDto`) — an IRI in one data source;
  its name and types as recorded in a link.
- **Entity profile** (code: `EntityProfile`) — an entity as the matching reads it in one data source:
  types, name, values of the compared predicates.
- **Comparable value** (code: `ComparableValue`) — a value of a concept made comparable: text, date
  interval, number, or linked entity.
- **Candidate pair / blocking key** — two entity profiles to score under a type group; a key shared
  by the profiles worth comparing (`CandidatePair`, `BlockingIndex`).
- **Exclusion** (code: `ExclusionReason`) — why a candidate pair is not proposed: identical IRI,
  rejected, or an invariant it would break.
- **Inference path / reconciliation** — the confirmed links and identical IRIs joining the two nodes
  of an *inferred* link; the maintenance of the inferred links after a change
  (`MatchClusters.shortestPath`, `MatchReconciler`).
- **Compiled matching configuration** (code: `CompiledMatchingConfiguration`) — the matching
  configuration with CURIEs expanded and defaults applied, used by the algorithm.
- **Matching overview** (code: `MatchingOverview`) — what the *Data matching* page shows: the data
  sources, the source pairs with their counts and staleness, the conflicts, the state of the configuration.
- **Stale reason** (code: `StaleReason`, `LABEL_BY_STALE_REASON`) — why a source pair needs a new run:
  never run, data changed, settings changed, decisions revoked.
- **Link action** (code: `LinkAction`, `MatchingActionsService.applyLinkAction`) — ACCEPT, REJECT or UNDO
  applied to one or several match links.
- **Link change / dry run / side effects** (code: `LinkChangeResult`, `isDryRun`,
  `dryRunThenConfirmThenApply`) — any change of the links (link action, manual link, removal of the
  orphaned links). It is first asked as a *dry run*, which answers what would change without changing
  anything; its *side effects* (inferred links added or removed, warnings) are confirmed by the user
  before the change is applied, and the snackbar offers to undo it.
- **Link filter** (code: `MatchLinkQuery`) — the filters of the review panel (statuses, type group,
  minimum score, search text, superseded, orphaned) and the page of links asked for.
- **Matchable entity** (code: `MatchableEntity`) — an entity offered by the manual match dialog, with the
  nodes it is already matched with.
- **Display name of an entity node** (code: `displayNameOfEntityNode`) — the name recorded in a link
  for an entity node, else its IRI.

## Files

How files and folders of the computer are associated with the entities that describe them (design:
`.claude/plans/files-page.md`; packages `services/files/` and `components/files/`).

### Files and paths

- **File** (`premis:File`) — the entity of one file of the disk, with its *technical properties*. An Instantiation
  *includes* (`relSubType:inc`) one or more Files, and is never a File itself; it is also a `premis:Representation`.
- **Defined folder** (code: `DefinedFolderDto`, `DefinedFolderService`) — a folder of the computer that the user chose for the
  project: a `premis:StorageLocation` named in the data, the root of the *relative paths*. Its name is in the data, its
  absolute path and its settings (*filters*) are in the *project property graph*. An external data source may name one too, or be imported from one: its plugin then places the files that it
  describes in this folder, so that they are associated by the import.
- **Storage location** — a `premis:StorageLocation` that is part of a *defined folder* (`dcterms:isPartOf`) and holds the
  *relative path* (`rdf:value`) of a File or of a folder.
- **Relative path** (code: `RelativePath`) — the path of a file or folder from its defined folder, with `/` and in Unicode
  form NFC. "" is the defined folder itself.
- **Actual path** — the path of the *defined folder* + `/` + the *relative path*. Computed, never written in the data: it can
  reveal a user name and changes with the computer.
- **Folder to locate** (code: `FolderAvailability.NOT_LOCATED`) — a defined folder named in the data without path on this
  computer: after an import, after its deletion, or in a project received from someone else.
- **Unavailable folder** (code: `NOT_FOUND`, `NOT_READABLE`) — a defined folder whose path does not answer (a disk that is not
  connected, a refused permission). Shown with ⚠; no file is said to be missing meanwhile.
- **Filters of a defined folder** (code: `DefinedFolderSettingsDto`, `FolderItemFilter`, `FilePatternMatcher`) — subfolders, media
  kinds, patterns included and left out (read as in `.gitignore`), hidden and *sidecar files*, order of the six-digit dates.
- **Media kind** (code: `MediaKind`) — what a file holds, from its extension: audio, video, image, document, annotation
  (the files of linguistic tools), other.
- **Sidecar file** — a metadata file that lameta writes next to the files it describes (`.meta`, `.session`, `.person`,
  `.sprj`); left out by default.
- **Folder scan** (code: `FolderScanService`, `FolderScanner`) — the reading of a defined folder, in the background. Its result,
  the **snapshot** (`FolderSnapshot`), is kept in memory until the next scan.
- **Folder item** (code: `FolderItemDto`) — a file or a folder as the *Files page* lists it: the disk and its associations.
- **Files settings** (code: `FilesSettingsDto`, `FilesSettingsStore`) — what holds for the whole project: the *name templates*,
  the *technical properties* to write, the extensions and words of *transcription files*.

### Associations

- **File association** — the link between a file or a folder and the entity that describes it.
- **Folder role** (code: `FolderRole`) — what an associated folder is: a **RecordResource (Record, RecordSet or RecordPart)**,
  without Instantiation, or **one instantiation** made of all its files (the scans of a notebook, the card of a
  camera: each file is also included as a File). Both are linked to the *storage location* of the folder with
  `dcterms:relation`: the type of the entity gives the role. `premis:storedAt` links a File, never a folder.
- **Association state** (code: `AssociationState`) — *not associated*, *associated* or *missing*.
- **Missing file** — an associated file that is no longer in its available defined folder; **relinking** (`relink`) gives it,
  or its whole folder, a new relative path.
- **Altered file** (code: `FileIntegrity.ALTERED`) — a file whose size or *checksum* is no longer the recorded one. Sizes are
  compared when the files are listed; **Verify the files** (`FileVerificationService`) reads the files again.
- **Description chain** (code: `DescriptionLevel`) — Instantiation → record resource → event: a file is described by an
  Instantiation, itself of a Record, itself linked to the Activity that it documents.
- **Create all** — the creation of the whole chain with the *name templates* and the *estimated file date*, in one click and
  one change. The **proposal** (`AssociationProposalDto`, `AssociationPlanner`) is that request before it is sent; the
  *Describe* dialog opens on it.
- **Name template** (code: `NameTemplatesDto`) — the name of a created entity: `{fileName}`, `{baseName}` and `{date}` are
  replaced.
- **Split recording** (code: `SplitRecordingDetector`) — one recording that a device cut in several files, usually at 4 GB:
  same folder, same name but for consecutive numbers, sizes at the limit. They are the Files of one Instantiation.
- **Association change** (code: `FileAssociationService`, `changeId`) — one transaction of the Files page. The last ones can be
  undone until the project is closed; an undo is refused when an entity it created was edited since.
- **Entity without file** (code: `EntityWithoutFileService`) — a digital Instantiation that includes no File and is linked to no
  folder.
- **File report** (code: `FileReportService`) — the CSV file with one line per file, its state and its description chain, without
  any absolute path.

### Suggestions

- **Description candidate** (code: `DescriptionCandidateDto`, `DescriptionCandidateService`) — an Instantiation, a record resource
  or an event proposed for an item, with its **reasons** (`CandidateReason`: same path, same base name, same folder, close
  date…). Its button creates what is missing below it. A text or dates turn the suggestions into a search.
- **Sure suggestion** (code: `SureSuggestionService`) — a suggestion without ambiguity (same path, same location, split recording,
  transcription). They are listed together, ticked, and accepted in one change; never applied by themselves.
- **Estimated file date** (code: `FileDateEstimator`) — the date of the recording that a file holds: from its name, from the
  **date inside the file** (photo, video and audio metadata, `EmbeddedMetadataReader`), from the name of its folder, else the
  older of its creation and modification dates.
- **Technical properties** (code: `TechnicalPropertyKind`, `FileTechnicalPropertiesWriter`) — what the application writes about
  a File: original name, size, format, **checksum** (SHA-256, off by default since it reads the whole file), and on the
  Instantiation the recording date and the representation type.
- **Transcription file** (code: `TranscriptionFileRecognizer`) — a file recognised as the transcription of a recording, by its
  extension, its content or its name. It gets a Record of its own, with the documentary form type "Transcription" and a
  genetic link to the Record of the recording.
- **Companion file** — a preference, template or backup file of a transcription tool (`.pfsx`, `.etf`, `.eaf.001`): never proposed.
- **Recording named in a file** (code: `RecordingReferenceReader`, `RecordingFinder`) — the media file that a transcription names;
  the most reliable clue of which recording it transcribes, before the same base name and the only recording of the folder.

## Questions in natural language

- **Question** — a request in plain language typed in the header field (or the question
  dialog), translated into a SPARQL query or update by an *agent*. Nothing runs until the
  user confirms; an update can only write in the internal data source.
- **Agent** (code: `Agent`, `LlmAgent`, `ClaudeAgent`, `OpenAiAgent`, `LocalModelAgent`,
  `BuiltinAgent`) — the translator chosen in the question dialog: Claude, OpenAI, a local model
  (Ollama), or the built-in pattern-based translator (no AI), which also reuses past
  questions of the same shape.
- **Proposal** (code: `QuestionProposalDto`, made by `QuestionTranslationService`) — the agent's answer: the query, an explanation and the entities it looked
  up; it can be run, applied, or opened in the SPARQL page.
- **Clarification** — a question the agent asks back when the request is ambiguous (which
  entity, which encoding).
- **Question history** (code: `QuestionHistoryService`) — the questions run successfully in the project, used for the
  autocomplete of the header field and as examples for the agents.
- **Question field** — the field of the header where a question is typed (Ctrl/⌘+K), with
  the recent questions as suggestions.
- **SPARQL hand-off** (code: `SparqlHandOff`) — a proposal sent from the question dialog to
  the SPARQL page, run at once (SELECT) or only shown (*Open in SPARQL editor*), with the
  question it comes from (`QuestionContext`) so that its first run is recorded in the history.
- **Agent status** (code: `AgentStatus`) — whether an agent can be used now, and why not (no
  API key, local model not running…); the source of its API key.

- **Namespace prefixes** (code: `NamespacePrefixes`, `namespaceByPrefix`) — the CURIE prefix →
  namespace map used to write the prompts, CURIEs and SPARQL `PREFIX` declarations.
- **New-entity placeholder** — `<urn:fieldarchive:new:N>`, written by an agent for an entity to
  create and replaced by a minted IRI (`NEW_ENTITY_PLACEHOLDER_PREFIX`).
- **Agent turn / tool call / agent tools** — one answer of an LLM agent (tool calls, a final answer,
  a refusal or a truncation); the read-only tools it may call, such as `search_entities`
  (`AgentTurn`, `ToolCall`, `AgentTools`).
- **Usage profile** (code: `UsageProfileService`) — how the project's data records things, per type:
  predicates, counts, kinds of values, recurring values. The only way an agent knows the ontologies
  other than RiC-O.
- **RiC-O digest** (code: `RicoDigestService`) — the condensed text of RiC-O given to the agents and
  searched by `search_ontology`.
- **History example** — a *question history* entry given to an agent as a worked example
  (`selectExampleEntries`).
- **Remembered agent** (code: `NlQueryService.lastUsedAgentId()`) — the last agent used in the question
  dialog, kept in the browser's `localStorage`.

## Pages

- **Projects page** (`projects-page`, `/projects`, the home page) — lists the projects;
  creates, opens, renames, deletes them; imports and exports *backups* and the *internal
  export*.
- **Project detail panel** — the right-hand panel of the Projects page, where the selected
  project is renamed, described, opened, exported or deleted.
- **Datasources page** (`data-sources-page`, `/data-sources`) — lists the data sources of the project with
  their importer and number of triples; creates, edits, re-synchronises and deletes the
  external data sources; opens the *Data matching* page.
- **Entities page** (`entities-page`, `/entities`) — the main workspace: the *TypeNavigator*
  on the left, the list of the entities of the selected type on the right (`entity-list`), from
  which entities are created and opened in the *entity editor*.
- **TypeNavigator** — the collapsible list on the left of the Entities page, grouping types
  by *DefinedOntology* (RiC-O first and expanded) into *mainTypes*, used types and
  *mainTerminologies*, plus *Not typed*. It is meant for browsing the existing entities: it
  shows the types actually used in the project and the configured main types and
  terminologies, not every type of the ontologies.
- **SPARQL page** (`sparql-page`, editor: `sparql-editor`, code editor: `sparql-code-editor`) — an editor to
  run SPARQL queries and updates on the project: a name and a description to save the query, the CodeMirror 6
  code editor (highlighting, completion, the parse error marked), writing helpers, the placeholders form, and the
  *SPARQL result table*; the demo queries and the recently run saved queries in a collapsible aside.
- **Saved queries page** (`saved-queries-page`, `/sparql/saved-queries`) — the *saved queries* in a table sortable
  and searchable (name, description, SPARQL text); each can be run, edited, duplicated (on the SPARQL page) or deleted.
- **Data matching page** (`data-matching-page`, pairs: `source-pair-list`) — the review of the matching: the *source pairs*, then the links
  of the selected pair by status, with their evidence, keyboard review and bulk accept.
- **Matching settings page** (`matching-settings-page`, group editor: `type-group-editor`) — edits the *matching configuration*: type groups, concepts,
  coverage of the predicates in the data, a preview of the results, a JSON view, import and
  export.
- **Files page** (`files-page`, `/files`; list: `folder-item-list`, panel: `folder-item-panel`, reverse view:
  `entity-without-file-list`) — the *folder items* of a *defined folder* as a tree or a list, in tabs by *association
  state* with their counts, the *entities without file*, and on the right the panel of the focused item: preview, dates,
  *description chain*, *description candidates*. What it shows is kept in its URL (`files-page-state.ts`).
- **Files settings page** (`files-settings-page`, `/files/settings`; form: `defined-folder-editor`, preview:
  `folder-filter-preview`, project: `project-files-settings-editor`) — adds, locates, renames, filters and deletes the
  *defined folders*, and edits the *files settings* of the whole project.
- **Files block** (`entity-files-block`) — under the types of the *entity editor*: the folder and the *Files* of an
  Instantiation, the folder and the first files of a record resource, or the File itself, with a preview.
- **Electron bridge** (code: `window.electronAPI`, `src/types/electron.d.ts`,
  `electron/electron-preload.js`) — the functions the desktop shell gives to the pages: file and
  directory choosers, the save dialog, showing a directory or an item in the file manager, the path of a dropped
  file. Absent in a plain browser, where these features are disabled.
- **Saved file type** (code: `SavedFileType`) — the label and extensions given to the save dialog, so
  that an export keeps its extension.
- **Backend error message** (code: `backendErrorMessageOf` in `shared/utils/backend-error-message.ts`) — the
  text shown for a failed call, the same on every page: the `detail` of the backend's Problem Details,
  else a text body, else "The backend is not reachable." (no answer), else a fallback saying what
  failed, with the HTTP status.

## Dialogs

- **Entity editor** (`entity-editor-dialog`) — the dialog that shows and edits one entity: name
  and IRI, *Same as*, type chips, then one *ontology tab* per DefinedOntology with the
  *mainProperties* and *other properties*. A value pointing to an entity is chosen in a
  list of the entities of the property's range (the *term picker* when they are more than the *maximum drop-down
  size*), or created on the spot (*Create*). Each value is shown with its own *value kind*.
- **TypeSelectorDialog** (*New entity* / *Edit the types*, `type-selector-dialog`) — chooses the
  types of an entity, an ontology then a type (main types, used types, terminologies,
  others), at most one type per ontology; when creating an entity, also asks its name. It
  offers only the types of the *DefinedOntologies*: types of other ontologies are not
  available.
- **PropertySelectorDialog** (*Add a property*, `property-selector-dialog`) — offers the properties
  of the current tab's ontology whose domain is one of the entity's types or their
  superclasses (and those without a domain in an ontology whose properties apply to any type), minus the properties
  already present and those in *hiddenPropertyLocalNames*; it can be filtered with the *value-kind filter*, which a
  *text or link property* passes whatever the kind chosen, but "relation".
- **Term picker** (`term-picker-dialog`, formerly `sparql-term-picker-dialog`) — searches an entity by name (possibly
  among some types and their subtypes only), a type or a property. The SPARQL page inserts the term picked; the entity
  editor opens it in place of a drop-down of *range candidates* longer than the *maximum drop-down size*, and for a
  link value of a *text or link property* it also offers "Use this IRI" when the text typed is an IRI or a CURIE.
- **Preferences** (`preferences-dialog`) — edits the *application preferences*; opened from the header.
- **Choose a type** (`range-type-choice-dialog`) — asks which type to create when *Create* is
  used on a property whose range allows several types.
- **Ask about this project** (`nl-query-dialog`) — the *question* dialog: agent and API
  keys, question, *proposal*, *clarifications*, run or apply, history.
- **Matching dialogs** — compare two entities side by side, make a *manual* link, show the
  *clusters*, and confirm a link change that has side effects on other links.
- **File dialogs** — *Describe* (`describe-item-dialog`: the *description chain* of one item, every line filled in and
  changeable), *Describe together* (`describe-items-dialog`: how several files share instantiations, records and events,
  with the resulting tree), *Sure suggestions* (`sure-suggestions-dialog`), *Relink* (`relink-dialog`), *Verify the files*
  (`file-verification-dialog`), *Report* (`file-report-dialog`), *What is this file?* (`add-file-choice-dialog`: another
  part of an instantiation, or another instantiation of its record), *Remove this association?*
  (`remove-association-dialog`), and the path of a defined folder (`locate-folder-dialog`).
- **File viewer** (`file-viewer-dialog`) — previews the local file that a value of the entity editor names, and chooses
  another one in the desktop application. Its preview (`file-preview`) is also that of the Files page and of the *Files block*.
- **Confirm dialog** — the shared confirmation before a deletion or another irreversible
  change.

## Naming in the code

The code is named after the concepts of this glossary (`EntitySummary`, `typeChips`,
`rangeCandidatesOf`, `SparqlHandOff`…), with long explicit names. The Angular components
follow the kind of screen they are:

| Kind | Rule | Examples |
|---|---|---|
| Page (routed) | ends with `-page` / `PageComponent`, named after the page above | `projects-page`, `DataSourcesPageComponent` |
| Dialog (opened with `MatDialog`) | ends with `-dialog` / `DialogComponent`, named after the dialog above | `type-selector-dialog`, `PropertySelectorDialogComponent` |
| Part of a page | no suffix, or one saying what it is (`-list`, `-panel`, `-editor`, `-input`, `-badge`) | `entity-list`, `matching-review-panel`, `type-group-editor` |
| Both a page and a dialog | no suffix | (none at present) |

### Backend

The backend follows the same principle (plan: `.claude/plans/backend-naming.md`). Classes:

| Kind | Rule |
|---|---|
| REST controller | `<Area>Controller`, named after its root path (`/projects` → `ProjectController`) |
| Spring service doing RDF4J or file work | `<Concept>Service`, named after a concept of this glossary |
| Class reading and writing one project file | `<content of the file>Store` (`ApiKeyStore`) |
| Stateless helper | a noun saying what it does: `…Loader`, `…Writer`, `…Validator`, `…Extractor`, `…Resolver`, `…Builder` |
| Response / request body | `…Dto` / `…Request`, see *HTTP contract* in `CLAUDE.md` |
| Nested record or enum | named after its concept, never `Result`, `Info`, `Data`, `Ctx`, or a bare `Kind` / `Status` |
| Exception | `…Exception`, in the package `exception` |
| Prefixes | no `Rdf`, `Nl`, `Builtin` prefix unless it tells two classes of one concept apart (`RdfFileImporter` / `PluginImporter`) |

Variables, fields and parameters are named after what they hold:

| What it holds | Name | Never |
|---|---|---|
| An IRI as a string | `…Iri` (`typeIri`), `…Iris` for a collection | `uri`, `url`, `key`, `type` |
| A named graph (RDF4J `IRI`) | `…Graph` (`internalGraph`, `metadataGraph`); helpers returning one end with `Ctx()` (`projectPropertyGraphCtx`) | `ctx` for a variable |
| The subject describing a data source in the metadata graph | `…Descriptor` (`internalDataSourceDescriptor`) | `ds` |
| A data source's short name | `dataSourceShortName` (`…A` / `…B` for the two sides of a source pair) | `dataSource`, `source`, `name` |
| A project's name | `projectName` | `project`, `name` |
| Internal / external | `dataSourceKind` (`DataSourceKind`); the stored literal `storedKind` | `type` |
| An entity's *name* | `name`; with its fallbacks (*display name*) `displayName` | `label`, which is kept for `rdfs:label` and for labels shown in the UI |
| A namespace | `namespace`; without its trailing `#` / `/` `normalizedNamespace`; as written in `configuration.json` `namespaceKey` | `prefix` |
| A CURIE prefix → namespace map | `namespaceByPrefix` | `prefixes` |
| A project's IRI prefix | `iriPrefix` | `prefix` alone |
| A map | `<value>By<key>` (`graphIriByDataSourceShortName`) | `byName`, `cache`, `map` |
| A number of things | `…Count` | a plural noun (`subjects`) |
| A boolean | `is…`, `has…`, `are…`, `was…`, `can…` | a noun (`iri`, `plugin`, `local`) |
| A duration | with its unit (`…Seconds`, `…InMilliseconds`) | `started`, `deadline` alone |
| An agent | `agentId` | `provider` |
| Constants | `UPPER_SNAKE_CASE`: `JSON_MAPPER`, `VALUE_FACTORY`, `LOGGER` | `JSON`, `vf`, `log` |
| Connections, statements, loop variables | `connection`, `statement`, the element's name (`link`, `profile`) | one letter, except `i` / `j` indexes and one-line lambdas |

One word, one meaning: `ctx` is not used for variables (it meant a named graph, a domain class,
a comparison context and a request context); `prefix` is a CURIE prefix only; `type` is an
`rdf:type` class only; `key` is a composed map key only (`sourcePairKey`), never an IRI, a UUID
or a concept name. Methods: `get…` for one thing that must exist, `find…` for one that may not,
`list…` for a collection, `…Of(x)` for a derived value, `to…` for a conversion, `require…` /
`validate…` for checks that throw, `on<Event>` for event listeners; an overload only for the same
operation on two representations of the same input.

### Frontend

The frontend outside the components follows the same principle (plan: `.claude/plans/frontend-naming.md`).
The component rules are the table at the top of this section. The variable rules are the *Backend*
table above, plus the rules below.

Files:

| What | Where |
|---|---|
| Interfaces and string-literal unions describing data (no functions, no constants) | `src/app/models/<concept>.model.ts` |
| Pure functions and their constant tables | `src/app/shared/utils/<topic>.ts`, mirroring the backend helper when there is one (`core/IriNames` → `iri-names.ts`) |
| Components shared by several pages | `src/app/shared/ui/` |
| Services | `src/app/services/<area>-http.service.ts` (HTTP calls only) or `<concept>.service.ts` |

Models:

| Kind | Rule | Examples |
|---|---|---|
| Shape received from or sent to the backend | the backend DTO's name without `Dto`, with exactly its field names | `EntitySummary`, `MatchLink` |
| Request body | the backend `…Request` name | `CreateProjectRequest` |
| Closed list | a string-literal union with the name and the values of the Java enum | `DataSourceKind`, `SparqlOperation` |
| Nested object of a DTO | its own interface, named like the backend nested DTO | `PluginDirectories` |
| Frontend-only shape (mapped DTO, form value, method argument) | named after the glossary concept and what it adds, never after a backend DTO or request | `DataSource`, `DataSourceFormValue` |

Services:

| What | Name |
|---|---|
| Base URL | `<area>ApiUrl` |
| Injected Angular services | after their class: `httpClient`, `matDialog`, `snackBar` |
| `GET` / `GET` that may answer nothing / `GET` that also publishes into a subject | `get…` / `find…` / `reload…` |
| `POST` creating / `PUT` / `DELETE` | `create…` (plus what else it does: `…AndImport`) / `update…` or `replace…` / `delete…` |
| Action endpoint | the glossary verb: `run…`, `sync…`, `rescan…`, `cancel…`, `restore…`, `import…`, `export…` |
| Subjects | private `<value>Subject`, public `<value>$`; an event subject says what happened (`linksChanged$`) |

Values: a `Date` parsed from an ISO string keeps the string's `…At` name (`lastSyncedAt`); a dry-run
flag is `isDryRun` (the query parameter stays `dryRun`); constant tables are `UPPER_SNAKE_CASE`, maps
`<VALUE>_BY_<KEY>` (`HELP_TEXT_BY_COMPARATOR_NAME`); a text shown to the user ends with `…Label` or
`…TooltipText`. When a variable used in a shorthand property (`{ action, note }`) is renamed, the key
is written out (`{ action: linkAction, note }`), so that the JSON key and the query parameter do not change.
