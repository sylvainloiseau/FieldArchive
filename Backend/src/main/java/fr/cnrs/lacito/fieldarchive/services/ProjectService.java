package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfContexts;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateInternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.ProjectDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.utils.ProjectsDirectory;
import org.eclipse.rdf4j.model.IRI;
import org.eclipse.rdf4j.model.ValueFactory;
import org.eclipse.rdf4j.model.vocabulary.DCTERMS;
import org.eclipse.rdf4j.model.vocabulary.RDF;
import org.eclipse.rdf4j.model.vocabulary.RDFS;
import org.eclipse.rdf4j.repository.Repository;
import org.eclipse.rdf4j.repository.RepositoryConnection;
import org.eclipse.rdf4j.repository.sail.SailRepository;
import org.eclipse.rdf4j.sail.nativerdf.NativeStore;
import fr.cnrs.lacito.fieldarchive.core.ProjectOpenedEvent;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Lazy;
import org.springframework.stereotype.Service;

import java.io.File;
import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.*;

@Service
public class ProjectService {

    private final DataSourceService dsService ;
    private final ProjectsDirectory projectsDirectory;

    private static final IRI TYPE_PROJECT = org.eclipse.rdf4j.model.impl.SimpleValueFactory.getInstance()
            .createIRI(RdfNamespaces.APP, "Project");

    private static final IRI PROP_PREFIX = org.eclipse.rdf4j.model.impl.SimpleValueFactory.getInstance()
            .createIRI(RdfNamespaces.APP, "prefix");

    private final ApplicationEventPublisher events;

    public ProjectService(BuiltinOntologyService builtinOntologyService,
                          @Lazy DataSourceService dsService,
                          ProjectsDirectory projectsDirectory,
                          ApplicationEventPublisher events
    ) {
        this.builtinOntologyService = builtinOntologyService;
        this.dsService = dsService;
        this.projectsDirectory = projectsDirectory;
        this.events = events;
    }

    /** The project as an RDF subject ({@code app:/projects#<name>}), described in its project property graph. */
    private IRI projectSubjectIri(String projectName, ValueFactory vf) {
        return vf.createIRI(RdfNamespaces.APP + "/projects#" + projectName);
    }

    /**
     * The project property graph ({@code app:/projects#<name>/metadata}): the project's name,
     * description, dates and IRI prefix. Not the metadata graph ({@code RdfContexts.CTX_META}),
     * which describes the data sources.
     */
    public IRI projectPropertyGraphCtx(String projectName, ValueFactory vf) {
        return vf.createIRI(RdfNamespaces.APP + "/projects#" + projectName + "/metadata");
    }

    private final BuiltinOntologyService builtinOntologyService;

    public void initEmptyProjectRepository(String name) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Project's name should not be empty !");
        }

        Path path = projectsDirectory.getPublicPath().resolve(name);
        if (Files.exists(path)) {
            throw new IllegalArgumentException("A project with name \"" + name + "\" already exists.");
        }

        ProjectContext.close();

        Repository repo = createRepository(name);
        repo.init();
        ProjectContext.set(repo, name);
    }

    /** A project name is also a directory name and part of IRIs: letters, digits, '_' and '-' only. */
    private static final java.util.regex.Pattern PROJECT_NAME_PATTERN = java.util.regex.Pattern.compile("[A-Za-z0-9_-]+");

    private static void validateProjectName(String projectName) {
        if (projectName == null || projectName.isBlank()) {
            throw new BadRequestException("The project name must not be empty.");
        }
        if (!PROJECT_NAME_PATTERN.matcher(projectName).matches()) {
            throw new BadRequestException("Invalid project name \"" + projectName
                    + "\": use only letters, digits, '_' and '-'.");
        }
    }

    /** The IRI prefix of new entities must be an absolute IRI (e.g. http://example.org/archive). */
    private static void validateIriPrefix(String iriPrefix) {
        if (iriPrefix == null || iriPrefix.isBlank()) {
            throw new BadRequestException("The IRI prefix must not be empty.");
        }
        try {
            if (!new java.net.URI(iriPrefix).isAbsolute()) throw new java.net.URISyntaxException(iriPrefix, "not absolute");
        } catch (java.net.URISyntaxException e) {
            throw new BadRequestException("Invalid IRI prefix \"" + iriPrefix + "\": it must be an absolute IRI, such as http://example.org/archive.");
        }
    }

    /** Reopens a project's store as it is, without touching its metadata (after a failed create or a rename). */
    private void reopenProjectAsItWas(String projectName) {
        if (projectName == null || !Files.isDirectory(projectsDirectory.getPublicPath().resolve(projectName).resolve("store"))) return;
        Repository repo = createRepository(projectName);
        repo.init();
        ProjectContext.set(repo, projectName);
    }

    /**
     * Creates a project and opens it. Everything is validated before the open project is closed;
     * if the creation fails anyway, its directory is removed and the previously open project reopened.
     */
    public ProjectDto createProject(String name, String description, String prefix) {
        validateProjectName(name);
        validateIriPrefix(prefix);
        Path projectDirectory = projectsDirectory.getPublicPath().resolve(name);
        if (Files.exists(projectDirectory)) {
            throw new ConflictException("A project named \"" + name + "\" already exists.");
        }

        String previouslyOpenProjectName = ProjectContext.getProjectName();
        ProjectContext.close();

        try {
            Repository repo = createRepository(name);
            repo.init();
            ProjectContext.set(repo, name);

            upsertProjectMetadata(name, description, prefix);
            builtinOntologyService.ensureRicoLoaded();

            // Named after the project at creation; later found by its kind, never by this name.
            CreateInternalDataSourceRequest dataSourceCreationRequest = new CreateInternalDataSourceRequest(name+"_internal",name+" internal DataSource ","");
            this.dsService.createInternalDataSource(dataSourceCreationRequest);
            events.publishEvent(new ProjectOpenedEvent(name));

            return readCurrentProject();
        } catch (RuntimeException e) {
            ProjectContext.close();
            deleteDirectoryQuietly(projectDirectory);
            reopenProjectAsItWas(previouslyOpenProjectName);
            throw e;
        }
    }

    private static void deleteDirectoryQuietly(Path directory) {
        if (!Files.exists(directory)) return;
        try (var paths = Files.walk(directory)) {
            paths.sorted(Comparator.reverseOrder()).forEach(path -> path.toFile().delete());
        } catch (IOException ignored) {
            // best effort: a leftover directory is listed as a project only if it has a store/
        }
    }

    /**
     * Ouvre (ou crée) le repository RDF4J du projet et écrit les métadonnées du projet en RDF.
     */
    public ProjectDto openProject(String name, String description, String prefix) {
        if (name == null || name.isBlank()) {
            throw new BadRequestException("The project name must not be empty.");
        }
        if (!Files.isDirectory(projectsDirectory.getPublicPath().resolve(name).resolve("store"))) {
            throw new NotFoundException("No project named \"" + name + "\".");
        }

        // 1) Fermer un projet déjà ouvert
        ProjectContext.close();

        // 2) Ouvrir le store
        Repository repo = createRepository(name);
        repo.init();
        ProjectContext.set(repo, name);

        try {
            recoverProjectPropertyGraphLostByRename(name);
            // 3) Écrire (ou mettre à jour) les métadonnées RDF du projet
            upsertProjectMetadata(name, description, prefix );

            // 4) Charger automatiquement RiC-O dans le projet
            builtinOntologyService.ensureRicoLoaded();
            events.publishEvent(new ProjectOpenedEvent(name));

            // 5) Retour DTO
            return readCurrentProject();
        } catch (RuntimeException e) {
            ProjectContext.close();
            throw e;
        }
    }

    /** The project's NativeStore, in projects/<projectName>/store (a project is a directory with a store/). */
    private Repository createRepository(String projectName) {
        File dir = projectsDirectory.getPublicPath().resolve(projectName).resolve("store").toFile();
        dir.mkdirs();
        return new SailRepository(new NativeStore(dir));
    }

    public void deleteProject(String projectName) throws IOException {
        if (projectName == null || projectName.isBlank()) {
            throw new IllegalArgumentException("Project name must not be empty");
        }
        if (projectName.equals(ProjectContext.getProjectName())) {
            ProjectContext.close();
        }

        Path path = projectsDirectory.getPublicPath().resolve(projectName);

        if (!Files.exists(path)) {
            throw new FileNotFoundException("Project not found");
        }

        if (!Files.isDirectory(path)) {
            throw new IllegalArgumentException("Path is not a directory");
        }

        try (var walk = Files.walk(path)) {
            walk.sorted(Comparator.reverseOrder())
                    .forEach(p -> {
                        try {
                            Files.delete(p);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
        } catch (UncheckedIOException e) {
            throw e.getCause(); // rethrow original IOException
        }
    }

    private void upsertProjectMetadata(String projectName, String description, String prefix) {
        Repository repo = ProjectContext.getRepository();
        try (RepositoryConnection conn = repo.getConnection()) {
            ValueFactory vf = conn.getValueFactory();
            IRI project = projectSubjectIri(projectName,vf);
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName,vf);

            String now = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            String today = LocalDate.now().toString();

            conn.begin();

            // Type + label
            conn.add(project, RDF.TYPE, TYPE_PROJECT, projectPropertyGraph);
            conn.remove(project, RDFS.LABEL, null, projectPropertyGraph);
            conn.add(project, RDFS.LABEL, vf.createLiteral(projectName), projectPropertyGraph);

            // created : si absent, on le met (on ne l’écrase pas)
            boolean hasCreated = conn.hasStatement(project, DCTERMS.CREATED, null, false, projectPropertyGraph);
            if (!hasCreated) {
                conn.add(project, DCTERMS.CREATED, vf.createLiteral(today), projectPropertyGraph);
            }

            // modified : mis à jour à chaque open
            conn.remove(project, DCTERMS.MODIFIED, null, projectPropertyGraph);
            conn.add(project, DCTERMS.MODIFIED, vf.createLiteral(now), projectPropertyGraph);

            // description : optionnel
            if (description != null) {
                conn.remove(project, DCTERMS.DESCRIPTION, null, projectPropertyGraph);
                conn.add(project, DCTERMS.DESCRIPTION, vf.createLiteral(description), projectPropertyGraph);
            }

            if (prefix != null) {
                conn.remove(project, PROP_PREFIX, null, projectPropertyGraph);
                conn.add(project, PROP_PREFIX, vf.createLiteral(prefix), projectPropertyGraph);
            }

            conn.commit();
        }
    }

    public String getCurrentProjectName() {
        ProjectDto dto = new ProjectDto();
        dto.isOpen = ProjectContext.isOpen();

        if (!dto.isOpen) {
            return null; // open=false et tout le reste null
        }

        String name = ProjectContext.getProjectName();

        return name;
    }

    /**
     * Renames a project and/or sets its description. Only the project itself changes: its directory
     * and its project property graph (moved to the graph and subject of the new name). Entity IRIs,
     * the internal data source (found by its kind) and the data matching files are untouched.
     * The project that was open stays open (under its new name if it is the renamed one).
     */
    public void updateProject(String oldName, String newName, String newDescription) throws IOException {
        if (oldName == null || oldName.isBlank()) {
            throw new BadRequestException("The project name must not be empty.");
        }
        validateProjectName(newName);
        boolean isRename = !oldName.equals(newName);

        Path oldPath = projectsDirectory.getPublicPath().resolve(oldName);
        Path newPath = projectsDirectory.getPublicPath().resolve(newName);
        if (!Files.isDirectory(oldPath)) {
            throw new NotFoundException("No project named \"" + oldName + "\".");
        }
        if (isRename && Files.exists(newPath)) {
            throw new ConflictException("A project named \"" + newName + "\" already exists.");
        }

        boolean isRenamedProjectOpen = oldName.equals(ProjectContext.getProjectName());
        if (isRenamedProjectOpen) ProjectContext.close(); // a NativeStore is moved closed

        if (isRename) Files.move(oldPath, newPath);

        Repository repo = createRepository(newName);
        repo.init();
        try (RepositoryConnection conn = repo.getConnection()) {
            ValueFactory vf = conn.getValueFactory();
            IRI newProject = projectSubjectIri(newName, vf);
            IRI newProjectPropertyGraph = projectPropertyGraphCtx(newName, vf);

            conn.begin();
            if (isRename) {
                moveProjectPropertyGraph(conn, oldName, newName);
                conn.remove(newProject, RDFS.LABEL, null, newProjectPropertyGraph);
                conn.add(newProject, RDFS.LABEL, vf.createLiteral(newName), newProjectPropertyGraph);
            }
            String now = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);
            conn.remove(newProject, DCTERMS.MODIFIED, null, newProjectPropertyGraph);
            conn.add(newProject, DCTERMS.MODIFIED, vf.createLiteral(now), newProjectPropertyGraph);
            if (newDescription != null) {
                conn.remove(newProject, DCTERMS.DESCRIPTION, null, newProjectPropertyGraph);
                conn.add(newProject, DCTERMS.DESCRIPTION, vf.createLiteral(newDescription), newProjectPropertyGraph);
            }
            conn.commit();
        } finally {
            if (isRenamedProjectOpen) {
                ProjectContext.set(repo, newName);
            } else {
                repo.shutDown();
            }
        }
        if (isRenamedProjectOpen) events.publishEvent(new ProjectOpenedEvent(newName));
    }

    /**
     * Moves every statement of the old name's project property graph into the new name's graph,
     * the old project subject becoming the new one.
     */
    private void moveProjectPropertyGraph(RepositoryConnection conn, String oldName, String newName) {
        ValueFactory vf = conn.getValueFactory();
        IRI oldProject = projectSubjectIri(oldName, vf);
        IRI newProject = projectSubjectIri(newName, vf);
        IRI oldProjectPropertyGraph = projectPropertyGraphCtx(oldName, vf);
        IRI newProjectPropertyGraph = projectPropertyGraphCtx(newName, vf);
        List<org.eclipse.rdf4j.model.Statement> statements = new ArrayList<>();
        try (var result = conn.getStatements(null, null, null, false, oldProjectPropertyGraph)) {
            result.forEach(statements::add);
        }
        for (var statement : statements) {
            var subject = statement.getSubject().equals(oldProject) ? newProject : statement.getSubject();
            var object = statement.getObject().equals(oldProject) ? newProject : statement.getObject();
            conn.add(subject, statement.getPredicate(), object, newProjectPropertyGraph);
        }
        conn.clear(oldProjectPropertyGraph);
    }

    /**
     * Repairs a project renamed before the rename moved its project property graph. Each such rename
     * left the graph of a former name behind; the one of the name the project was created with holds
     * its IRI prefix (and creation date). When the graph of the current name has no prefix and exactly
     * one former graph has one, its properties are copied (those already set under the current name
     * win), then every former graph is cleared. Without it the project cannot mint entity IRIs.
     */
    private void recoverProjectPropertyGraphLostByRename(String projectName) {
        try (RepositoryConnection conn = ProjectContext.getRepository().getConnection()) {
            ValueFactory vf = conn.getValueFactory();
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName, vf);
            if (conn.hasStatement(projectSubjectIri(projectName, vf), PROP_PREFIX, null, false, projectPropertyGraph)) return;

            String graphPrefix = RdfNamespaces.APP + "/projects#";
            List<String> formerNames = new ArrayList<>();
            try (var contexts = conn.getContextIDs()) {
                for (var context : contexts) {
                    String graph = context.stringValue();
                    if (graph.startsWith(graphPrefix) && graph.endsWith("/metadata")) {
                        String name = graph.substring(graphPrefix.length(), graph.length() - "/metadata".length());
                        if (!name.equals(projectName)) formerNames.add(name);
                    }
                }
            }
            List<String> formerNamesWithPrefix = formerNames.stream()
                    .filter(formerName -> conn.hasStatement(projectSubjectIri(formerName, vf), PROP_PREFIX, null, false,
                            projectPropertyGraphCtx(formerName, vf)))
                    .toList();
            if (formerNamesWithPrefix.size() != 1) return;
            String originalName = formerNamesWithPrefix.get(0);

            conn.begin();
            // statements already written under the new name (dates, description) win
            Set<IRI> predicatesAlreadySet = new HashSet<>();
            try (var current = conn.getStatements(projectSubjectIri(projectName, vf), null, null, false, projectPropertyGraph)) {
                current.forEach(statement -> predicatesAlreadySet.add(statement.getPredicate()));
            }
            List<org.eclipse.rdf4j.model.Statement> formerStatements = new ArrayList<>();
            try (var former = conn.getStatements(null, null, null, false, projectPropertyGraphCtx(originalName, vf))) {
                former.forEach(formerStatements::add);
            }
            IRI formerProject = projectSubjectIri(originalName, vf);
            IRI project = projectSubjectIri(projectName, vf);
            for (var statement : formerStatements) {
                boolean isAboutProject = statement.getSubject().equals(formerProject);
                if (isAboutProject && (predicatesAlreadySet.contains(statement.getPredicate()) || statement.getPredicate().equals(RDFS.LABEL))) continue;
                conn.add(isAboutProject ? project : statement.getSubject(), statement.getPredicate(), statement.getObject(), projectPropertyGraph);
            }
            for (String formerName : formerNames) conn.clear(projectPropertyGraphCtx(formerName, vf));
            conn.commit();
        }
    }

    public ProjectDto readCurrentProject() {
        ProjectDto dto = new ProjectDto();
        dto.isOpen = ProjectContext.isOpen();

        if (!dto.isOpen) {
            return dto; // open=false et tout le reste null
        }

        String name = ProjectContext.getProjectName();
        dto.name = name;

        try (RepositoryConnection conn = ProjectContext.getRepository().getConnection()) {
            ValueFactory vf = conn.getValueFactory();
            IRI project = projectSubjectIri(name,vf);
            IRI projectPropertyGraph = projectPropertyGraphCtx(name,vf);

            // read description
            try (var st = conn.getStatements(project, DCTERMS.DESCRIPTION, null, projectPropertyGraph)) {
                dto.description = st.hasNext() ? st.next().getObject().stringValue() : null;
            }

            try (var st = conn.getStatements(project, DCTERMS.CREATED, null, projectPropertyGraph)) {
                dto.createdAt = st.hasNext() ? st.next().getObject().stringValue() : null;
            }

            try (var st = conn.getStatements(project, DCTERMS.MODIFIED, null, projectPropertyGraph)) {
                dto.modifiedAt = st.hasNext() ? st.next().getObject().stringValue() : null;
            }

            try (var st = conn.getStatements(project, PROP_PREFIX, null, projectPropertyGraph)) {
                dto.iriPrefix = st.hasNext() ? st.next().getObject().stringValue() : null;
            }
        }

        return dto;
    }

    public void closeProject() {
        ProjectContext.close();
    }

    /**
     * Liste simple : retourne juste les noms des projets existants sur le disque
     */
    public List<String> listProjects() {
        File projectsDir = projectsDirectory.getPublicPath().toFile();

        if (!projectsDir.exists() || !projectsDir.isDirectory()) {
            return List.of();
        }

        String[] names = projectsDir.list((dir, name) ->
                new File(dir, name + "/store").isDirectory()
        );

        if (names == null) return List.of();

        List<String> result = new ArrayList<>(Arrays.asList(names));
        Collections.sort(result);
        return result;
    }

    /**
     * Liste détaillée : retourne nom + date de modification + si ouvert actuellement
     */
    public List<ProjectDto> listProjectsWithDetails() {
        File projectsDir = projectsDirectory.getPublicPath().toFile();

        if (!projectsDir.exists() || !projectsDir.isDirectory()) {
            return List.of();
        }

        File[] dirs = projectsDir.listFiles(f ->
                f.isDirectory() && new File(f, "store").isDirectory()
        );

        if (dirs == null) return List.of();

        List<ProjectDto> result = new ArrayList<>();

        for (File dir : dirs) {
            String name = dir.getName();
            ProjectDto info = new ProjectDto();
            info.name = name;
            info.isOpen = name.equals(ProjectContext.getProjectName());

            // ── Si c'est le projet actuellement ouvert, on lit depuis le repo actif
            if (name.equals(ProjectContext.getProjectName())) {
                info.isOpen = true;
                readMetadataFromRepo(ProjectContext.getRepository(), name, info);
            } else {
                // ── Sinon on ouvre le NativeStore temporairement en lecture seule
                File storeDir = new File(dir, "store");
                NativeStore store = new NativeStore(storeDir);
                Repository tempRepo = new SailRepository(store);
                try {
                    tempRepo.init();
                    readMetadataFromRepo(tempRepo, name, info);
                } catch (Exception e) {
                    // Store illisible : on met des valeurs par défaut
                    info.description = null;
                    info.createdAt = null;
                    info.modifiedAt = java.time.Instant.ofEpochMilli(dir.lastModified()).toString();
                    info.iriPrefix = "NOT_FOUND";

                } finally {
                    tempRepo.shutDown();
                }
            }

            result.add(info);
        }

        result.sort(Comparator.comparing(project -> project.name));
        return result;
    }

    // ── Lecture des métadonnées RDF dans un repo (ouvert ou temporaire) ─────────
    private void readMetadataFromRepo(Repository repo, String projectName, ProjectDto info) {
        try (RepositoryConnection conn = repo.getConnection()) {
            ValueFactory vf = conn.getValueFactory();
            IRI project = projectSubjectIri(projectName,vf);
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName,vf);

            info.description = getStringValue(conn, project, DCTERMS.DESCRIPTION, projectPropertyGraph);
            info.createdAt = getStringValue(conn, project, DCTERMS.CREATED, projectPropertyGraph);
            info.modifiedAt = getStringValue(conn, project, DCTERMS.MODIFIED, projectPropertyGraph);
            info.iriPrefix = getStringValue(conn, project, PROP_PREFIX, projectPropertyGraph);

        }
    }

    // ── Utilitaire : lit la valeur d'un triple comme String (null si absent) ────
    private String getStringValue(RepositoryConnection conn, IRI subject, IRI predicate, IRI projectPropertyGraph) {
        try (var result = conn.getStatements(subject, predicate, null, projectPropertyGraph)) {
            if (result.hasNext()) {
                return result.next().getObject().stringValue();
            }
        }
        return null;
    }
}
