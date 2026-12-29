# The Files page: associating files and folders with entities

A new page, **Files**, placed after *SPARQL* in the header. It lists the files and folders of one or
several directories of the user's computer (the *defined folders*) and associates each of them with the
entity that describes it. One or more files make a `rico:Instantiation`, itself linked to its Record or RecordPart.
A folder or subfolder is either a RecordResource (`rico:Record`, `rico:RecordSet` or `rico:RecordPart`) or one
Instantiation made of all its files. When these entities do not exist, the page creates them, with their Event if it
is missing too.

Status: **implemented** (2026-12-26). The lameta plugin writes this form (§2.7) since its version 0.0.2, released on
2026-12-29; its plan is in its own repository.

## 0. Decisions

### Decided

- **Paths are recorded with PREMIS 3**, not with `rico:Identifier` (§2).
- **An Instantiation is not a file: it includes one or more `premis:File`** (§2.2). A 4K recording cut into files of
  4 GB is one Instantiation.
- **A folder is what the user says it is** (§2.4): a RecordSet, a Record or a RecordPart; or one Instantiation made of
  all its files, also linked to each file with `relSubType:inc`. A file is therefore described in the same way in every
  case.
- **One property for every folder**: `dcterms:relation`, from the entity to the storage location of the folder. The type
  of the entity says what the folder is. `premis:storedAt` is for the Files only.
- **The actual path of a file is the path of its defined folder + `/` + its relative path.**
- **The defined folder is an entity of the data**, with its name. Only its absolute path, which can reveal a
  user name, stays in the project property graph (§2.3).
- **The lameta plugin will be updated** to write paths this way (§2.7).
- **All the "further ideas" are now part of the plan**, technical properties with PREMIS (§2.5) and dates
  inside the files with a library (§4.7).

- **Date of a created Event**, in this order: the file name, the date inside the file, the folder name, then the older
  of the creation and modification dates. The creation date alone is often that of the copy: in our own test data,
  `131109_03.WAV` was "created" on 2026-10-15, the day of the git checkout. The dialog shows which date was taken and
  offers the others (§3.4).
- **Default names**: editable *name templates*, `{fileName}`, `Record {baseName}` and `Event resulting in {baseName}`
  (§3.4). The Record and the Event drop the extension because `S3.wav` and `S3.mp4` often share them.
- **Choosing the defined folder**: a drop-down in the page header, and a separate settings page. The width goes to the
  list and to the panel of the selected file.
- **Creation**: one dialog showing the whole chain, already filled in (§3.4), plus a one-click button that creates
  everything with the defaults.
- **Technical properties written by default**: original name, size and format. The checksum is optional: it reads the
  whole file, which is slow for video (§2.5).

### Corrections to the request, checked in `rico.rdf` (RiC-O 1.0.1) and in PREMIS 3

- `rico:isDigitalInstantiation` does not exist. The property is **`rico:isOrWasDigitalInstantiationOf`**
  (Instantiation → RecordResource).
- `rico:documents` only accepts a **`rico:Activity`** as its value. For another Event, the property is
  `rico:resultsOrResultedFrom`. The Event created on the fly is therefore an Activity, and the list of link
  properties depends on the type of the event chosen (§2.6).
- The value of a storage location is **`rdf:value`**, as in your example; `rdfs:value` does not exist.
- RiC-O has no property for a path or a URL. RiC-O 1.2, not released, adds `rico:accessURL` and
  `rico:downloadURL` for stable web addresses: usable later beside the path, never for a local path.

## 1. What exists already

1. **The lameta importer already gives the path of each file**, as a plain `rico:identifier`
   ("People/John Doe/John Doe_Consent.txt"), on an Instantiation linked to its Record. The new form is in §2.7.
2. **Those entities have no name for the application.** They have a `rico:title`, which is not in
   `RdfEntityService.NAME_PREDICATES`. The search by name never finds them, links to them show an IRI, and
   lists show any literal (the title or the path). To fix first (phase 0).
3. **Properties with several possible domains are never offered by the editor.** `OntologySchemaExtractor`
   does not read a domain written as `owl:unionOf`, and "+ Add property" leaves out a property without domain.
   Measured with the class itself: 15 of the 37 definitions of PREMIS, among them `storedAt`, `size`, `fixity` and
   `originalName`, and **50 in RiC-O**, among them `hasCreator`, `documents`, `hasDocumentaryFormType`,
   `hasOrHadLanguage`, `isOrWasIncludedIn` and `title`. To fix first (phase 0).
4. **The route `/files` is taken** by the *file viewer*, which no menu opens. The page takes the route; the
   viewer stays as a dialog.
5. **The viewer cannot open a file whose name contains `#` or `?`**: it builds its URL with `encodeURI`,
   which leaves them as they are. Fixed with the shared preview component (§6).
6. **The backend listens on every network interface** (no `server.address`). Once it can list directories,
   that becomes a concern (§4.6).
7. Reused as they are: the look of the matching pages, `MatchingActionsService` as the model for "dry run,
   confirm, apply, Undo", `PartialDate` / `DateInterval` / `RdfLinkedValueLookup` to read dates,
   `TextNormalizer` / `StringSimilarity` to compare names, and `EntityEditorDialogService`.

## 2. RDF model

### 2.1 PREMIS 3 becomes a defined ontology

- **File**: `https://id.loc.gov/ontologies/premis-3-0-0.rdf` (45 KB, RDF/XML), saved unchanged as
  `resources/ontologies/premis.rdf`. The address `http://www.loc.gov/premis/rdf/v3/` leads to its HTML page,
  which refuses downloads by a program. Our parser reads the file: 31 classes, 37 property definitions.
- **Entry of `configuration.json`**:

  ```json
  "http://www.loc.gov/premis/rdf/v3/": {
    "name": "premis",
    "description": "PREMIS 3: files, where they are stored, and their technical properties.",
    "url": "https://id.loc.gov/ontologies/premis-3-0-0.html",
    "file": "ontologies/premis.rdf",
    "mainTypes": ["…/File", "…/Representation", "…/StorageLocation"],
    "mainTerminologies": [],
    "mainProperties": {
      "File": ["…/storedAt", "…/originalName", "…/size", "…/fixity"],
      "Representation": ["…/relationshipSubType/inc"]
    }
  }
  ```
- The prefixes `premis` and `relSubType` are added to `RdfNamespaces.STANDARD_NAMESPACE_BY_PREFIX` and to its
  frontend copy.
- **Two properties used with PREMIS are outside its namespace**: `relSubType:inc` ("includes", from the Library of
  Congress list of PREMIS relationships) and `rdf:value` (from RDF itself). The editor chooses the tab of a property
  by its namespace, so both would fall in *Unknown ontologies*, where a value can only be deleted. A new block of the
  configuration, `borrowedProperties`, declares them for the PREMIS tab:

  ```json
  "borrowedProperties": {
    "http://id.loc.gov/vocabulary/preservation/relationshipSubType/inc":
      { "label": "includes", "domains": ["…/Representation"], "ranges": ["…/File"], "isReadOnly": true,
        "inverseLabel": "is included in" },
    "http://www.w3.org/1999/02/22-rdf-syntax-ns#value":
      { "label": "value", "domains": ["…/StorageLocation", "…/Fixity"], "isReadOnly": true,
        "isShownForDomainsOnly": true }
  }
  ```
  Only one term of the Library of Congress list is needed, so the list itself is not installed. Both are
  read-only in the editor: files and paths are changed from the Files page, which checks them. The label of the
  inverse is for the page of a File, whose Instantiation is an *incoming statement*.
- `rdf:value` is a generic property: an external source may use it for something else than a path or a checksum.
  `isShownForDomainsOnly` keeps it in the PREMIS tab on a StorageLocation or a Fixity only; on any other entity it is
  in *Unknown ontologies*, like any property that nothing describes. *includes* comes from the PREMIS vocabulary
  itself and stays in the PREMIS tab on any entity.

### 2.2 Instantiations and files

PREMIS separates three levels, and RiC-O names the correspondence itself (`rico:Instantiation` is "close to PREMIS
Representation"):

| Level | Class | Example |
|---|---|---|
| Intellectual object | `rico:Record`, `RecordSet`, `RecordPart` | the recording of session 3 |
| Instantiation | `rico:Instantiation` + `premis:Representation` | its 4K version |
| File | `premis:File` | `S3_001.mp4`, `S3_002.mp4` |

**An Instantiation is never a `premis:File`** (the two PREMIS classes are disjoint): it **includes** one or more of
them. A camera that cuts a long recording into files of 4 GB gives one Instantiation with several Files; an original
and its compressed copy are two Instantiations of the same Record.

```turtle
@prefix premis:     <http://www.loc.gov/premis/rdf/v3/> .
@prefix relSubType: <http://id.loc.gov/vocabulary/preservation/relationshipSubType/> .

# ---- internal data source graph ------------------------------------------------
ex:definedFolder1 a premis:StorageLocation ;          # the defined folder, named in the data
    rdfs:label "MyDefinedFolder" .

ex:inst1 a rico:Instantiation , premis:Representation ;
    rico:name "S3 (4K)" ;
    rico:isOrWasDigitalInstantiationOf ex:record1 ;
    relSubType:inc ex:file1 , ex:file2 .              # "includes"

ex:file1 a premis:File ;
    premis:originalName "S3_001.mp4" ;
    premis:storedAt ex:storageLocation1 .
ex:storageLocation1 a premis:StorageLocation ;        # the storage location of the file
    rdf:value "Sessions/S3/S3_001.mp4" ;              # its relative path
    dcterms:isPartOf ex:definedFolder1 .

ex:file2 a premis:File ;
    premis:originalName "S3_002.mp4" ;
    premis:storedAt ex:storageLocation2 .
ex:storageLocation2 a premis:StorageLocation ;
    rdf:value "Sessions/S3/S3_002.mp4" ;
    dcterms:isPartOf ex:definedFolder1 .

# ---- project property graph ----------------------------------------------------
ex:definedFolder1 rdf:value "/Volumes/FieldDisk/MyCorpus" .
```

**Actual path** = the `rdf:value` of the defined folder + `/` + the `rdf:value` of the storage location:
`/Volumes/FieldDisk/MyCorpus/Sessions/S3/S3_001.mp4`. This rule is ours, not one of PREMIS: it goes in
`GLOSSARY.md` and `CLAUDE.md` (§9), and in a demo query.

Reading rules:

- Every data source graph is read, so an external source may bring associations of its own (read-only).
- The inverse of `inc`, `relSubType:isi` ("is included in"), is read as well. Only `inc` is written.
- A storage location with `dcterms:isPartOf` holds a relative path. One without it that other locations are
  part of, or that has settings (§2.3), is a defined folder. Any other one (a shelf, for instance) is ignored.
- The absolute path is only taken from the project property graph. An `rdf:value` found on a defined folder in
  a data source comes from another computer: it is offered as a suggestion, never used by itself.
- A File that no Instantiation includes (its Instantiation was deleted), or a storage location that nothing refers
  to, is not an association.
- The files of an Instantiation are shown in the natural order of their names (`S3_2` before `S3_10`). No order is
  written.

Writing rules:

- One File and one storage location per actual path, **reused** when they exist, whatever their data source.
- The page includes a File in one Instantiation only; adding it to another one offers to move it, and the File keeps
  its IRI and its description. An inclusion written by an external source cannot be removed: the File is then in both
  Instantiations, and the page shows the internal one first.
- An entity of an external source can be associated: only the triples `a premis:Representation` and `relSubType:inc`
  are written on it, in the internal graph, as for any completed external entity. They survive a re-sync as long as
  the source keeps its base IRI.
- **A File is an entity like any other**: it opens in the editor, and the user can describe it, for example with
  `dcterms:description` (Dublin Core applies to every type).
- Removing an association removes `relSubType:inc`, then the File, its technical properties and its storage location
  if nothing else refers to them. The Instantiation stays. Deleting an Instantiation in the editor also deletes the
  internal Files that only it includes. In both cases, a File that the user has described (it has other properties
  than those written by the page) is **kept** with its location, and is found again when its path is associated
  again. No file on the disk is ever touched.
- **A File may have two storage locations**: identical copies (same checksum), for example on a backup disk.

**The relative path** has `/` as separator on every system, no leading or trailing `/`, and no `..`. It is
compared and written in Unicode **NFC**: macOS can return `É` as two characters, and in a test on this computer
the listed name was not equal to its NFC form although the file opens with both. Without this, accented names
would look unassociated when the archive moves between computers. The absolute path is kept as the system gives
it, with `/` on Windows too (`D:/MyCorpus`).

### 2.3 The defined folder: what is where

| Triples | Graph | In the Turtle export | In the backup |
|---|---|---|---|
| type and `rdfs:label` of the folder; everything about the files and subfolders | internal data source | yes | yes |
| absolute path and settings of the folder | project property graph | **no** | yes |

Both have the same subject, the IRI of the folder (`<project prefix>/StorageLocation/<uuid>`):

```turtle
# project property graph: http://cnrs.lacito/app#/projects#<name>/metadata
ex:definedFolder1 a app:DefinedFolder ;
    rdf:value "/Volumes/FieldDisk/MyCorpus" ;
    app:isRecursive true ;
    app:includedMediaKind "AUDIO", "VIDEO" ;         # none: every kind
    app:includedPattern "*.wav" ;                    # none: every file
    app:excludedPattern "tmp/", "*.bak" ;
    app:areHiddenFilesIncluded false ;
    app:areSidecarFilesIncluded false ;
    app:fileNameDateFormat "YYMMDD" .
```

- **The key is the IRI, not the name.** Renaming a folder changes its `rdfs:label` and nothing else. The name
  stays unique among the internal folders, ignoring case, for the user's sake.
- **A folder named by an external source** (lameta) works the same way: its name is in the source's graph, and
  the user gives its path once. The source's `app:sourceLocation` is offered as the path when it exists.
- **A folder without path on this computer** is a *folder to locate*: after an import of Turtle, a new external
  source, or the deletion of its settings. The page offers *Choose its path…*.
- The backup contains the absolute path, hence possibly a user name: the manual says so. Restored on another
  computer, the folder is shown as unavailable until its path is changed.
- Renaming a project moves this graph and does not change the IRIs.
- The *name templates*, the technical properties to write and the lists of §3.8 are properties of the project
  itself, in the same graph.

**The absolute path must not leak.** Two places read every graph today, and both are changed in phase 0:
`RdfEntityService.readEntity` would show the path and the settings among the values of the folder, and the
SELECT of the natural-language agents could send the path to an external service.

### 2.4 Folders and subfolders

Any folder can be associated, at any depth, including the defined folder itself. The user says what it is. The page
gives a folder **one role only**; if an external source gives it the other one, both are shown.

**The entity is always linked to the storage location of the folder with `dcterms:relation`**, and its type says what the
folder is: an Instantiation (or a `premis:Representation`) made of all its files, otherwise a RecordResource
(Record, RecordSet or RecordPart).
`premis:storedAt` would be more precise for an Instantiation, but does not apply to a record resource: the same fact would
then be written with two properties. It is kept for the Files.

**a) A RecordResource: RecordSet (the default), Record or RecordPart.** The folder is not an Instantiation. The link to
its location is enough to remember that the folder `S3` is "Session 3":

```turtle
ex:recordSet1 a rico:RecordSet ;                      # or a Record, or a RecordPart
    dcterms:relation ex:storageLocation3 .
ex:storageLocation3 a premis:StorageLocation ;
    rdf:value "Sessions/S3" ;
    dcterms:isPartOf ex:definedFolder1 .
```

- `dcterms:relation` ("a related resource") applies to any entity and is already known to the application. It counts
  as a folder association only when its value is a storage location; its other uses are left alone.
- It says nothing about the files inside: each has its own association. The dialog offers to include the Records of
  the files in the RecordSet of their folder (§3.4).

**b) One instantiation made of all its files**: page scans, the card of a camera, an image sequence. The Instantiation
is linked to the folder **and** to each file, and the files are described as in §2.2:

```turtle
ex:inst2 a rico:Instantiation , premis:Representation ;
    rico:isOrWasDigitalInstantiationOf ex:record2 ;
    dcterms:relation ex:storageLocation4 ;            # the folder
    relSubType:inc ex:file3 , ex:file4 .              # each of its files
ex:storageLocation4 a premis:StorageLocation ;
    rdf:value "Notebooks/Notebook1" ;
    dcterms:isPartOf ex:definedFolder1 .

ex:file3 a premis:File ;
    premis:originalName "page_001.tif" ;
    premis:storedAt ex:storageLocation5 .
ex:storageLocation5 a premis:StorageLocation ;
    rdf:value "Notebooks/Notebook1/page_001.tif" ;    # from the defined folder, not from Notebook1
    dcterms:isPartOf ex:definedFolder1 .
ex:file4 a premis:File ;
    premis:originalName "page_002.tif" ;
    premis:storedAt ex:storageLocation6 .
ex:storageLocation6 a premis:StorageLocation ;
    rdf:value "Notebooks/Notebook1/page_002.tif" ;
    dcterms:isPartOf ex:definedFolder1 .
```

- **`relSubType:inc` alone says which files belong to the Instantiation.** `dcterms:relation` says that the folder as a
  whole is this Instantiation. Everything that concerns files (state, size, checksum, missing files, report) therefore
  works in the same way, whether they are alone in their folder or not.
- **Which files**: all those that the page shows in the folder, subfolders included. Hidden, sidecar and excluded files
  are left out by the settings of the defined folder. The dialog lists the files, all ticked except those that already
  have an Instantiation and the recognised transcriptions (§3.8), and says why.
- **A file added to the folder later** is *to associate*, with the sure suggestion "in the folder of Notebook 1" (§3.3).
  Nothing is added without the user. A file left out by hand is suggested again, since refusals are not recorded: the
  user describes it otherwise, or excludes it in the settings of the defined folder. The same suggestion completes
  an Instantiation linked to the folder without its files, by an external source or in the editor.
- **Removing the association** of the folder asks: the folder and its files (the default), or the folder alone, which
  leaves an Instantiation with several files (§2.2).
- **Size**: with the default properties, each file adds 11 triples (File, storage location, link, creation dates). A
  folder of 5 000 images adds 55 000, written in about half a second in a test on this computer. The dialog gives
  the number of files before anything is written.

For the defined folder itself, `dcterms:relation` points to `ex:definedFolder1`, without another location.

### 2.5 Technical properties, with PREMIS

Written on the **File** when it is associated, according to the settings. The files of one Instantiation each have
their own:

| Property | Written as | By default |
|---|---|---|
| Original name | `premis:originalName "S3_001.mp4"` | yes: keeps the name if the file is renamed |
| Size, in bytes | `premis:size 4187593113` (`xsd:nonNegativeInteger`) | yes |
| Format | `dcterms:format` → a `dcterms:FileFormat` with `rdfs:label "video/mp4"`, one per format, reused | yes |
| Checksum | `premis:fixity` → a `premis:Fixity`, also typed with the Library of Congress term for SHA-256, with `rdf:value` | no: reads the whole file |

Written on the **Instantiation**:

| Property | Written as | By default |
|---|---|---|
| Date of the recording | `rico:creationDate`, typed `xsd:date`, when it comes from the name or the inside of its first file | no |
| Representation type | `rico:hasRepresentationType` | no |

```turtle
ex:file1 premis:originalName "S3_001.mp4" ; premis:size 4187593113 ;
    dcterms:format ex:format1 ; premis:fixity ex:fixity1 .
ex:fixity1 a premis:Fixity , <http://id.loc.gov/vocabulary/preservation/cryptographicHashFunctions/sha256> ;
    rdf:value "9f86d081884c7d65…" .
```

- These are the forms of the official PREMIS guidelines. For the format they also accept
  `ebucore:hasMimeType`, which would need one more ontology.
- **`dcterms:created` cannot hold the date of the file**: the application already uses it for the creation date of
  the entity, and maintains it by itself.
- **Duration, sampling rate, resolution** have no PREMIS property: its examples take them from EBUCore. They are
  shown in the item panel and not written. Adding EBUCore later would be enough to write them.
- *Update the technical properties* writes them again, for one file or a selection.

### 2.6 The description chain

| Item | Associated through | Then |
|---|---|---|
| One or more files | Instantiation `relSubType:inc` File | Instantiation → Record (default) or RecordPart: `rico:isOrWasDigitalInstantiationOf` |
| Folder, one instantiation | Instantiation `dcterms:relation` location of the folder, and `relSubType:inc` each File | the same |
| Folder, RecordResource | RecordSet, Record or RecordPart `dcterms:relation` location | |
| | | RecordPart → Record: `rico:isOrWasConstituentOf` |
| | | Record → RecordSet of a parent folder (optional): `rico:isOrWasIncludedIn` |
| | | Record or RecordSet → Activity: `rico:documents` |

Link properties offered between a record resource and an event: `documents` (Activity only, the default),
`resultsOrResultedFrom` (the default for another Event), `isAssociatedWithEvent`, `hasOrHadMainSubject`,
`hasOrHadSubject` (a record *about* the event).

The date of a created Activity is a `rico:date` literal typed `xsd:date`, the form lameta2rico writes. When
reading, `rico:date`, `beginningDate` / `endDate` and the linked `rico:Date` entities are all understood.

### 2.7 What the lameta plugin will write

The final form is in the plan of the `lameta2rico` repository, `.claude/plan/premis-files-and-names.md`. It differs from what
follows on two points: the folder is a defined folder of the user, chosen in the form of the data source, whose IRI the
plugin receives; and the names are given with `rico:name`.

```turtle
<base/storageLocation> a premis:StorageLocation ;                  # the folder of the lameta project
    rdfs:label "Kakabe" .

<…/instantiation/John%20Doe_Consent.txt> a rico:Instantiation , premis:Representation ;
    rico:title "John Doe_Consent.txt" ;
    rico:isOrWasDigitalInstantiationOf <…/record/John%20Doe_Consent.txt> ;
    relSubType:inc <base/file/People/John%20Doe/John%20Doe_Consent.txt> .

<base/file/People/John%20Doe/John%20Doe_Consent.txt> a premis:File ;
    premis:originalName "John Doe_Consent.txt" ;
    premis:storedAt <base/storageLocation/People/John%20Doe/John%20Doe_Consent.txt> .

<base/storageLocation/People/John%20Doe/John%20Doe_Consent.txt> a premis:StorageLocation ;
    rdf:value "People/John Doe/John Doe_Consent.txt" ;
    dcterms:isPartOf <base/storageLocation> .
```

- `rico:identifier` no longer holds the path.
- **No absolute path** is written: a source can be shared.
- **The IRIs must be the same at every import**, above all that of the folder: the path given by the user is
  attached to it. They are therefore built from the base IRI and the relative path, never from a UUID.
- The path follows the rules of §2.2 (`/`, NFC).
- Useful addition: `dcterms:relation` from the RecordSet of each session and person to the storage location of its
  folder (§2.4 a), so that folders are associated too.
- lameta knows files, not split recordings: one Instantiation per file. The user can group them on the page, but the
  Instantiations and Records of lameta remain beside the new one, since an external source is read-only (§2.2).
- `Backend/pom.xml` then takes the new version of the plugin. Projects already imported get the new form at
  their next sync; until then, the *same path* suggestion (§3.3) still reads the old one.

## 3. User interface

Same look as the data matching pages: grey page, white rounded cards, header line with the title and the
actions, underlined tabs with counts, `icon-action-button` in the rows, snackbar with *Undo*. The selected
folder, tab, view and filters are kept in the URL.

### 3.1 The page

```
 Files   [ MyDefinedFolder        ▾ ]  ⟳ scanned 10:42          [Report…]  [⚙ Files settings]
 ⚠ lameta-src names the folder "Kakabe" (214 files), not located on this computer.  Choose its path…
┌──────────────────────────────────────────────────────────────┬─────────────────────────────┐
│ To associate 214 │ Associated 88 │ Missing 3 │ Without file 12│                             │
│ ───────────────                                              │ S3.wav                    ✕ │
│ [Tree|List] [Files ▾] [Kind ▾] [Ext. ▾] [Date ▾] [Name…   ]  │ Sessions/S3 · 48 MB         │
│ 37 transcriptions recognised [Review…]                       │ [▶ ──────●──────── 02:31 ]  │
│ ☐ Name              Described by          Kind   Modified    │ Recorded 2026-03-12         │
│ ▾ Sessions          ▤ Sessions                               │ Created 2026-03-14          │
│   ▾ S3              ▤ Session 3 · 2026-03-12                 │ NOT ASSOCIATED              │
│ ☐    ♪ S3.wav       —  [⚡] [＋] [🔗]      audio  2026-03-12  │ [⚡ Create all] [＋ Create…] │
│ ☐    ▶ S3.mp4       ● S3.mp4 › Record S3  video  2026-03-12  │                             │
│ ☐    ✎ S3.eaf       —  [⚡] [＋] [🔗]      annot. 2026-04-02  │ SUGGESTIONS                 │
│   ▸ S4  (6 to associate)                                     │ ◆ Record "Record S3"        │
│                                                              │   same base name as S3.mp4  │
│                                                              │   [Create its instantiation]│
│ 3 selected   [Describe together…]                            │ ◆ Activity "Session 3"      │
│                                                              │   same folder, same day     │
│                                                              │   [Create record + inst.]   │
│                                                              │ [Search name…] [from] [to]  │
└──────────────────────────────────────────────────────────────┴─────────────────────────────┘
```

- **Drop-down**: each folder with its number of files to associate and the badge of its data source. An
  unavailable folder is greyed, disabled and marked ⚠. A banner gives the reason and leads to its settings.
- **Tabs**: the four of the drawing, then *All*. *To associate* is the default, since it is the work left to do.
  The counts are counts of files; folders are counted only when the filter is set to folders, otherwise every
  subfolder would look like undone work.
- **Tree or list**: in the tree a folder is loaded when it is opened. With a filter, folders without any
  match are hidden and the others give their number of matches. The list shows the relative folder in grey
  under the name.
- **Filters**: files / folders / both, media kind, extension, creation or modification date, name pattern.
  Sort on every column.
- **Described by**: clicking the entity opens the *entity editor*. The Record and the Event follow, each
  clickable. A file of an Instantiation with several files gives its rank: "S3 (4K) · file 1 of 2",
  "Notebook 1 · file 3 of 48".
- **Folder rows** have the same three actions as files (§2.4): a RecordSet, a Record, a RecordPart or an Instantiation.
  A folder that is one Instantiation shows its number of files, and those it does not include: "Notebook 1 · 48
  files, 2 not included".
- **Keyboard**, as in the matching review: `j`/`k` move, `space` preview, `enter` open the entity,
  `c` create all, `e` create with the dialog, `/` search, `x` select.

### 3.2 The item panel

It follows the selected row, so that suggestions show without opening a dialog: a preview (audio, video,
image, PDF), size, duration or resolution, dates, the association as a chain, then suggestions and search. When
the item is associated: *Open*, *Remove the association*, *Update the technical properties*, *Show in Finder*. The
chain starts with the File itself: clicking it opens it in the editor, to describe it.

If the user picks an instantiation that already has files, those of the same size are compared by checksum. An
identical copy is added as a second location of that file. Otherwise the panel asks: **another part of the same
instantiation** (the next file of a split recording), or **another instantiation of the same record** (another
format or quality).

### 3.3 Suggestions and search

One list for both. Without text it shows suggestions; with a text or dates it shows search results. A
*description candidate* is an Instantiation, a record resource or an Event, and its button does what is
missing below it:

| Candidate | Button | Written |
|---|---|---|
| Instantiation | *for a file:* Add to this instantiation. *For a folder:* Associate with all its files | the association; for a folder, the link to the folder and to each file |
| Record, RecordSet, RecordPart | *for a file:* Create an instantiation. *For a folder that is a RecordResource:* Associate | Instantiation + association; for a RecordResource, the link alone |
| Event | *for a file:* Create record and instantiation. *For a folder that is a RecordResource:* Create record set | Record + Instantiation + association; for a RecordResource, RecordSet + link |

A folder that §3.4 takes for one instantiation (page scans, card of a camera) gets the buttons of a file.

Each candidate says **why** it is proposed, with its data source:

| Reason | Rule |
|---|---|
| Same path | its `rico:identifier` equals the relative path, or one ends with the other: sources imported before §2.7 |
| Same location | it is linked to a folder above this file, and does not include the file (§2.4) |
| Same file name | its name, title, identifier or original name is the file name |
| Same base name | it describes `S3.mp4`, next to `S3.wav` |
| Same content | one of its files has the same checksum |
| Next part | it includes `S3_001.mp4`, next to `S3_002.mp4` (§3.5) |
| Same folder | it describes the parent folder, or other files of that folder |
| Close date | the date of the event contains the estimated date of the file |
| Similar name | word similarity, as in the search by name |
| Transcription | the rules of §3.8 |

The search reads the names of the Instantiation **and of its parents**: "Session 3" finds the
instantiations of the records that document this event.

**Sure suggestions.** When a suggestion is unambiguous for several files (same path, same location,
transcriptions, split recordings), a line above the list offers to accept them together. *Review…* lists them, all
ticked, before anything is written.

### 3.4 Creating the chain

**⚡ Create all** uses the defaults and asks nothing; the snackbar offers *Undo*. **＋ Create…** opens one
dialog, already filled in, where every line can be changed:

```
 Describe S3.wav                                                        MyDefinedFolder/Sessions/S3
 ┌────────────────────────────────────────────────────────────────────────────────────────────┐
 │ ♪ Instantiation   ( ● New  ○ Add to an existing one )   Name [ S3.wav                    ] │
 │    │ includes   S3.wav · 48 MB                                        [＋ another file…]    │
 │    │ is or was digital instantiation of                                                    │
 │ ▤ Record          ( ● New  ○ Existing  ○ None )   Name [ Record S3                       ] │
 │    │ included in  ☑ "Session 3" (record set of the folder S3)                              │
 │    │ [ documents ▾ ]                                                                       │
 │ ◷ Activity        ( ○ New  ● Existing  ○ None )                                            │
 │      [ Filter by name… ]  from [2026-03-05] to [2026-03-19]  [± 1 week ▾]                  │
 │      ● Session 3 · 2026-03-12 · lameta-src     same folder, same day                       │
 │      ○ Session 4 · 2026-03-13 · lameta-src                                                 │
 └────────────────────────────────────────────────────────────────────────────────────────────┘
 Creates 1 Instantiation and 1 Record, linked to the Activity "Session 3".     [Cancel]  [Create]
```

- *Add to an existing one* lists the Instantiations of the same folder first, with their files. Its Record and its
  Event are then shown, not asked.
- *Existing* shows the candidates of that level, best first, with their dates. The date span is centred on
  the estimated date of the file and widened with one click (same day, ± 1 week, ± 1 month, any).
- *New* for the Activity asks for a name, a date and optionally an activity type. The date line says where
  its value comes from and offers the others: "2026-03-12 *from the file name* · created 2026-03-14".
- When an existing Record already documents an event, the event line shows it and nothing is added.
- The last line says exactly what will be written.

**For a folder**, the dialog first asks what the folder is:

```
 This folder is  ● a RecordResource (Record, RecordSet or RecordPart)    [ Record set ▾ ]
                 ○ one instantiation made of all its files               (scans of a notebook, card of a camera…)
```

The first choice hides the Instantiation line. The second keeps it, and its *includes* line becomes the list of the
files of the folder, "48 files · 1.2 GB", which can be opened to leave some out (§2.4). The default is a
RecordResource, unless the folder holds only images with consecutive numbers or has the structure of a camera card.

**Names.** `{fileName}` and `{baseName}` are those of the file. For several files of one instantiation, they are what
their names have in common (`S3_001.mp4`, `S3_002.mp4` → `S3`); for a folder, the name of the folder.

**The estimated date of a file**, in this order:

1. **The file name.** Eight-digit dates (`2013-11-09`, `20131109`) are read. Six digits are ambiguous (`131109` is
   9 November 2013 or 13 November 2009): they are read only when the defined folder's setting *Dates in file
   names* gives their order.
2. **The inside of the file**: photo, video or audio metadata (§4.7).
3. **The name of its folder**, with the same rules as the file name.
4. **The older of the creation and modification dates.** The least reliable: a copy changes them.

When the name and the inside differ by more than one day, both are shown with ⚠: the clock of the recorder was
probably wrong.

Several files of one instantiation have the date of the first one. A folder has the date in its name, else that of its
first file.

### 3.5 Several files at once

*Describe together…* on a selection, or on the files of a folder. Three questions, with a preview of the result:

- **Instantiations**: one per file (the default), or **the same instantiation** for the selection. Split recordings
  are grouped by default.
  When the selection holds all the files of a folder, *Link the folder too* is ticked: the result is then that of
  §2.4 b.
- **Records**: one per instantiation, one per base name (`S3.wav` + `S3.mp4`, the default), or one for all.
  Transcriptions get a Record of their own (§3.8).
- **Event**: one per record, one per folder (the default), one for all, an existing one, or none.

The dry run shows the tree that will be created and its counts. *Undo* reverts the whole operation.

**Split recordings** are recognised by `SplitRecordingDetector` when all of these hold: same folder, same extension,
same name but for consecutive numbers (`S3_001`, `S3_002`), and every file but the last close to 4 GB, or of one same
size. They are a suggestion with its reason ("next part of S3_001.mp4: same name, 3.9 GB"), never applied by itself.
To check on real cards first: some cameras put the part number before the recording number, and some write 2 GB files.

### 3.6 Missing and altered files

- The ***Missing*** tab lists the associations whose file is no longer there. This is checked on the disk: a file that
  the filters leave out is not missing. It is never deduced while the folder is unavailable. Each line offers the
  files found elsewhere, first those with the **same checksum**, whatever their new name, then those with the same
  name. Only files of the same size are read to compare.
- *Relink* also accepts a folder: `Sessions/S3/` → `Sessions/S03/` repairs every path under it, and its own, after a
  dry run.
- When a whole folder is missing, its files are grouped under one line, which offers to relink the folder.
- An Instantiation with several files stays *Associated* and gives "1 of 2 files missing". A File with two locations is
  missing only when both are.
- **Altered files**: a file whose size differs from the recorded one gets the badge *Altered*. *Verify the
  files…* also compares the checksums, in the background, with its progress and a *Cancel* button. The user then
  updates the technical properties, or restores the file on their side.

### 3.7 Entities without file

The *Without file* tab is the reverse view: the Instantiations of the project that include no File
and are not linked to a folder, by data source. Those linked by `rico:hasOrHadAnalogueInstantiation` are left out,
a tape having no file; those linked to a folder without listing its files are a sure suggestion (§3.3). Each line
offers the files to associate, with the reasons of §3.3, and *Choose a file…*.

### 3.8 Recognising transcription files

Two separate questions: *is this file a transcription?* and *of which recording?* The answer is always a
suggestion with its reasons, never written without the user.

**What is written.** RiC-O has no "derived from" between two records: only `hasGeneticLinkToRecordResource`,
which is symmetric. The documentary form type says which of the two is the transcription.

```turtle
ex:record2 a rico:Record ; rico:name "Transcription of S3" ;
    rico:hasDocumentaryFormType ex:transcriptionType ;      # rico:name "Transcription"
    rico:hasGeneticLinkToRecordResource ex:record1 .        # the Record of S3.wav
```

**Question 1: is it a transcription?** The first rule that applies wins.

| Rule | Applies to | Certainty |
|---|---|---|
| 0. Companion file: never proposed | `.pfsx`, `.etf`, `.eaf.001` (ELAN preferences, templates, backups), `~$…`, `.bak` | — |
| 1. Extension of a transcription tool | `.eaf` (ELAN), `.TextGrid` (Praat), `.flextext` (FLEx), `.trs` (Transcriber), `.cha` (CLAN), `.exb` `.exs` (EXMARaLDA) | certain |
| 2. Shared extension, recognised by its content | `.xml`: Pangloss (`TEXT` or `WORDLIST` with `AUDIO`), TEI of speech. `.txt` `.sfm`: Toolbox (`\_sh`, then `\tx` or `\ref`). `.json` `.tsv`: speech recognition output (start, end, text) | certain |
| 3. Subtitles | `.srt`, `.vtt`, `.sbv`, `.ass`, `.ttml` | probable: may be a translation (`S3.fr.srt`) |
| 4. Word in the name of a document | `transcr…`, `transcripción`… in a `.docx`, `.odt`, `.pdf`, `.txt`, `.xlsx`; SayMore's `S3_Transcription.txt` | possible: needs a recording from question 2 |

The extension is compared ignoring case. Dictionaries (`.lift`) and databases (`.fwdata`) are not
transcriptions. The extensions of rules 1 and 3 and the words of rule 4 are lists the user can extend in the
files settings; that of rule 1 is also the one behind `MediaKind.ANNOTATION` (§4.1).

**Question 2: of which recording?** Again the first rule that applies.

1. **The file names its recording.** The most reliable clue, independent of how files are named:

   | Format | Where |
   |---|---|
   | `.eaf` | `MEDIA_DESCRIPTOR`: `RELATIVE_MEDIA_URL` (optional), else `MEDIA_URL`; there may be several |
   | `.flextext` | `media/@location`, often empty, sometimes a web address |
   | `.trs` | `Trans/@audio_filename`, usually without extension |
   | `.cha` | `@Media:` line, without extension by rule |
   | `.exb` | `referenced-file/@url`, often empty |
   | Pangloss | `SOUNDFILE/@href` |
   | `.TextGrid`, subtitles | nothing: use the next rules |

   These paths often come from another computer (`file:///D:/…`): only the file name is compared, ignoring
   case, extension and Unicode form, first in the same folder, then in the whole defined folder.
2. **Same base name**, once the known endings are removed: `.annotations` (SayMore writes
   `S3.wav.annotations.eaf`), the extension of a recording, `_Transcription`, the words of rule 4, a language
   code, a version or a date. `S3_transcr_v2.docx` gives `S3`. First in the same folder, then in a parallel
   one (`audio/S3.wav`, `transcriptions/S3.eaf`).
3. **The only recording of the folder.** A weak clue, never enough with rule 4 above.

**What the page does with it.**

| Type | Recording found by | Result |
|---|---|---|
| certain | 1 or 2, a single one | "37 transcriptions recognised. *Review…*": listed together, ticked |
| certain or probable | 3, or several possible | first suggestion of the file, not ticked, with the choice of the recording |
| probable or possible | 1 or 2 | first suggestion of the file, not ticked |
| certain | none | "Transcription without recording": Record and form type, no genetic link |

The reason shown is the rule: "S3.eaf names S3.wav", "same base name as S3.wav".

- **Several recordings named by one file** (`S3.wav` and `S3.mp4`): one link if they are instantiations of the
  same Record, otherwise the user chooses.
- **Several transcriptions of one recording** (`S3.eaf`, `S3.TextGrid`, `S3.flextext`): by default one Record
  "Transcription of S3" with three Instantiations of one File each, since they are usually exports of one another. The
  dialog can separate them.
- **Recording not described yet**: both chains are created in the same operation.
- *Describe together* (§3.5) follows the same rule: `S3.eaf` gets its own Record, beside that of `S3.wav` and
  `S3.mp4`.

**Code** (`services/files/transcription/`, no Spring, no RDF): `TranscriptionFileRecognizer` (question 1),
`RecordingReferenceReader` (rule 1 of question 2, one reader per format), `RecordingFinder` (question 2). New
values of `CandidateReason`: `NAMED_IN_FILE`, `TRANSCRIPTION_OF_SAME_BASE_NAME`, `ONLY_RECORDING_OF_FOLDER`.

- Rules 0, 1, 3 and 4 only need the name. Files are opened after the scan, in the background, and the answer
  is kept by path, size and modification date.
- `.flextext` gives its media **after** the text: it is read as a stream to the end, with a size limit. The
  others are recognised from their beginning.
- XML is read without DTD nor external entities: `.trs` files declare `trans-14.dtd`, which must not be
  fetched. A malformed file keeps the answer of its name.
- `.TextGrid` files may be in UTF-16. The words of rule 4 are in several languages: a resource file, to be
  added to the exceptions of *Language* in `CLAUDE.md` (§9).

**Tests**: one short file per format, with and without its recording; a path from another computer; SayMore
names; `S3.fr.srt`; a companion file; a `.txt` and an `.xml` that are not transcriptions; a malformed file.

**Checked**: ELAN's EAF 3.0 schema, the CHAT manual, SayMore's source code, and sample files for FLEx,
Transcriber, EXMARaLDA and Pangloss. **To check on real files first**: TEI, Toolbox, subtitles, speech
recognition output, `.exs`, and ELAN's companion files.

### 3.9 The report

*Report…* exports a CSV file, to check a deposit before sending it: one line per file with its relative path,
kind, size, format, checksum, state (associated, to associate, missing, altered), and the names and IRIs of the
Instantiation, the Record and the Event, with its date. The files of one Instantiation repeat its name. A choice
restricts it to the current filter, and adds the entities without file. It is saved with `FileSaveService`. It
contains **no absolute path**.

### 3.10 The file in the entity editor

A *Files* block under the header:

- on an **Instantiation**: its folder if it has one, then its files, twenty at first, each with its relative path,
  defined folder, size, preview, *Show in Files* and *Show in Finder*. "File not found" or "folder not available"
  replace the preview;
- on a **RecordSet, Record or RecordPart**: its folder, then the files of its Instantiations, five at most, then a
  link to the Files page;
- on a **File**: itself, and the Instantiation that includes it.

The user works on Instantiations and Records. The Files and storage locations stay visible in the PREMIS tab
(`includes`, `stored at`), named after their file name and their path, and open like any entity. A path is changed
from the Files page (*Relink*), where it is checked.

### 3.11 The settings page (`/files/settings`)

Same layout as the matching settings: the list of folders on the left, the form on the right, a preview
below, *Save* / *Discard*, and a guard against leaving with unsaved changes.

- **＋ Add folder** opens the directory chooser first, then the form, the name being that of the directory.
  In a plain browser the path is typed.
- **Folders to locate** come first in the list, with their number of files and *Choose its path…*.
- **Form**: name (read-only for the folder of an external source), path, *include subfolders*, media kinds,
  included and excluded patterns, hidden files, *sidecar files* (`.meta`, `.session`, `.person`, `.sprj` of
  lameta), dates in file names.
- **Preview**: "1 204 files included, 380 left out", with examples and the rule that left each one out.
- **Unavailable folder**: only *Change path…* and *Delete* are enabled. Changing the path first says how many
  of the associated files exist under the new one ("212 of 214 found").
- **Delete** removes the path and the settings: "214 files of 201 instantiations, 12 record sets and 3 record
  parts will keep a relative path in a folder that is no longer located. No file and no entity is deleted.
  Choosing the path of MyDefinedFolder again restores the links." The folder then becomes a *folder to locate*.
  Its entity is deleted only if no file refers to it.
- **For the whole project**: the three name templates, with a live example; the technical properties to write
  (§2.5); the extensions and words of transcriptions (§3.8).

Warnings that do not block: a folder contained in another one, a path that is not a directory.

## 4. Backend

### 4.1 Classes

```
controllers/  FileController (/files), DefinedFolderController (/files/defined-folders)
core/         PremisTerms                   the IRIs of §2: File, Representation, StorageLocation, storedAt, includes…
services/files/
  DefinedFolderService                      folders of the data + their path and settings, availability, renaming
  RelativePath                              normal form (§2.2); refuses absolute paths and ".."
  FolderItemFilter, FilePatternMatcher      which items of a folder are included, and which rule left one out
  FolderScanner                             walks a directory → FolderSnapshot (no Spring, no RDF)
  FolderScanService                         runs the scans in the background, keeps the snapshots in memory
  FileAssociationIndex / …IndexLoader       actual path ↔ entities, read from the data source graphs
  FolderItemService                         snapshot + index → filtered, sorted, paged items
  FileAssociationService                    associate, remove, create a chain, batch, relink, undo
  SplitRecordingDetector                    files that are parts of one recording (§3.5; no Spring, no RDF)
  EntityWithoutFileService                  the reverse view (§3.7)
  FileReportService                         the CSV report (§3.9)
  properties/ EmbeddedMetadataReader        dates, duration, format read inside a file (§4.7)
              FileTechnicalPropertiesWriter the triples of §2.5
              FileChecksumService           SHA-256 in the background; altered and moved files
  candidate/  DescriptionCandidateService   suggestions and search
              DescribableEntityIndex        names, identifiers, dates and parents of the candidates
              CandidateScorer, FileDateEstimator
  transcription/                            §3.8
```

Enums, serialised in `UPPER_SNAKE_CASE`: `FolderItemKind` (FILE, FOLDER), `MediaKind` (AUDIO, VIDEO,
STILL_IMAGE, DOCUMENT, ANNOTATION, OTHER), `FolderAvailability` (AVAILABLE, NOT_LOCATED, NOT_FOUND,
NOT_READABLE), `FolderScanState` (RUNNING, DONE, FAILED), `AssociationState` (ASSOCIATED,
NOT_ASSOCIATED, MISSING), `FolderRole` (RECORD_RESOURCE, INSTANTIATION),
`FileIntegrity` (NOT_CHECKED, UNCHANGED, ALTERED), `DescriptionLevel` (INSTANTIATION, RECORD_RESOURCE, EVENT),
`CandidateReason` (§3.3), `FileDateOrigin` (FILE_NAME, INSIDE_FILE, FOLDER_NAME, CREATED, MODIFIED),
`TechnicalPropertyKind` (§2.5).

`ANNOTATION` is a kind of its own for the formats of the field, which would otherwise be lost among the
documents. Its extensions are those of the first rule of §3.8.

### 4.2 Scanning

- The backend reads the disk, as the importers already do: it works without Electron and can be tested.
- A scan runs in a background thread and the page polls its state, because an external or network drive can
  take minutes. The snapshot stays in memory until *Rescan*, a change of the settings or another project.
- Excluded folders are not entered. Symbolic links are not followed (they may loop). A limit of 200 000
  items ends the scan with a visible warning, never silently.
- Unreadable subfolders are listed as problems and do not stop the scan. An unreadable root gives
  `NOT_READABLE`: on macOS, the message explains the *Files and Folders* permission.
- Availability is checked with a time limit, since a disconnected network drive can block.

**Patterns.** Java's globs are not usable as they are. Checked on this computer: `*.wav` does not match
`A.WAV`, `**/*.wav` does not match a file at the root, `**/tmp/**` does not match `tmp/a`.
`FilePatternMatcher` applies the rules users know from `.gitignore`: case ignored, a pattern without `/`
applies at any depth, a trailing `/` means a folder and its content.

### 4.3 Associations

`FileAssociationIndex` is rebuilt when needed after a `ProjectDataChangedEvent` or a `ProjectOpenedEvent`, like
the usage profile. Every association is resolved to its **actual path**: a file seen through two defined folders,
for example an internal one and that of lameta, is known to be associated in both.

The index follows the links of §2.6: `inc` then `storedAt` for files, `dcterms:relation` for folders, whose role comes
from the type of the entity. A file is associated only through `inc`; a folder above it gives a suggestion, never an
association.

**A folder that is one Instantiation** is read again from the disk when it is associated, since the snapshot may be
old. The operation is refused if a part of the folder cannot be read, rather than list some of the files only.

Every write is **one transaction**: Files, storage locations, new entities, links, original name, size and
format, bookkeeping dates (`InternalDataBookkeeping`), then one `ProjectDataChangedEvent`. **Checksums** come later:
they are computed in the background and written in a second transaction, which *Undo* does not take for an edit and
removes with the rest. New IRIs come from `mintNewEntityIri`.

**Undo.** `FileAssociationService` keeps the statements added and removed by the last 20 changes. Undoing
one is refused (409) when an entity it created has been edited since.

### 4.4 Endpoints

A defined folder is identified by its IRI, passed as a query parameter as everywhere else.

| Method and path | Role |
|---|---|
| `GET /files/defined-folders` | `DefinedFolderDto[]`: name, data source, path, settings, availability, counts; the folders to locate included |
| `POST /files/defined-folders` | create; 409 when the name is taken |
| `PUT /files/defined-folders/by-iri?iri=` | update the name and the settings |
| `PUT /files/defined-folders/by-iri/root-path?iri=&dryRun=` | locate or relocate; the only change accepted for an unavailable folder; answers how many associated files are found |
| `DELETE /files/defined-folders/by-iri?iri=&dryRun=` | the dry run gives the counts of the warning |
| `POST /files/defined-folders/filter-preview` | included and left-out counts for unsaved settings |
| `GET`, `PUT /files/settings` | name templates, technical properties to write, transcription lists |
| `POST /files/scans?definedFolderIri=`, `GET …` | start a scan; its state |
| `GET /files/items?definedFolderIri=&view=&parentRelativePath=&associationState=&…` | `FolderItemPageDto`: items, total, counts of the tabs |
| `GET /files/items/by-path?definedFolderIri=&relativePath=` | `FolderItemDetailsDto`: attributes, technical properties, estimated dates, associations with their chain |
| `GET /files/items/of-entity?iri=&offset=&limit=` | the folders and files of an entity, for the editor (§3.10) |
| `GET /files/entities-without-file?dataSourceShortName=&searchText=&offset=&limit=` | the reverse view |
| `GET /files/candidates?definedFolderIri=&relativePath=&level=&searchText=&from=&to=` | `DescriptionCandidateDto[]`, best first, with their reasons |
| `POST /files/associations?dryRun=` | associate one or more files, or a folder, creating the chain if asked |
| `POST /files/associations/batch?dryRun=` | several items (§3.5) |
| `GET`, `POST /files/associations/sure-suggestions?dryRun=` | list them; accept those ticked |
| `POST /files/associations/relink?dryRun=` | a missing file or folder (§3.6) |
| `DELETE /files/associations?definedFolderIri=&relativePath=&entityIri=&areFilesKept=&dryRun=` | remove one file or folder from an entity; `areFilesKept` for a folder whose files stay in the Instantiation (§2.4); 409 when it comes from an external source |
| `POST /files/association-changes/{changeId}/undo` | undo |
| `POST /files/technical-properties` | write them again for some files |
| `POST /files/verifications?definedFolderIri=`, `GET …`, `POST …/cancel` | compare the checksums; progress and result |
| `GET /files/report?definedFolderIri=&…` | the CSV report |

One request covers the cases of §3.3, for a file and for a folder. Each level is an existing entity, a new
one, or absent (IRIs shortened here):

```json
{
  "definedFolderIri": "http://ex.org/StorageLocation/3f2c…",
  "relativePaths": ["Sessions/S3/S3_001.mp4", "Sessions/S3/S3_002.mp4"],
  "instantiation":  { "newEntity": { "name": "S3 (4K)" } },
  "recordResource": { "newEntity": { "typeIri": "rico:Record", "name": "Record S3" } },
  "includedInRecordSetIri": "http://ex.org/session/S3",
  "event":          { "existingIri": "http://ex.org/session/S3/activity" },
  "eventLinkPropertyIri": "rico:documents"
}
```

Several paths make several Files of the **same** Instantiation. With `existingIri` for the Instantiation, the files are
added to it. A folder is a single path with a `folderRole`: `RECORD_RESOURCE` (no `instantiation`) or `INSTANTIATION`.
With the latter, the backend lists the files itself, except those of `excludedRelativePaths`, left out in the dialog.
The PREMIS entities and types are written by the backend and are not in the request. A new event also takes a
`date`. The answer, `FileAssociationResultDto`, has the `changeId`, the created entities and the items as they
are now.

### 4.5 Changes to existing classes

- **`OntologySchemaExtractor`**: a domain written as `owl:unionOf` gives one definition per class, as ranges already
  do. It also makes 50 RiC-O properties available in the editor, so it is a separate commit, with a look at the
  list of properties offered for a Record, an Instantiation and a Person.
- `RdfEntityService.NAME_PREDICATES`: `rico:title` added after `rico:name`, of which it is a subproperty.
- `displayNameOf` and `nameOrEmptyOf`: then `premis:originalName` for a File and `rdf:value` for a StorageLocation, so
  that the editor shows a file name or a path instead of an IRI.
- `OntologyService`: reads `borrowedProperties` (§2.1), adds them to the property definitions of their ontology and
  gives their IRIs in the catalog, with the label of their inverse (a new field of `OntologyPropertyDto`). The
  editor puts them in the tab of that ontology instead of *Unknown ontologies*, for the values of an entity and for
  its incoming statements.
- `RdfEntityService.readEntity`: ignores the project property graph (§2.3), and gives the first twenty values of
  `relSubType:inc` with their number: an Instantiation can include thousands of files. The others are read by page, like
  the incoming statements.
- `updateEntity` rewrites every property it receives. It ignores the read-only borrowed properties, as it does the
  bookkeeping dates; otherwise, saving an Instantiation would remove the files that the editor has not loaded.
- **The SELECT of the natural-language agents** no longer reads the project property graph. The user's own queries,
  on the SPARQL page, still do.
- `deleteEntityFromInternalSource`: also deletes the internal Files, storage locations and Fixity that only the
  deleted entity had, except the Files that the user has described (§2.2). Deleting a defined folder that has files
  is refused (409), with a link to the files settings.
- `PartialDate` and `DateInterval` move from `services/matching/scoring` to `core`, now used by two areas.
- `demo-queries.json`: "Files with their actual path", "Files and the entities that describe them",
  "Instantiations without file".

### 4.6 Security

- A path received is always *defined folder + relative path*, resolved and checked to be inside the root.
  Only creating, relocating or previewing a defined folder accepts an absolute path.
- No endpoint serves the content of a file: previews keep using `file://`, as today.
- `server.address=127.0.0.1`, so that other computers of the network cannot list the user's files. A separate
  commit, to test on the three systems: Electron and the page call `localhost`, which may resolve to IPv6.
- The absolute path is in the backup and in the answers of the backend, never in the Turtle export, the report,
  the matching files or the agents' prompts.

### 4.7 Reading inside the files

**Library**: `com.drewnoakes:metadata-extractor` 2.22.0 (Apache 2.0 licence), with its only dependency `xmpcore`:
**about 1 MB** more in the backend JAR. It reads photos (EXIF in JPEG, HEIF, TIFF, PNG and camera formats), video
(MP4, MOV, AVI) and WAV, and gives the format, duration and resolution of §2.5 as well.

Tried on two WAV files made for the purpose, it has two gaps, filled by a short reader of our own:

- **It does not read the broadcast WAV date** (`bext` chunk: origination date and time), the one field recorders
  write. The chunk has a fixed structure.
- **It cuts the last character of the WAV creation date** (`ICRD`) when the text has no final zero: "2013-11-09"
  became "2013-11-0". We read this field ourselves.

Rules:

- Dates that cannot be true are ignored: before 1970, in the future, or the default date of a device
  (1904-01-01, 1970-01-01, 2000-01-01).
- The date of an MP4 or MOV file is in UTC and is converted to the time zone of the computer; the item panel
  gives its origin.
- Reading happens in the background after the scan, and only opens the files shown or being associated. For a
  folder that is one Instantiation, every file is opened for its format, with a progress bar, and the first one for
  its date. The
  result is kept by path, size and modification date. A damaged file gives no date and never stops the scan.

**Sizes.** The library is in the backend and does not count in the Angular budgets. The page itself does: `main.js`
is 1.96 MB, for a warning at 2 MB and an error at 3 MB. The Files pages are loaded on demand (`loadComponent`), and
the budgets of `angular.json` are raised if needed: `initial` to 2.5 / 3.5 MB, `anyComponentStyle` to 6 / 10 kB.

## 5. Electron

`showItemInFileManager(path)` (`shell.showItemInFolder`) in `main.js`, `electron-preload.js` and
`electron.d.ts`. The present function only accepts directories. Opening a file with its default application is
left out: the archive may contain scripts.

## 6. Frontend

```
components/files/            files-page, folder-item-list, folder-item-panel, description-candidate-list,
                             entity-without-file-list, describe-item-dialog, describe-items-dialog,
                             sure-suggestions-dialog, relink-dialog, file-verification-dialog, file-report-dialog
components/files-settings/   files-settings-page, defined-folder-editor, folder-filter-preview
components/entity-editor-dialog/  entity-files-block (§3.10)
shared/ui/file-preview       the preview, out of file-viewer: used by the item panel, the editor and the viewer dialog
services/                    FileHttpService, DefinedFolderHttpService,
                             FileAssociationActionsService (dry run, confirm, apply, Undo; associationsChanged$)
models/                      folder-item.model.ts, defined-folder.model.ts
shared/utils/file-paths.ts   fileUrlOf (each segment encoded: fixes "#" and "?"), baseNameOf, extensionOf
```

- `nav-bar`: `{ label: 'Files', path: '/files', needsProject: true }` after SPARQL.
- `app.routes.ts`: `/files` → `FilesPageComponent`; `/files/settings` with the same guard as the matching settings.
  Both with `loadComponent` (§4.7).
- `file-viewer` is no longer a page: by the naming rules it becomes `file-viewer-dialog`.
- The list uses the CDK virtual scroll (`@angular/cdk` is already installed), for folders with thousands of files.
- `describe-item-dialog` reuses `description-candidate-list` for its *Existing* choices.
- `property-sheet.ts`, `incoming-statement-rows.ts`: the namespace of a property is asked to one helper of
  `shared/utils/ontology-catalog.ts` that knows the borrowed properties, instead of `isIriInNamespace` alone (§2.1).
  `rdf:value` and `includes` are read-only rows, `includes` with *Show more*.

## 7. Phases

Each phase leaves the application usable.

| Phase | Content | Done when |
|---|---|---|
| 0. Foundations | PREMIS and the borrowed properties (§2.1); §4.5 except the deletion (phase 3), `PartialDate` (phase 4) and the demo queries (phase 2); `server.address` | `storedAt` and `hasCreator` are offered by "+ Add property"; lameta records are found by name; the example of §2.2, imported as Turtle, is readable in the editor, `includes` in the PREMIS tab |
| 1. Defined folders | `DefinedFolderService`, scanner, filters, settings page | folders are added, located, renamed and deleted with the right warnings; an unplugged disk shows ⚠; the Turtle export has no absolute path |
| 2. The page, read-only | scan service, association index, tree, list, tabs, filters, item panel with preview, new route | the examples of §2.2 (two files, one Instantiation) and §2.4 (both kinds of folder) show as associated |
| *lameta plugin* | *§2.7, in its own repository* | *`Test2` imported and its folder located: every file is associated* |
| 3. Associate | Files written with their original name (their display name) and size; association of files and folders with an existing entity by search, a file added to an Instantiation that has one, a folder associated with an Instantiation and all its files, removal, *Undo*, *Show in Finder* | a file and a subfolder are associated with entities of an external source and stay so after a re-sync; the pages of a scanned notebook are associated in one action, and each opens in the editor |
| 4. Suggestions | candidate index, reasons, dates in names and inside files, sure suggestions | a `bext` date is proposed for the event of a recording |
| 5. Creation | *Create all*, the chain dialog, name templates | the cases of §3.3 each take one click, for a file and for a folder |
| 6. Technical properties | the rest of §2.5: format, checksum, date; *Verify the files* | an altered file is reported |
| 7. The file in the editor | the *Files* block (§3.10) | an Instantiation is played from its own page |
| 8. Several files, missing files | *Describe together*, split recordings, the *Missing* tab, relink, moved files found by checksum | a recording cut in three files gets one Instantiation in one click; a renamed session folder is repaired in one action |
| 9. Transcriptions | §3.8 | `S3.eaf` gets its own Record, linked to that of `S3.wav`, in one click |
| 10. Overview | the *Without file* tab, the report | the CSV file of `Test2` lists every file and every entity without file |

Phases 0 to 5 cover the first request; 6 to 10 the additions, which are independent of one another except that 8
uses the checksums of 6.

## 8. Tests

Backend, on `OpenProjectTestBase` and a temporary directory:

- `OntologyServiceTest`: the borrowed properties are in the PREMIS entry of the catalog, read-only.
- `OntologySchemaExtractorTest`: a union domain gives one definition per class; `premis:storedAt` applies to File
  and Representation, `rico:hasCreator` to its two classes.
- `RelativePathTest`: NFC and NFD, `..`, absolute paths, a Windows path.
- `FilePatternMatcherTest`: the three cases of §4.2. `FolderScannerTest`: exclusions, links, limit, unreadable folder.
- `DefinedFolderServiceTest`: unique name, renaming, a folder of an external source located then re-synced, project
  renamed, backup and restore, **no absolute path in the Turtle export, in `readEntity` nor in the agents' SELECT**.
- `FileAssociationServiceTest`: the examples of §2.2 and §2.4 read and written; a file added to an Instantiation that
  has one, then removed; a folder as RecordSet, Record and RecordPart; a folder as Instantiation, with all its
  files, with a file that already has an Instantiation, with a file added later, with an unreadable subfolder, then
  removed with and without its files; an Instantiation linked to a folder that lists no file; the role of a folder given by
  the type of its entity, `premis:storedAt` on an Instantiation left alone; a described File kept; a
  File that an external source includes elsewhere; the defined folder itself; `isi` read; another use of
  `dcterms:relation` left alone; reuse of Files and storage locations; two identical copies; external entity,
  removal, undo and its refusal, one transaction (a failure writes nothing).
- `SplitRecordingDetectorTest`: three parts, a missing part, two short files with consecutive numbers (not a split).
- `FileTechnicalPropertiesWriterTest`: the forms of §2.5, one FileFormat per format.
- `FileChecksumServiceTest`: *Undo* after the checksums are written; altered file, moved and renamed file.
- `EmbeddedMetadataReaderTest`: `bext`, `ICRD` with and without final zero, EXIF, MP4, impossible dates, damaged file,
  empty file (the recordings of `Test2` are empty).
- `FileDateEstimatorTest`: the order of §3.4, six digits with and without the setting, a copied file.
- `DescriptionCandidateServiceTest`: `Test2` imported with the old and the new form of the plugin.
- `EntityWithoutFileServiceTest`, `FileReportServiceTest`: analogue instantiations left out; no absolute path.
- `RdfEntityServiceTest`: `rico:title`; the names of a File and a StorageLocation; deleting an Instantiation deletes its
  internal Files only, and keeps those the user has described; saving an Instantiation keeps its files, saving a
  StorageLocation keeps its `rdf:value`; an Instantiation with 5 000 files is read by page.
- Transcriptions: see §3.8.

Frontend: specs for `file-paths.ts`, for the request built by the chain dialog and for the borrowed properties. The
pages are checked by hand, in a browser and in the packaged application (directory chooser, preview, macOS
permission).

## 9. Documentation

**`CLAUDE.md`**
- *DefinedOntologies*: PREMIS 3 (`premis.rdf`) and where it comes from. `configuration.json`: `borrowedProperties`.
- *REST endpoints*: `/files` and `/files/defined-folders` in the list of paths, and one row per controller.
- *Data model*: the absolute path and settings of the defined folders in the row of the project property graph; the
  new `NAME_PREDICATES`; and these invariants:
  - **the actual path of a file is the path of its defined folder** (`rdf:value` in the project property graph)
    **+ `/` + its relative path** (`rdf:value` of its storage location, in the data);
  - the absolute path is only written in the project property graph, and never leaves it for the Turtle export, the
    report or the agents;
  - an Instantiation (also a `premis:Representation`) is never a `premis:File`: it includes one or more of them
    (`relSubType:inc`), and the technical properties are those of each File;
  - the entity that describes a folder is linked to its storage location with `dcterms:relation`: a RecordSet, a Record
    or a RecordPart, or one Instantiation made of all its files, which also includes each File; its type says which;
  - `relSubType:inc` alone says which files belong to an Instantiation; the editor never writes it;
  - relative paths are in NFC with `/`; the key of a defined folder is its IRI.
- *Ontology handling*: domains written as `owl:unionOf`.
- *Backend component relations*: a section *Files (`services/files/`)*, like the one on data matching, with the
  metadata library. *Importers*: the form of §2.7, expected from any plugin that describes files.
- *Frontend component relations*: the routes, `files-page`, `files-settings-page`, `file-preview`,
  `entity-files-block`, `file-viewer-dialog` in place of `file-viewer`, the three services.
- *Language*: the words of transcriptions, in several languages, among the exceptions.

**`GLOSSARY.md`**
- A new section *Files*, starting with the file and the four terms of the path:
  - **File** (`premis:File`): the entity of one file of the disk. An Instantiation includes one or more Files, also
    when it is a whole folder;
  - **Defined folder**: a `premis:StorageLocation` named in the data, the root of relative paths;
  - **Storage location**: a `premis:StorageLocation` that is part of a defined folder and holds the relative path of a
    File or of a folder;
  - **Relative path**: the path of a file or folder from its defined folder;
  - **Actual path**: the path of the defined folder + `/` + the relative path. Never written in the data.
- Then: folder role (RecordResource or one instantiation), split recording, borrowed property, folder to locate,
  unavailable folder, folder item, media kind, sidecar file, folder scan and snapshot, file
  association, association state, missing file, altered file, relinking, description chain, description candidate and
  its reasons, sure suggestion, estimated file date, date inside the file, technical properties, checksum, name
  template, entity without file, file report, transcription file, companion file, recording named in a file.
- *Pages*: Files page, Files settings page; the *File viewer* moves to *Dialogs*.
- *Dialogs*: Describe an item, Describe together, Sure suggestions, Relink, Verify the files, Report.
- Updated: *Name* (`rico:title`), *Display name*, *Project property graph*, *Electron bridge*. In *Naming in
  the code*, the row "both a page and a dialog" loses its only example.

**`Doc/Manual.md`**: a section *Files page* after *SPARQL page*, saying that a backup contains the path of the
folders. **`README.md`**: key features and REST API.
