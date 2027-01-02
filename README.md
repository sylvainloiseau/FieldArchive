# FieldArchive — An application for the description of linguistic fieldwork data

Manage and describe linguistic fieldwork archives using RDF.

![Editing entity](Doc/img/EntityDetail.png)

## Scenario

This application help describe and organize the documents, pieces of data and artifacts collected and created during fieldwork by scientific such as linguists and anthropologists: specimen, media, photo, drawings, booknotes, biographic information, information regarding places, groups, event, etc. All this information form a network of connected entities: people with event, with document, photo, etc.

Most of this information cannot be described and stay in boxes. Other are described in dedicated applications that cannot be connected together (biographic database, photo collection management system, etc.)

FieldArchive help aggregating the information that you have entered in your favorite applications, to complete them with information you enter in FieldArchive, and to connect everything together, in order to create a searchable, discoverable and archivable data set. 

## Key features

- Use the [RiC ontology](https://www.ica.org/standards/RiC/RiC-O_1-1.html) as well as a couple of other popular ontologies out of the box (FOAF, SKOS, Dublin Core, PREMIS, BIBO, BIBFRAME…)
- Create and manage projects.
- Create and edit entities (person, place, document, event, etc.) within the app.
- Define optional *ExternalDataSources* for your project: an ExternalDataSource consist of data that are imported from another application (a photo database manager, etc.) that are read-only in FieldArchive and compartimented: you can drop it, replace it with a fresh import -- so that it reflects the changes you have made in the third-party application -- and so on.
- Perform *record linkage* (matching, deduplication) in order to identify IRI that describe identical entities in the different DataSources, producing an aggregated description of the places, persons, events, documents and realia coming from various annotation tools.
- Link the files and folders of your computer to the entities that describe them: suggestions from names, dates and contents, creation of the instantiation, record and activity in one click, transcriptions recognised, moved and altered files found again. The full paths never enter the data. See the [illustrations](Doc/Manual.md#illustrations) of what is written.
- Extend the application with additional RDF ontologies (for complex biographical information, detailed proper-name descriptions, etc.): the ontologies are loaded by the application at startup, and the types and properties they define become available in every editing form.
- Query the data with SPARQL, use an LLM to generate SPARQL query from natural language query

The following graphic illustrates how various data sources are aggregated: the internal one (writable in the application), and the ones resulting from syncing with other app. All data sources describe entities (the data point); some of them are identical across data sources (the same person, media, or place referred to from various app) and can be associated (dotted lines).

![DataSources](Doc/img/DataSourceGraph.png)

See the [manual](Doc/Manual.md)

## Installation

Download the latest release from the [GitHub releases page](https://github.com/sylvainloiseau/FieldArchive/releases) for your OS.

### Prerequisite

A Java runtime environment (JRE or JDK), version 17 or later, available on your `PATH`.

### First launch on macOS

The macOS application is **not notarized by Apple**, because notarization requires a paid
Developer ID. As a consequence, the first time you open the downloaded application, macOS
displays a warning of the form:

> *Apple could not verify "FieldArchive" is free of malware…*

This is expected and does not mean the application is broken. Downloading a file sets the
`com.apple.quarantine` attribute on it, and macOS refuses to run a quarantined application
that carries no notarization ticket. You only have to lift that restriction **once**; every
later launch works normally. Choose either of the two routes below.

#### Route 1 — System Settings (works on all recent macOS, including 15 Sequoia)

1. Open the downloaded `.dmg` and drag **FieldArchive.app** into your `/Applications` folder.
2. Double-click **FieldArchive** in `/Applications`. The warning above appears: dismiss it
   with **Done**.
3. Open **System Settings → Privacy & Security** and scroll to the bottom of the
   **Security** section, where a notice reads *"FieldArchive" was blocked…*.
4. Click **Open Anyway** and confirm with Touch ID or your password.
5. On macOS 15 (Sequoia) you may need to double-click the application a second time and
   confirm once more. After that, FieldArchive opens directly.

#### Route 2 — Terminal (a single command)

After copying **FieldArchive.app** to `/Applications`, run:

```bash
xattr -dr com.apple.quarantine /Applications/FieldArchive.app
```

This removes the quarantine attribute, so the notarization check no longer applies and the
application opens on a normal double-click.

> **Note:** up to macOS 14, right-clicking the application and choosing **Open**
> was enough to bypass this warning. Apple removed that Control-click override in macOS 15
> (Sequoia), so instructions you may find elsewhere telling you to right-click → Open no
> longer work — use one of the two routes above instead.

## User manual

See [Doc/Manual.md](Doc/Manual.md).

## Running the application from sources

### Requirements

Running the project from sources requires:

- Java 17 or later
- Node.js 18 or later and npm
- Angular CLI: `npm install -g @angular/cli`
- Maven 3.8 or later

### Clone the project

```bash
git clone https://github.com/sylvainloiseau/FieldArchive
cd FieldArchive
```

### Run the application in a browser from the sources

#### Run the Spring Boot backend

Open a terminal in the `Backend` directory:

```bash
cd Backend
mvn spring-boot:run
```

On Windows:

```bash
cd Backend
mvnw.cmd spring-boot:run
```

The backend starts on `http://localhost:8080`. Wait for the following message:

```
Started FieldArchiveApplication in X seconds
```

#### Run the Angular frontend in a browser

Open a terminal in the `Frontend` directory:

```bash
cd Frontend
npm install
ng serve
```

The application is accessible in the browser at `http://localhost:4200`.

### Launch the Electron desktop app from the sources

#### Quick test

From the project root:

```bash
cd Frontend
npm install
ng serve
```

In a second terminal:

```bash
cd ../
npm install
npx electron .
```

#### Development mode

Follow the steps "Run the Spring Boot backend" and "Run the Angular frontend in a browser" above and then:

```powershell
$env:NODE_ENV="development"
npx electron .
```

A window opens and loads the Angular application from `localhost:4200`.

#### Production mode

Compile the frontend and backend first:

```bash
npm run build:frontend   # Build the Angular app into electron/dist/frontend
npm run build:backend    # Build the Spring Boot backend into Backend/target/
```

Then launch:

```bash
npx electron .
```

In production mode, Electron loads the compiled Angular static files and automatically launches the Spring Boot backend in the background.

### Generate a standalone executable for your platform (Windows, Linux, macOS)

```bash
npm run dist
```

This generates a standalone executable for your platform in the `dist-electron/` directory.

## Contributing

The following information may help you explore the codebase.

### Architecture

The application follows a three-layer architecture:

- **Frontend**: an Angular application that runs in the browser or Electron
- **Backend**: a Spring Boot REST API that exposes data and manages business logic
- **Persistence**: an RDF4J NativeStore triplestore that persists RDF data on disk

The frontend and the backend communicate over HTTP REST on port 8080. In development, the frontend runs on port 4200.

### Take the screenshots of the documentation

```bash
npm run build:all                                        # once, and after a change of the application
npm run screenshots                                      # every picture
npm run screenshots -- files-page --project "My project" # one picture, from a copy of one of your projects
```

Each picture is a *scene* of `Doc/screenshots/scenes.js`: the project to open, the clicks that lead to the page, and the file to write in `Doc/img/`. Add a scene to add a picture. The script works on a temporary copy of the project, with a backend of its own: close the project in FieldArchive before, and look at the picture before you publish it, since it shows the content of the project.

### Create a release on GitHub

A GitHub workflow (`.github/workflows/release.yml`) automatically builds the installers for **Linux**, **Windows** and **macOS** when a **tag** is pushed, for example:

```bash
git tag v1.0.0
git push origin v1.0.0
```

The artifacts are attached to the corresponding **Release** on GitHub (`.exe`, `.dmg` and `.AppImage` files, depending on which jobs succeeded).

### REST API

The backend exposes the following endpoints on `http://localhost:8080/`:

#### Projects

| Method | URL | Description |
|---------|-----|-------------|
| GET | /projects | List existing projects |
| POST | /projects | Create a project |
| POST | /projects/open | Open a project |
| GET | /projects/current | Get the currently active project |
| POST | /projects/close | Close the active project |
| ...  | ... | ... |

#### Data Sources

| Method | URL | Description |
|---------|-----|-------------|
| GET | /data-sources | List the sources |
| POST | /data-sources/internal | Create an internal source |
| POST | /data-sources/external | Create an external source |
| PUT | /data-sources/{shortName} | Modify a source |
| DELETE | /data-sources/{shortName} | Delete a source |
| POST | /data-sources/{shortName}/sync | Sync an external source |

#### Files

| Method | URL | Description |
|---------|-----|-------------|
| GET, POST | /files/defined-folders | List and add the folders of the project |
| PUT | /files/defined-folders/by-iri/root-path | Give the path of a folder on this computer |
| GET | /files/items | Files and folders of a defined folder, with their associations |
| GET | /files/candidates | Entities proposed for a file, with their reasons |
| POST | /files/associations | Associate files or a folder with entities, existing or new |
| POST | /files/association-changes/{changeId}/undo | Undo a change |
| GET | /files/report | CSV report |
| ...  | ... | ... |

#### SPARQL

| Method | URL | Description |
|---------|-----|-------------|
| POST | /sparql/select | Run a SELECT query |
| POST | /sparql/update | Run an UPDATE query |

## Authors

- Mohamed Saber Mahjoub (Main developer and computer science student at [Institut Galilée](https://galilee.univ-paris13.fr))
- Khaoula Charef (computer science student at [Institut Galilée](https://galilee.univ-paris13.fr))
- Mehrez Bey (computer science student at [Institut Galilée](https://galilee.univ-paris13.fr))
- Noha Aqaoui (computer science student at [Institut Galilée](https://galilee.univ-paris13.fr))
- Vitor Tomas Rodrigues Jordão (computer science student at [Institut Galilée](https://galilee.univ-paris13.fr))
- Sylvain Loiseau

## License

FieldArchive, its source code and its documentation, is distributed under the [MIT license](LICENSE). Copyright © 2025-2027 Centre national de la recherche scientifique (CNRS), Sorbonne Paris Nord University, and the authors listed above.

The ontologies, the icon and the software libraries that it contains keep their own licenses: see [THIRD_PARTY_NOTICES.md](THIRD_PARTY_NOTICES.md).
