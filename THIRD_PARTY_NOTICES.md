# Third-party notices

FieldArchive is distributed under the MIT license (see [LICENSE](LICENSE)). It contains or uses the following works of other authors, which keep their own licenses.

## Ontologies

The files of `Backend/src/main/resources/ontologies/`, shipped inside the backend JAR:

| Ontology | File | Authors | License |
|---|---|---|---|
| [RiC-O](https://www.ica.org/standards/RiC/ontology), Records in Contexts-Ontology | `rico.rdf` | International Council on Archives, Expert Group on Archival Description (ICA EGAD). Copyright 2019-, International Council on Archives (ICA) | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [Dublin Core](https://www.dublincore.org/specifications/dublin-core/dcmi-terms/): Metadata Element Set 1.1, DCMI Metadata Terms, DCMI Type Vocabulary | `dcelements.rdf`, `dcterms.rdf`, `dcmitype.rdf` | Copyright © 2012-06-14 Dublin Core™ Metadata Initiative. http://dublincore.org/about/copyright/ | [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) |
| [FOAF](http://xmlns.com/foaf/spec/), Friend of a Friend (in Turtle) | `foaf.ttl` | Copyright © 2000-2014 Dan Brickley and Libby Miller | [CC BY 1.0](http://creativecommons.org/licenses/by/1.0/) |
| [BIO](https://vocab.org/bio/), a vocabulary for biographical information | `bio.rdf` | Copyright © 2002-2010 Ian Davis and David Galbraith | [CC BY 1.0](http://creativecommons.org/licenses/by/1.0/) |
| [BIBFRAME](https://id.loc.gov/ontologies/bibframe.html) | `bibframe.rdf` | Library of Congress | [CC0 1.0](https://creativecommons.org/publicdomain/zero/1.0/) |
| [SKOS](https://www.w3.org/2004/02/skos/), Simple Knowledge Organization System | `skos.rdf` | Copyright © 2009 W3C® (MIT, ERCIM, Keio) | None stated in the file. The site refers to the W3C [document use](https://www.w3.org/copyright/document-license-2023/) and [software licensing](https://www.w3.org/copyright/software-license-2023/) rules |
| [BIBO](https://www.dublincore.org/specifications/bibo/bibo/), Bibliographic Ontology 1.3 | `bibo.rdf` | Bruce D'Arcus and Frédérick Giasson; maintained by the Dublin Core™ Metadata Initiative | None stated in the file. DCMI publishes its documents under [CC BY 4.0](https://creativecommons.org/licenses/by/4.0/) unless indicated otherwise |
| [PREMIS 3](https://www.loc.gov/standards/premis/ontology/) | `premis.rdf` | PREMIS Editorial Committee, Library of Congress | None stated, in the file nor on the site |

## Icon

The icon of the application (`Extra/Icons/`, `electron/assets/`, `Frontend/public/`) is made from *hieroglyph-male*, [Openclipart](https://openclipart.org/), in the public domain.

## Software libraries

The installers contain the following libraries. Most of them carry their own license and notice files.

### Backend

About 200 Java libraries, in `BOOT-INF/lib/` of the backend JAR. The main ones, and those that are not under the Apache, MIT or BSD license:

| Library | License |
|---|---|
| Spring Boot, Spring Framework, Apache Tomcat, Jackson, Apache Lucene and Solr, Apache Commons, Netty, OkHttp, Guava, Hibernate Validator, Kotlin, metadata-extractor | Apache License 2.0 |
| Eclipse RDF4J | Eclipse Distribution License 1.0 (BSD 3-Clause) |
| Anthropic Java SDK, SLF4J | MIT |
| OpenAI Java SDK | Apache License 2.0 |
| Adobe XMPCore, LWJGL, JSONLD-Java, Stax2 API | BSD |
| Eclipse Jetty | Apache License 2.0 or Eclipse Public License (1.0 or 2.0, according to the version) |
| Eclipse Collections, JTS | Eclipse Distribution License 1.0 or Eclipse Public License (1.0, 2.0) |
| Logback | Eclipse Public License 1.0 or GNU LGPL |
| Jakarta Annotations, Jakarta JSON Processing | Eclipse Public License 2.0 or GNU GPL 2 with the Classpath Exception |
| ricimporterplugin, and the importer plugin lameta2rico (`ricImporterPlugins/`) | MIT |

The complete list, with the license that each library declares, is written in `Backend/target/generated-sources/license/THIRD-PARTY.txt` by:

```bash
cd Backend && mvn org.codehaus.mojo:license-maven-plugin:2.5.0:add-third-party
```

### Frontend

Angular, Angular Material, CodeMirror, zone.js and Tailwind CSS (MIT), RxJS (Apache License 2.0), tslib (0BSD). The build writes their license texts in `3rdpartylicenses.txt`, in the `frontend/` directory of the installed application.

### Desktop application

- [Electron](https://github.com/electron/electron/blob/main/LICENSE) (MIT), which contains Chromium and Node.js, under the licenses listed in the `LICENSES.chromium.html` file of each Electron release;
- find-process and its dependencies (MIT).

## Source repository only

The scripts of the Maven wrapper (`Backend/mvnw`, `Backend/mvnw.cmd`) are under the Apache License 2.0.
