# FieldArchive — An application for the description of linguistic fieldwork data

Linguistic fieldwork data consist of a variety of objects: texts, maps, recordings, stimulus sets, still images, specimens of various kinds of realia, information about people, places, events. This data is a dense web of relations: between people and the data sessions they participate in, or the recordings or photos they are featured in; between an event and the documents and recordings it produces; between an event and photos and places; etc.

Linguists have few solutions for the description of this data, that would make them 1/ more searchable and discoverable on one hand, and 2/ more archivable for future use and future research questions on the other hand, whereas this contextualization of the linguistic material proper could turn out, in the future, to be the only remaining data about the language and be precious for authorizing new kinds of research, as stressed by the documentary linguistic perspective.

This application tries to address these needs. It has the following features:

- *It does not try to replace existing apps when they exist for specific types of data.* Many useful applications exist for the annotation of specific types of data (photographs, biographical data, etc.). They can obviously not be replaced as input devices.   
  - Instead, the FieldArchive app lets you define "External sources" for data regularly re-imported from such apps, and aggregates that data with data created directly in the app. Data coming from external sources cannot be modified or deleted in the application; instead, they can be edited in the source application and imported again (unless one decides to import them permanently).
  - *FieldArchive offers an algorithm for data deduplication (or record linkage)*: identical entities can be referred to using different IDs in different data sources. The algorithm identifies IDs likely to refer to the same real-world entity in two data sources, and allows users to confirm or reject such linkage. Once linked, the application will smoothly aggregate data from different sources.
- *FieldArchive uses RDF as the data model for the representation of data.* RDF allows you to link data easily and to use various ontologies according to the user's needs.
  - *FieldArchive facilitates the use of an archiving ontology, RiC-O [Records in Contexts](https://www.ica.org/standards/RiC/RiC-O_1-1.html)*. RiC-O is defined for archival use and helps to describe the data in a way suitable for archivists.
  - However, the user can refer to any other ontology to describe the data, such as PNV [Person Name Vocabulary](https://www.lodewijkpetram.nl/vocab/pnv/doc/) for complex naming systems, [Bio](https://vocab.org/bio/) for biographical data, the [Dublin Core](https://www.dublincore.org/specifications/dublin-core/dcmi-terms/) vocabularies (the fifteen elements `dc:`, the DCMI Metadata Terms `dcterms:` and the DCMI Type Vocabulary `dcmitype:`) for general descriptive metadata, etc.
- RDF data can be searched with the SPARQL language. Since SPARQL is powerful but complex, FieldArchive offers:
  - an editor with helper buttons
  - an interface that uses LLM in order to turn a question in natural language into a SPARQL query.

## Configuration and data directory

An application configuration directory is created at `$APP_CONFIG_DIR/FieldArchive`, where $APP_CONFIG_DIR is the directory for application configuration files in your system (typically `~/.config/` on Unix-like systems, `~/Library/Application\ Support/` on macOS).

## Main pages

### Project management page

The home page provides access to the project management page, where you can create, list and open projects. Only one project can be active at a time.

You can export a project into a zipped archive in order to back it up, share it with others, or reinstall it on a different machine.

![Project management page](img/ProjectPageWithAction.png)

### Data sources management

![Data source management page](img/DataSourcePage.png)

Re-importing ("syncing") data annotated in a third-party app is a core feature: the user can export data from a third-party tool (such as [Tropy](https://tropy.org), [Lameta](https://www.lameta.org/home), [Gramps](https://gramps-project.org)) and re-import it into FieldArchive when necessary, replacing the previously imported data.

Two different types of sources are supported:

- **Internal data source**: annotations that are entered directly into the application and can be modified
- **External data source**: annotations that are imported from a file produced by a third-party tool. These sources are read-only in the application and can be re-imported at any time

A data source corresponds to a named graph in the RDF4J triplestore.

On the data source management page, you can create a new External data source, give it a name and choose how it is imported (**Import with**):

- **Sync with an RDF file**: give the location of an RDF file (Turtle, RDF/XML, N-Triples, TriG, JSON-LD…; the format is recognised from the file extension). After modifying the data in the corresponding application, export it again as an RDF file and re-import it.
- **An importer plugin**, such as **lameta**: the plugin reads the application's own data directly — for lameta, the project folder — and converts it to RDF, without any intermediate file. For lameta, choose the **Folder of the project** in the list, which holds the folders of the *Files* page (see below), or **Create a new folder…**: its path and a name are enough. The files of the lameta project are then already associated with their descriptions in the *Files* page, a transcription being linked to the recording that has the same name; and if the project moves, you choose its new path once. A lameta source imported with an earlier version asks for its folder at the next synchronisation, and proposes to create it from the path it had. The **Importer options** let you set the plugin's options (for lameta: whether to include people's contact information, and what to do with fields that have no RiC-O equivalent) and the *base IRI* under which the plugin names the imported entities. Keep the base IRI once the source has been imported: re-imports then give the same identifiers, which the links made with the data matching rely on.

Each import replaces the previous data of that External data source. If it fails, the previous data is kept. The number of imported triples and the plugin's warnings (for instance metadata files that were empty) are shown after the import, and in the source's detail panel.

Importer plugins are found when the application starts in two `ricImporterPlugins` folders: the one shipped with the application, and the one in the configuration directory (see above), where you can add plugins yourself. If a data source refers to an importer that is not installed (for instance a source created by an older version of the application with "Tropy" or "Gramps" as its tool), its edit panel says so and offers to open the plugin folder, to look for plugins again (**Rescan**) after adding one, or to turn the source into a plain RDF file source.

In the application, all triples coming from the various sources are shown together. For instance, all triples describing the same entity are shown on the entity editing page. However, the origin (the data source it comes from) of each triple is indicated with a badge.

### Data matching

![Data matching page](img/MatchingPage.png)

The same person, place or document is often described in several data sources under different IRIs: a speaker recorded in Gramps and photographed in Tropy, for instance. The **Data matching** page (button on the data sources page) finds these entities, lets you confirm or reject each proposal, and remembers your decisions.

- **Source pairs** (left): every pair of data sources, with the number of proposals to review (▲), confirmed links (✓), inferred links (≡) and rejections (✗). ⟳ means the proposals are out of date: a source was re-synced, the settings changed, or links were undone since the last run.
- **Run matching** compares the entities of the two sources and proposes the pairs whose score is high enough. Each proposal can be expanded to see *why*: for each compared property, the two values and their similarity.
- **Accept** (✓, key `a`) or **reject** (✗, key `r`) a proposal; **undo** (↺, key `u`) a decision. Use `j`/`k` or the arrows to move through the list, the space bar to show the details, `c` to compare the two entities side by side, `m` to link an entity by hand. *Accept all ≥ 95 %* accepts the most certain proposals at once.
- **Manual link** links two entities the algorithm did not propose.
- A rejected pair is never proposed again. An entity linked to an entity of the other source is not proposed again for that pair of sources.
- **Inferred links**: if A (source 1) is the same as B (source 2), and B is the same as C (source 3), then A and C are linked automatically. To break an inferred link, undo one of the links it comes from. The application refuses links that would contradict your decisions: two different entities of the same source can never be the same entity, and two entities you rejected can never end up linked through other sources.
- Confirmed and inferred links appear as **Same as** on the entity editing page, and as `owl:sameAs` triples in a dedicated graph that SPARQL queries (and the natural-language agents) can use: `<http://cnrs.lacito/app#/context/matching>`.
- Your decisions are stored in the project folder (`data_matching.json`) and included in the project backup.

**Matching settings** (button on the data sources page, or ⚙ on the matching page) decide what is compared:

![Data matching settings page](img/MatchingSettingPage.png)

- *Type groups* gather equivalent classes from different vocabularies (e.g. `foaf:Person` and `rico:Person`). Only entities of the same group are compared; subclasses are included.
- In each group, *concepts* list the properties expressing the same information (e.g. `foaf:name`, `rico:name`), how to compare them (text, name, date, exact value…), and their weight in the score. A *required* concept must be comparable for a pair to be proposed; the *minimum evidence* prevents a match on a single minor property.
- The *Coverage* column shows, per source, how many entities have a value for each concept; the list of *predicates used by these types* suggests properties not compared yet.
- **Preview** runs the settings being edited on a pair of sources without saving anything, and shows how the proposals would change and how many of your past decisions the settings would reproduce.
- The settings are saved in the project folder (`matching-configuration.json`); *Reset to default* comes back to the bundled settings. They can also be edited as JSON, exported and imported.

### Resources page

![Entities page](img/EntitiesPage.png)

The Resources page allows you to visualize, filter, edit and navigate through the RDF entities of the active project.

Entities can have one or more RDF types: `rico:Person` (in the RiC-O ontology), `foaf:Person` (in the FOAF ontology), maximum one per ontology.

The **Type navigator**, on the left, allows you to see the types grouped by ontology. When you click on a type, you can see the entities that have that type in the table on the right.

For each ontology, the Type navigator first shows the main types for that ontology — the list of main types is configurable. It then shows all the types actually used in the project. Finally it lists "taxonomic" types, i.e. types that are intended for creating taxonomies (e.g. `rico:EventType` is for creating entities describing event types (data session, spontaneous conversation...) that you will reuse for the description of an actual Event).

When you click on an entity in the table on the right, you can open the **Edit entity page**. This page allows you to see and edit the entity's RDF types, as well as its properties.

![Entity detail page](img/EntityDetail.png)

The first line in the form shows the entity type. You can declare one type for each of the declared ontologies. Below there is one tab per declared ontology, showing the entity's properties in that ontology and allowing you to create/edit them.

You can create a new property in an ontology tab only if the entity has a type declared for that ontology. The Dublin Core tabs (`dc`, `dcterms`) are an exception: their properties are meant for any resource, so they can be added to any entity, a `rico:Record` for instance.

In RDF, each property has a given type of object (= value), declared in the corresponding ontology. For example, the property `rico:date` is defined as having a string value in the RiC-O ontology. The property `rico:hasOrHadDescendant` expects an IRI (= the ID) of a `rico:Person`. The application takes care of this: when you create a property defined with a string as object, a text field is offered. When you create a property defined with a `rico:Person` as object, a dropdown list is offered with the existing `rico:Person` entities in your project — or a button "Create" for creating a new `rico:Person` entity on the fly. When there are too many entities for a dropdown list (more than 30, which you can change in the **Preferences**, the gear at the right of the header), the list is replaced by a button that opens a search dialog: type two letters of a name and click the entity.

Some properties are declared without any type of value: all the Dublin Core elements (`dc:creator`, `dc:subject`…), most Dublin Core terms, the SKOS labels and notes. Nothing tells whether their values are texts or links, so they accept both: they are marked **text or link**. A new value is a text; while you type it, the 🔗 button turns it into a link to an entity (of any type), chosen in a dropdown list or the search dialog, and **T** turns it back into a text. In the search dialog you can also type a full IRI or a prefixed name (`dcmitype:Sound`) and click **Use this IRI**, to link a resource outside your project, such as a licence (`https://creativecommons.org/licenses/by/4.0/`). A property may hold texts and links at the same time.

Moreover, properties can have multiple values (if the ontology does not restrict the cardinality explicitly). Several values can then be associated with a property in the application.

#### Triples having the entity as object

Under the properties of each tab, the area **Triples having the entity as object** lists, read-only, the other entities that point to the displayed one: on an Agent, the activities it performed (`<activity> rico:isOrWasPerformedBy <agent>`), the records it created, and so on. Each line reads from the displayed entity: it is named after the inverse property when the ontology has one (*performs or performed*), with the property actually stored under it in grey (*← is or was performed by*). Click an entity to open it; *Back* returns. A small ↔ marks a link that is also stated from the displayed entity, in the other direction. A long list shows its first 20 entities, then *Show N more*. In a tab's name, the number after → counts the displayed entity's properties having a value, the number after ← the properties pointing to it; hover them for the details. The two areas of a tab are titled **Triples having the entity as subject** and **Triples having the entity as object**, each with its counts on the right: "5 properties · 9 triples · 2 relations" for the first, "2 properties · 12 triples" for the second. The relations of which the entity is the source are counted apart: in RDF they are stored from the relation (`<relation> rico:relationHasSource <entity>`), so they are not triples having the entity as subject. The relations of which the entity is the target (see below) are listed in this area too.

When you delete an entity, the confirmation says how many statements of other entities point to it: those of the project's own data are deleted with it; those of external data sources are not changed, and keep pointing to its IRI.

#### Unknown ontologies

Properties that belong to none of the ontologies of `configuration.json` (`rdfs:label`, a vocabulary brought by an import…) are shown in a last tab, **Unknown ontologies**, by their prefixed name (`rdfs:label`). Nothing is known of them, so they cannot be edited nor added: a value of the project's own data can only be deleted, with ×. The tab also lists the triples of such properties having the entity as object. `rdf:value` is shown in this tab too, except on a storage location (the path of a file or a folder) and on a checksum, where it is in the `premis` tab, read-only.

The creation and modification dates (`dcterms:created`, `dcterms:modified`) are shown in the `dcterms` tab, marked *automatic*: the application writes them at each change, and they cannot be edited nor deleted.

#### Relations: links that you can describe

Some links between two entities need more than a line: *who* recorded a session, but also *in which role*, *from when to when*, *how certain* you are. RiC-O offers for this *relation* entities: a `rico:PerformanceRelation` links an Activity (its *source*) to an Agent (its *target*) and can hold its own properties (`relationCertainty`, `relationHasContext`, dates…). Some relations have no direction and simply connect several entities: `rico:SiblingRelation`, `rico:SpouseRelation`, `rico:KnowingRelation`…

The editor shows a relation like a property that can be described:

- the relation's name stands in place of the property name, and each relation is a bullet followed by a small form: its **target** (or, for a relation without direction, the persons it **connects with**), then its own properties, and **+ Add property**;
- the relations listed in the configuration (`mainRelations` in `configuration.json`, e.g. *Performance Relation* on an Activity, *Sibling Relation* on a Person) are always shown: choose a target in the drop-down and the relation is created;
- other relations are added with **+ Add property**, where they are marked *relation* (filter *a relation*);
- ↗ opens the relation itself, × deletes it;
- on the target's page (e.g. the Agent who performed the session), the relations appear read-only in *Triples having the entity as object*, under the name of the inverse link (*performs or performed*);
- the relation types have their own section in the Type navigator, *Relation types*; a relation is listed under the names of the entities it links ("Session 3 → Abigael Kelele").

Every relation has an equivalent **direct link** (for a *Performance Relation*, the property *is or was performed by*). The button ⇄ switches between the two: on a direct link, it turns it into a relation, ready to be described; on a relation, it turns it back into a direct link — after asking for confirmation when the relation holds values that a direct link cannot keep. A relation connecting several persons becomes one direct link per pair of persons.

Deleting an entity also deletes the relations it is the source or the target of. Relations imported from an external data source are shown but cannot be deleted nor switched.

### SPARQL page

The backend exposes a SPARQL endpoint which lets you query and modify the data in the triplestore via SELECT and UPDATE queries. The frontend allows you to enter any SPARQL query and see the results.

When an UPDATE creates or modifies entities in the project's own data, the application sets their creation and modification dates itself, as it does for edits made in the entity editor.

The page is in two columns. On the left, a column that can be folded (« / ») lists the *demo queries* and your five most recently run *saved queries*. On the right:

- the **Name** and **Description** fields, and the kind of the query (SELECT or UPDATE, recognised from the text);
- a line telling what the editor holds: a new query, a saved query (with its number of runs, and "modified" when you changed it), a duplicate, a demo query, or a question asked in natural language;
- the **editor**, with syntax colouring, line numbers, and completion (press Ctrl+Space): the prefixes of the project after nothing, the types and properties of an ontology after `rico:` (or another prefix), the variables already used after `?`, the placeholders after `{{`. When the query cannot be read, the error is shown under the editor and marked at its place in the text. ⌘/Ctrl+Enter runs the query, ⌘/Ctrl+S saves it;
- the **Insert** helpers: *+ PREFIX* (the declarations of the prefixes used in the text, or of every prefix of the project's data), *+ Entity…* (an entity's IRI, found by its name), *+ Type…* and *+ Property…* (a CURIE, with its PREFIX), *+ GRAPH* (the graph of one data source, or of every data source), *+ Same-as* (an `{{entity}}` and its same-as entities), *+ LIMIT 100*, and *Compact IRIs* (full IRIs of known namespaces rewritten as CURIEs);
- **Save** and **Run query** (**Run update** for an UPDATE).

The result of a SELECT is a table. An entity of the project is shown by its name, in blue: a click opens it in the entity editor. Other IRIs (classes, properties) are shown as CURIEs; a literal is followed by its language or datatype. A click on a column title sorts by that column (numbers as numbers), the *Filter* field keeps the rows containing its words, and the *JSON* tab shows the result in the SPARQL results JSON format. **Export** saves the rows shown as CSV, TSV, or SPARQL results JSON. At most 10 000 rows are received: a longer result is cut, and says so.

#### Saved queries

A query (SELECT or UPDATE) can be kept under a name: type a name in the *Name* field above the editor, and an optional description, then press **Save**. The button stays disabled while the name is empty. Saved queries are listed on the *Saved queries* page, opened with the button of the SPARQL page, and are stored in the project directory, in `saved_sparql_queries.json`; they are part of the project's backup and come back with *Create a project from backup*.

A query is saved as written, with its *placeholders* (such as `{{entity}}`, see *Demo queries*) left for the values given at each run.

**Names are unique** in a project. Two names that differ only by upper and lower case, or by spaces at the beginning or end, are the same name. When you save under a name that another saved query already has, the application asks whether to replace it:

- if you confirm, the other saved query is replaced and no longer listed;
- if you cancel, nothing is saved: change the name and save again.

**What a saved query remembers**: its name, description, text, kind (SELECT or UPDATE), the date it was created and last modified, and its *run statistics*: the date of its first run, of its last run, and its number of runs.

- A run counts for a saved query whenever the *Name* field holds its name when you press **Run**, even if you changed the text without saving it.
- Editing a saved query (its name, description or text) keeps its run statistics.
- When a save replaces another saved query of the same name:
  - saving a new query, a demo query or a duplicate under that name keeps the run statistics of the replaced query: it is considered the same query, corrected;
  - renaming a saved query to the name of another one keeps the run statistics of the renamed query; the other one is deleted with its statistics.

On the *Saved queries* page, the table can be sorted by any column and searched (the search also looks into the text of the queries). The *Kind* column tells SELECT queries from UPDATE operations. Each row offers:

- **Run**: back to the SPARQL page with the query's name and text, and the query is run (an UPDATE asks for confirmation first; a query with placeholders waits until you have given their values);
- **Edit**: back to the SPARQL page with the query's name and text, not run; **Save** then updates this saved query, its name or its text;
- **Duplicate**: back to the SPARQL page with the query's text and an empty name, not run; **Save** creates a new saved query once you have typed a name;
- **Delete**, after a confirmation.

#### Demo queries

The *Demo queries* menu (and the side column of the SPARQL page) offers sample queries shipped with the application. Choosing one fills the editor with its text but leaves the *Name* field empty: give it a name of your own to save it.

A query may contain **placeholders**, written between double braces: `{{entity}}`, `{{property}}`, `{{source}}`… A form under the editor then asks for each value (an entity found by its name, a property or a type of the ontologies, a data source, or a text), and the query runs once they are all given. You can write placeholders in your own queries too; they are saved with the query.

### Files page

![Files page](img/FilesPage.png)

The **Files** page links the files and folders of your computer to the entities that describe them. It never moves, changes or deletes a file.

**1. Choose your folders** (*Files settings*). *＋ Add folder* asks for a folder of your computer, the *defined folder*, and proposes its name. In the data, a file is known by the name of its folder and its path inside it (`Sessions/S3/S3.wav`), not by its full path: if the folder moves, or if you open the project on another computer, choose the new path once (*Change…*) and every link works again. For each folder you can leave out subfolders, kinds of files or name patterns (`*.wav`, `tmp/`); the preview shows what is kept and which rule left out the others.

A folder marked ⚠ is not available: its disk is not connected, or it was named by a data source and has no path on this computer yet. *Delete* forgets the path and the settings of a folder; the descriptions stay, and choosing the path again restores the links.

**2. Find the work left to do.** The tabs give the files *To associate*, *Associated*, *Missing* (described, but no longer on the disk), the instantiations of the project *Without file*, and *All*. The files are shown as a tree or as a list, filtered by kind, extension, date or name. ⟳ reads the disk again.

**3. Describe a file.** Select it: the panel on the right plays or shows it, gives its dates, and proposes entities with the reason for each (*same base name as S3.mp4*, *date close to…*). Each button says what it creates:

- **⚡ Create all** creates the instantiation, its record and its activity, linked together, with the default names and the best known date (from the name of the file, else from inside the file, else from the disk). *Undo* is in the message that follows.
- **＋ Create…** shows the same chain first, so that you can change the names and the date, or choose an existing record or activity.
- **a suggestion, or an entity found by the search**, is linked to the file, and what is missing below it is created.

An instantiation can have several files: a recording that a camera cut in several parts, the pages of a notebook. When you add a file to an instantiation that has one, the page asks whether it is another part of it, or another version of the same record.

**Folders** can be described too. A folder is either *a RecordResource (Record, RecordSet or RecordPart)*, or *one instantiation made of all its files* (scans of a notebook, card of a camera): each of its files is then also linked to this instantiation. In both cases, the entity is linked to the folder with the Dublin Core property `dcterms:relation`: its type (instantiation or not) says what the folder is.

**Several files at once**: tick them and press *Describe together…* to say what they share (instantiation, record, activity). The result is shown before anything is written.

**Sure suggestions**: a green line appears when several files can be described without ambiguity: the parts of one recording, files whose path is known already, and transcriptions. ELAN, Praat, FLEx, Transcriber, CLAN and EXMARaLDA files and subtitles are recognised, as well as the recording that they transcribe; a transcription gets a record of its own, linked to that of the recording. *Review…* lists them, and you untick those you do not want.

**4. Keep the links alive.** For a missing file, *Relink…* looks for the same content or the same name elsewhere. When a folder was renamed, relink the folder: everything inside follows. *Verify the files…* compares every associated file with its recorded size, and with its checksum if you turned checksums on in the settings.

**5. Check a deposit.** *Report…* saves a CSV file with one line per file: path in the folder, size, format, state, instantiation, record, activity and date.

In the entity editor, a *Files* block shows the files of an instantiation or of a record, with a preview.

Keys: `j`/`k` or the arrows move in the list, `←`/`→` close and open a folder, the space bar plays the preview, `Enter` opens the entity, `c` creates all, `e` opens *Create…*, `/` searches, `x` selects.

**Privacy.** The full paths of your folders, which may contain your user name, stay out of the data, of the Turtle export and of the report. They are in the project *backup*, so that it can be restored as it was: keep this in mind before you share one.

#### Illustrations

These pictures show what the page writes in four common cases, for a defined folder named *Fieldwork 2019*. Each kind of entity keeps the same shape and symbol: ◷ an event, ▤ a record or a record set, ● an instantiation, a page with a folded corner for a file, and a folder for a storage location. The storage location that has a name (`rdfs:label`) is the defined folder itself; the others have a path inside it (`rdf:value`).

##### *Create all* on a file

Select `Sessions/S1_2019-07-14.wav` and press **⚡ Create all**. The instantiation, its record and its activity are created with the default names, and the date of the activity comes from the name of the file.

![The entities created by "Create all" for one file](img/FilesCreateAll.svg)

```turtle
# "Create all" on the file Sessions/S1_2019-07-14.wav of the defined folder "Fieldwork 2019"
# Written by FieldArchive in the internal data source. The IRIs are shortened: a real one is <prefix of the project>/Record/<identifier>.
# Left out, here and in the picture: the format of the files (dcterms:format) and the dates of creation of the entities (dcterms:created).

@prefix rico:       <https://www.ica.org/standards/RiC/ontology#> .
@prefix premis:     <http://www.loc.gov/premis/rdf/v3/> .
@prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .
@prefix dcterms:    <http://purl.org/dc/terms/> .
@prefix rdf:        <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix rdfs:       <http://www.w3.org/2000/01/rdf-schema#> .
@prefix xsd:        <http://www.w3.org/2001/XMLSchema#> .
@prefix ex:         <http://example.org/archive/> .

# The description, with the default names
ex:activity a rico:Activity ;
    rico:name "Event resulting in S1_2019-07-14" ;
    rico:date "2019-07-14"^^xsd:date .

ex:record a rico:Record ;
    rico:name "Record S1_2019-07-14" ;
    rico:documents ex:activity .

ex:instantiation a rico:Instantiation , premis:Representation ;
    rico:name "S1_2019-07-14.wav" ;
    rico:isOrWasDigitalInstantiationOf ex:record ;
    relSubType:inc ex:file .

# The file and its place
ex:file a premis:File ;
    premis:originalName "S1_2019-07-14.wav" ;
    premis:size "96044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfFile .

ex:locationOfFile a premis:StorageLocation ;
    rdf:value "Sessions/S1_2019-07-14.wav" ;
    dcterms:isPartOf ex:definedFolder .

# The defined folder, there before; its absolute path is not in the data
ex:definedFolder a premis:StorageLocation ;
    rdfs:label "Fieldwork 2019" .
```

This Turtle is also in [img/FilesCreateAll.ttl](img/FilesCreateAll.ttl).

##### A folder as a RecordSet, with a record for each file

1. Select the folder `Sessions/S2` and press **＋ Create…**. Choose *a RecordResource*, then the type *Record set*. The new activity that the window proposes is kept.
2. Select `song.wav` and press **＋ Create…**. Keep the new instantiation and the new record, keep *included in "S2" (record set of the folder)* ticked, and choose *None* for the activity: it is that of the record set.
3. Do the same for `story.wav`.

![A folder described as a RecordSet, which includes the record of each of its two files](img/FilesFolderAsRecordSet.svg)

```turtle
# The folder Sessions/S2 described as a RecordSet, then each of its two files with a Record of its own
# Written by FieldArchive in the internal data source. The IRIs are shortened: a real one is <prefix of the project>/Record/<identifier>.
# Left out, here and in the picture: the format of the files (dcterms:format) and the dates of creation of the entities (dcterms:created).

@prefix rico:       <https://www.ica.org/standards/RiC/ontology#> .
@prefix premis:     <http://www.loc.gov/premis/rdf/v3/> .
@prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .
@prefix dcterms:    <http://purl.org/dc/terms/> .
@prefix rdf:        <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix rdfs:       <http://www.w3.org/2000/01/rdf-schema#> .
@prefix xsd:        <http://www.w3.org/2001/XMLSchema#> .
@prefix ex:         <http://example.org/archive/> .

# "Create…" on the folder: a RecordResource, of the type RecordSet
ex:recordSet a rico:RecordSet ;
    rico:name "S2" ;
    rico:documents ex:activity ;
    dcterms:relation ex:locationOfFolder .

ex:activity a rico:Activity ;
    rico:name "Event resulting in S2" ;
    rico:date "2019-07-16"^^xsd:date .

ex:locationOfFolder a premis:StorageLocation ;
    rdf:value "Sessions/S2" ;
    dcterms:isPartOf ex:definedFolder .

# "Create…" on song.wav: a new Record, included in the record set of the folder, without activity
ex:instantiationOfSong a rico:Instantiation , premis:Representation ;
    rico:name "song.wav" ;
    rico:isOrWasDigitalInstantiationOf ex:recordOfSong ;
    relSubType:inc ex:fileSong .

ex:recordOfSong a rico:Record ;
    rico:name "Record song" ;
    rico:isOrWasIncludedIn ex:recordSet .

ex:fileSong a premis:File ;
    premis:originalName "song.wav" ;
    premis:size "64044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfSong .

ex:locationOfSong a premis:StorageLocation ;
    rdf:value "Sessions/S2/song.wav" ;
    dcterms:isPartOf ex:definedFolder .

# "Create…" on story.wav: the same choices
ex:instantiationOfStory a rico:Instantiation , premis:Representation ;
    rico:name "story.wav" ;
    rico:isOrWasDigitalInstantiationOf ex:recordOfStory ;
    relSubType:inc ex:fileStory .

ex:recordOfStory a rico:Record ;
    rico:name "Record story" ;
    rico:isOrWasIncludedIn ex:recordSet .

ex:fileStory a premis:File ;
    premis:originalName "story.wav" ;
    premis:size "128044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfStory .

ex:locationOfStory a premis:StorageLocation ;
    rdf:value "Sessions/S2/story.wav" ;
    dcterms:isPartOf ex:definedFolder .

# The defined folder, there before; its absolute path is not in the data
ex:definedFolder a premis:StorageLocation ;
    rdfs:label "Fieldwork 2019" .
```

This Turtle is also in [img/FilesFolderAsRecordSet.ttl](img/FilesFolderAsRecordSet.ttl).

##### A folder as a Record, with one instantiation of two files

1. Select the folder `Sessions/S3` and press **＋ Create…**. Choose *a RecordResource*, then the type *Record*. The new activity that the window proposes is kept.
2. Select `tale_part1.wav` and press **＋ Create…**. Click **＋ another file…** and tick `tale_part2.wav`: the new instantiation then has two files. Keep the new record, and choose *None* for the activity.

![A folder described as a Record, and one instantiation that has the two files of the folder](img/FilesFolderAsRecord.svg)

```turtle
# The folder Sessions/S3 described as a Record, then its two files as one Instantiation
# Written by FieldArchive in the internal data source. The IRIs are shortened: a real one is <prefix of the project>/Record/<identifier>.
# Left out, here and in the picture: the format of the files (dcterms:format) and the dates of creation of the entities (dcterms:created).

@prefix rico:       <https://www.ica.org/standards/RiC/ontology#> .
@prefix premis:     <http://www.loc.gov/premis/rdf/v3/> .
@prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .
@prefix dcterms:    <http://purl.org/dc/terms/> .
@prefix rdf:        <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix rdfs:       <http://www.w3.org/2000/01/rdf-schema#> .
@prefix xsd:        <http://www.w3.org/2001/XMLSchema#> .
@prefix ex:         <http://example.org/archive/> .

# "Create…" on the folder: a RecordResource, of the type Record
ex:recordOfFolder a rico:Record ;
    rico:name "S3" ;
    rico:documents ex:activity ;
    dcterms:relation ex:locationOfFolder .

ex:activity a rico:Activity ;
    rico:name "Event resulting in S3" ;
    rico:date "2019-07-18"^^xsd:date .

ex:locationOfFolder a premis:StorageLocation ;
    rdf:value "Sessions/S3" ;
    dcterms:isPartOf ex:definedFolder .

# "Create…" on tale_part1.wav, with "+ another file…": one Instantiation of two files, a new Record, without activity
ex:instantiationOfTale a rico:Instantiation , premis:Representation ;
    rico:name "tale_part" ;
    rico:isOrWasDigitalInstantiationOf ex:recordOfTale ;
    relSubType:inc ex:filePart1 , ex:filePart2 .

ex:recordOfTale a rico:Record ;
    rico:name "Record tale_part" .

ex:filePart1 a premis:File ;
    premis:originalName "tale_part1.wav" ;
    premis:size "160044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfPart1 .

ex:locationOfPart1 a premis:StorageLocation ;
    rdf:value "Sessions/S3/tale_part1.wav" ;
    dcterms:isPartOf ex:definedFolder .

ex:filePart2 a premis:File ;
    premis:originalName "tale_part2.wav" ;
    premis:size "32044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfPart2 .

ex:locationOfPart2 a premis:StorageLocation ;
    rdf:value "Sessions/S3/tale_part2.wav" ;
    dcterms:isPartOf ex:definedFolder .

# The defined folder, there before; its absolute path is not in the data
ex:definedFolder a premis:StorageLocation ;
    rdfs:label "Fieldwork 2019" .
```

This Turtle is also in [img/FilesFolderAsRecord.ttl](img/FilesFolderAsRecord.ttl).

The new record is not linked to that of the folder. The window offers *included in…* only when the folder is a record set, because in RiC-O only a record set includes records. To make the two files an instantiation of the record *S3* itself, choose *Existing* instead of *New* for the record, then select *S3*, which the window suggests. To have the new record included in the description of the folder, describe the folder as a record set: this is the next case.

##### A folder as a RecordSet, with one instantiation of two files

1. Select the folder `Sessions/S3` and press **＋ Create…**. Choose *a RecordResource*, then the type *Record set*. The new activity that the window proposes is kept.
2. Select `tale_part1.wav` and press **＋ Create…**. Click **＋ another file…** and tick `tale_part2.wav`: the new instantiation then has two files. Keep the new record, keep *included in "S3" (record set of the folder)* ticked, and choose *None* for the activity: it is that of the record set.

![A folder described as a RecordSet, which includes one record, whose instantiation has the two files of the folder](img/FilesFolderAsRecordSetOneInstantiation.svg)

```turtle
# The folder Sessions/S3 described as a RecordSet, then its two files as one Instantiation
# Written by FieldArchive in the internal data source. The IRIs are shortened: a real one is <prefix of the project>/Record/<identifier>.
# Left out, here and in the picture: the format of the files (dcterms:format) and the dates of creation of the entities (dcterms:created).

@prefix rico:       <https://www.ica.org/standards/RiC/ontology#> .
@prefix premis:     <http://www.loc.gov/premis/rdf/v3/> .
@prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .
@prefix dcterms:    <http://purl.org/dc/terms/> .
@prefix rdf:        <http://www.w3.org/1999/02/22-rdf-syntax-ns#> .
@prefix rdfs:       <http://www.w3.org/2000/01/rdf-schema#> .
@prefix xsd:        <http://www.w3.org/2001/XMLSchema#> .
@prefix ex:         <http://example.org/archive/> .

# "Create…" on the folder: a RecordResource, of the type RecordSet
ex:recordSet a rico:RecordSet ;
    rico:name "S3" ;
    rico:documents ex:activity ;
    dcterms:relation ex:locationOfFolder .

ex:activity a rico:Activity ;
    rico:name "Event resulting in S3" ;
    rico:date "2019-07-18"^^xsd:date .

ex:locationOfFolder a premis:StorageLocation ;
    rdf:value "Sessions/S3" ;
    dcterms:isPartOf ex:definedFolder .

# "Create…" on tale_part1.wav, with "+ another file…": one Instantiation of two files, a new Record included in the record set of the folder, without activity
ex:instantiationOfTale a rico:Instantiation , premis:Representation ;
    rico:name "tale_part" ;
    rico:isOrWasDigitalInstantiationOf ex:recordOfTale ;
    relSubType:inc ex:filePart1 , ex:filePart2 .

ex:recordOfTale a rico:Record ;
    rico:name "Record tale_part" ;
    rico:isOrWasIncludedIn ex:recordSet .

ex:filePart1 a premis:File ;
    premis:originalName "tale_part1.wav" ;
    premis:size "160044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfPart1 .

ex:locationOfPart1 a premis:StorageLocation ;
    rdf:value "Sessions/S3/tale_part1.wav" ;
    dcterms:isPartOf ex:definedFolder .

ex:filePart2 a premis:File ;
    premis:originalName "tale_part2.wav" ;
    premis:size "32044"^^xsd:nonNegativeInteger ;
    premis:storedAt ex:locationOfPart2 .

ex:locationOfPart2 a premis:StorageLocation ;
    rdf:value "Sessions/S3/tale_part2.wav" ;
    dcterms:isPartOf ex:definedFolder .

# The defined folder, there before; its absolute path is not in the data
ex:definedFolder a premis:StorageLocation ;
    rdfs:label "Fieldwork 2019" .
```

This Turtle is also in [img/FilesFolderAsRecordSetOneInstantiation.ttl](img/FilesFolderAsRecordSetOneInstantiation.ttl).

## Asking questions in natural language

![IA assistant page](img/IAAssistant.png)

The field in the middle of the header ("Ask about this project…", shortcut Ctrl+K / ⌘K) lets you ask a question or give an instruction in plain French or English: *list all persons*, *which recordings were made in 2019?*, *rename Marie Dupond to Marie Durand*, *add the gender "masculine" to Jean Dupond*…

Press Enter: a window opens with the question and a first proposal, written as a SPARQL query, with a short explanation. **Nothing is run until you click** *Run query* (for a question) or *Apply changes* (for a modification).

- A question opens the SPARQL page with the query and its results.
- A modification is applied, then the entity it created or changed is opened in the entity editor.
- *Open in SPARQL editor* lets you check or correct the query before running it. A corrected query is remembered as a correction (see below).

Only the project's own data (the internal data source) can be modified this way; external sources stay read-only.

### Choosing an agent

The drop-down at the top of the window chooses who translates your question:

| Agent | Cost | What it needs | Notes |
|---|---|---|---|
| **Claude (Anthropic)** | paid, a few cents per question | an Anthropic API key (console.anthropic.com) | best results |
| **ChatGPT (OpenAI)** | paid | an OpenAI API key (platform.openai.com) | a ChatGPT Plus/Pro subscription is **not** an API key |
| **Local model (Ollama)** | free | [Ollama](https://ollama.com) installed, and a model downloaded with `ollama pull gpt-oss:20b` (about 16 GB of memory) | nothing leaves your computer; slower (tens of seconds to minutes), less reliable |
| **Built-in (no AI)** | free | nothing | understands only a fixed set of phrasings (click *What can I ask?*) |

API keys can be typed in the window (*Set API key*); they are checked, then saved in `settings/llm-keys.json` in the application's data directory, never in a project or a backup. Environment variables `ANTHROPIC_API_KEY` and `OPENAI_API_KEY`, when set, take precedence.

**What is sent to Claude or ChatGPT**: your question, a description of the RiC-O ontology, statistics on how your project's data is encoded (counts and recurring short values, never names or notes), one sample entity per main type, past questions, and the records the agent looks up to answer (entity names, properties, notes). With the local model or the built-in agent, nothing leaves your computer.

### When the agent asks you back

If a name matches several entities (or none), the agent asks *which one?* and lists the candidates. If the project has no established way of recording what you ask (for example a gender), it proposes the possible encodings — the one used in your data, the one in the configuration, the one defined by RiC-O — and asks you to choose. Your choice is remembered for the project, so the question is asked only once.

### The history of questions

Every question whose query was actually run is recorded in `natural_language_query_history.json` in the project directory (it is included in backups). The agents use the most similar past questions as examples, so they reuse the encodings your project has settled on; a query you corrected in the SPARQL editor counts as a correction and takes precedence. The history is shared by all agents: the built-in agent can even reuse a question first answered by Claude or ChatGPT, with new names. Open *History of this project's questions* in the window to reuse a question or delete an example that taught the agent something wrong.
