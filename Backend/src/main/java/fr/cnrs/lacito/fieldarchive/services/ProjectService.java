package fr.cnrs.lacito.fieldarchive.services;

import org.eclipse.rdf4j.model.Literal;
import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.NamedGraphs;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateInternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.ProjectDto;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.ConflictException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.utils.ApplicationConfigurationDirectory;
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
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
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
import java.util.*;

@Service
public class ProjectService {

    private static final Logger LOGGER = LoggerFactory.getLogger(ProjectService.class);

    private final DataSourceService dataSourceService;
    private final ApplicationConfigurationDirectory applicationConfigurationDirectory;

    private static final IRI TYPE_PROJECT = org.eclipse.rdf4j.model.impl.SimpleValueFactory.getInstance()
            .createIRI(RdfNamespaces.APP_NAMESPACE, "Project");

    /** {@code app:prefix}: the IRI prefix of the project's new entities. */
    private static IRI pPrefix() {
        return org.eclipse.rdf4j.model.impl.SimpleValueFactory.getInstance().createIRI(RdfNamespaces.APP_NAMESPACE, "prefix");
    }

    private final ApplicationEventPublisher applicationEventPublisher;

    public ProjectService(RicoOntologyGraphService ricoOntologyGraphService,
                          @Lazy DataSourceService dataSourceService,
                          ApplicationConfigurationDirectory applicationConfigurationDirectory,
                          ApplicationEventPublisher applicationEventPublisher
    ) {
        this.ricoOntologyGraphService = ricoOntologyGraphService;
        this.dataSourceService = dataSourceService;
        this.applicationConfigurationDirectory = applicationConfigurationDirectory;
        this.applicationEventPublisher = applicationEventPublisher;
    }

    /** The project as an RDF subject ({@code app:/projects#<name>}), described in its project property graph. */
    public static IRI projectIri(String projectName, ValueFactory valueFactory) {
        return valueFactory.createIRI(RdfNamespaces.APP_NAMESPACE + "/projects#" + projectName);
    }

    /**
     * The project property graph ({@code app:/projects#<name>/metadata}): the project's name,
     * description, dates and IRI prefix. Not the metadata graph ({@code NamedGraphs.METADATA_GRAPH_IRI}),
     * which describes the data sources.
     */
    public static IRI projectPropertyGraphCtx(String projectName, ValueFactory valueFactory) {
        return valueFactory.createIRI(RdfNamespaces.APP_NAMESPACE + "/projects#" + projectName + "/metadata");
    }

    private final RicoOntologyGraphService ricoOntologyGraphService;

    public void createAndOpenEmptyProjectStore(String projectName) {
        if (projectName == null || projectName.isBlank()) {
            throw new IllegalArgumentException("Project's name should not be empty !");
        }

        Path projectDirectory = applicationConfigurationDirectory.projectDirectoryOf(projectName);
        if (Files.exists(projectDirectory)) {
            throw new IllegalArgumentException("A project with name \"" + projectName + "\" already exists.");
        }

        ProjectContext.closeOpenProject();

        Repository repository = createProjectStoreRepository(projectName);
        repository.init();
        ProjectContext.setOpenProject(repository, projectName);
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
        if (projectName == null || !Files.isDirectory(applicationConfigurationDirectory.projectStoreDirectoryOf(projectName))) return;
        Repository repository = createProjectStoreRepository(projectName);
        repository.init();
        ProjectContext.setOpenProject(repository, projectName);
    }

    /**
     * Creates a project and opens it. Everything is validated before the open project is closed;
     * if the creation fails anyway, its directory is removed and the previously open project reopened.
     */
    public ProjectDto createProject(String projectName, String description, String iriPrefix) {
        validateProjectName(projectName);
        validateIriPrefix(iriPrefix);
        Path projectDirectory = applicationConfigurationDirectory.projectDirectoryOf(projectName);
        if (Files.exists(projectDirectory)) {
            throw new ConflictException("A project named \"" + projectName + "\" already exists.");
        }

        String previouslyOpenProjectName = ProjectContext.getOpenProjectName();
        ProjectContext.closeOpenProject();

        try {
            Repository repository = createProjectStoreRepository(projectName);
            repository.init();
            ProjectContext.setOpenProject(repository, projectName);

            writeNewProjectProperties(projectName, description, iriPrefix);
            ricoOntologyGraphService.ensureRicoLoaded();

            // Named after the project at creation; later found by its kind, never by this name.
            CreateInternalDataSourceRequest internalDataSourceCreationRequest = new CreateInternalDataSourceRequest(projectName+"_internal",projectName+" internal DataSource ","");
            this.dataSourceService.createInternalDataSource(internalDataSourceCreationRequest);
            applicationEventPublisher.publishEvent(new ProjectOpenedEvent(projectName));

            return getOpenProject();
        } catch (RuntimeException e) {
            ProjectContext.closeOpenProject();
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

    /** Opens an existing project (closing the open one); its properties are not changed. */
    public ProjectDto openProject(String projectName) {
        if (projectName == null || projectName.isBlank()) {
            throw new BadRequestException("The project name must not be empty.");
        }
        if (!Files.isDirectory(applicationConfigurationDirectory.projectStoreDirectoryOf(projectName))) {
            throw new NotFoundException("No project named \"" + projectName + "\".");
        }

        // 1) Close the open project, if any
        ProjectContext.closeOpenProject();

        // 2) Open the store
        Repository repository = createProjectStoreRepository(projectName);
        repository.init();
        ProjectContext.setOpenProject(repository, projectName);

        try {
            recoverProjectPropertyGraphLostByRename(projectName);
            // 3) The label, in case the directory was renamed
            refreshProjectLabel(projectName);

            // 4) Load RiC-O into the project
            ricoOntologyGraphService.ensureRicoLoaded();
            applicationEventPublisher.publishEvent(new ProjectOpenedEvent(projectName));

            // 5) Retour DTO
            return getOpenProject();
        } catch (RuntimeException e) {
            ProjectContext.closeOpenProject();
            throw e;
        }
    }

    /**
     * The triple indexes of a project store: RDF4J's default (spoc, posc) plus ospc, for the statements whose object
     * is given (the incoming statements of an entity, the deletion of an entity), which would otherwise scan the store.
     * A store opened with other indexes is re-indexed once, at its opening; a store opened without indexes (the read
     * of a closed project's properties) keeps those it has.
     */
    static final String PROJECT_STORE_TRIPLE_INDEXES = "spoc,posc,ospc";

    /** The project's NativeStore, in projects/<projectName>/store (a project is a directory with a store/). */
    private Repository createProjectStoreRepository(String projectName) {
        File storeDirectory = applicationConfigurationDirectory.projectStoreDirectoryOf(projectName).toFile();
        storeDirectory.mkdirs();
        logIfProjectStoreIsReindexed(projectName, storeDirectory);
        return new SailRepository(new NativeStore(storeDirectory, PROJECT_STORE_TRIPLE_INDEXES));
    }

    /** An existing store whose indexes are not PROJECT_STORE_TRIPLE_INDEXES is re-indexed at its opening, which may take a while. */
    private static void logIfProjectStoreIsReindexed(String projectName, File storeDirectory) {
        File triplePropertiesFile = new File(storeDirectory, "triples.prop");
        if (!triplePropertiesFile.isFile()) return;
        Properties tripleProperties = new Properties();
        try (var reader = Files.newBufferedReader(triplePropertiesFile.toPath())) {
            tripleProperties.load(reader);
        } catch (IOException e) {
            return;
        }
        String storedTripleIndexes = tripleProperties.getProperty("triple-indexes");
        if (storedTripleIndexes != null && !storedTripleIndexes.replace(" ", "").equals(PROJECT_STORE_TRIPLE_INDEXES)) {
            LOGGER.info("Building the triple indexes {} of project {} (was {}); this happens once.", PROJECT_STORE_TRIPLE_INDEXES, projectName, storedTripleIndexes);
        }
    }

    public void deleteProject(String projectName) throws IOException {
        if (projectName == null || projectName.isBlank()) {
            throw new IllegalArgumentException("Project name must not be empty");
        }
        if (projectName.equals(ProjectContext.getOpenProjectName())) {
            ProjectContext.closeOpenProject();
        }

        Path projectDirectory = applicationConfigurationDirectory.projectDirectoryOf(projectName);

        if (!Files.exists(projectDirectory)) {
            throw new FileNotFoundException("Project not found");
        }

        if (!Files.isDirectory(projectDirectory)) {
            throw new IllegalArgumentException("Path is not a directory");
        }

        try (var paths = Files.walk(projectDirectory)) {
            paths.sorted(Comparator.reverseOrder())
                    .forEach(path -> {
                        try {
                            Files.delete(path);
                        } catch (IOException e) {
                            throw new UncheckedIOException(e);
                        }
                    });
        } catch (UncheckedIOException e) {
            throw e.getCause(); // rethrow original IOException
        }
    }

    /** The project property graph of a new project: type, label, dates, description and IRI prefix. */
    private void writeNewProjectProperties(String projectName, String description, String iriPrefix) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueFactory valueFactory = connection.getValueFactory();
            IRI projectIri = projectIri(projectName, valueFactory);
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName, valueFactory);
            Literal now = InternalDataBookkeeping.nowLiteral();

            connection.begin();
            connection.add(projectIri, RDF.TYPE, TYPE_PROJECT, projectPropertyGraph);
            connection.add(projectIri, RDFS.LABEL, valueFactory.createLiteral(projectName), projectPropertyGraph);
            connection.add(projectIri, DCTERMS.CREATED, now, projectPropertyGraph);
            connection.add(projectIri, DCTERMS.MODIFIED, now, projectPropertyGraph);
            if (description != null) {
                connection.add(projectIri, DCTERMS.DESCRIPTION, valueFactory.createLiteral(description), projectPropertyGraph);
            }
            if (iriPrefix != null) {
                connection.add(projectIri, pPrefix(), valueFactory.createLiteral(iriPrefix), projectPropertyGraph);
            }
            connection.commit();
        }
    }

    /**
     * At open: the type and the label (the name, in case the directory was renamed by hand). Nothing
     * else: opening a project is not a change, so its {@code dcterms:modified} stays.
     */
    private void refreshProjectLabel(String projectName) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueFactory valueFactory = connection.getValueFactory();
            IRI projectIri = projectIri(projectName, valueFactory);
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName, valueFactory);
            Literal label = valueFactory.createLiteral(projectName);
            if (connection.hasStatement(projectIri, RDF.TYPE, TYPE_PROJECT, false, projectPropertyGraph)
                    && connection.hasStatement(projectIri, RDFS.LABEL, label, false, projectPropertyGraph)) return;

            connection.begin();
            connection.add(projectIri, RDF.TYPE, TYPE_PROJECT, projectPropertyGraph);
            connection.remove(projectIri, RDFS.LABEL, null, projectPropertyGraph);
            connection.add(projectIri, RDFS.LABEL, label, projectPropertyGraph);
            connection.commit();
        }
    }

    /**
     * Renames a project and/or sets its description. Only the project itself changes: its directory
     * and its project property graph (moved to the graph and subject of the new name). Entity IRIs,
     * the internal data source (found by its kind) and the data matching files are untouched.
     * The project that was open stays open (under its new name if it is the renamed one).
     * Answers the project as written.
     */
    public ProjectDto updateProject(String currentProjectName, String newProjectName, String newDescription) throws IOException {
        if (currentProjectName == null || currentProjectName.isBlank()) {
            throw new BadRequestException("The project name must not be empty.");
        }
        validateProjectName(newProjectName);
        boolean isRename = !currentProjectName.equals(newProjectName);

        Path currentProjectDirectory = applicationConfigurationDirectory.projectDirectoryOf(currentProjectName);
        Path newProjectDirectory = applicationConfigurationDirectory.projectDirectoryOf(newProjectName);
        if (!Files.isDirectory(currentProjectDirectory)) {
            throw new NotFoundException("No project named \"" + currentProjectName + "\".");
        }
        if (isRename && Files.exists(newProjectDirectory)) {
            throw new ConflictException("A project named \"" + newProjectName + "\" already exists.");
        }

        boolean isRenamedProjectOpen = currentProjectName.equals(ProjectContext.getOpenProjectName());
        if (isRenamedProjectOpen) ProjectContext.closeOpenProject(); // a NativeStore is moved closed

        if (isRename) Files.move(currentProjectDirectory, newProjectDirectory);

        Repository repository = createProjectStoreRepository(newProjectName);
        repository.init();
        ProjectDto updatedProject = new ProjectDto();
        updatedProject.name = newProjectName;
        updatedProject.isOpen = isRenamedProjectOpen;
        try (RepositoryConnection connection = repository.getConnection()) {
            ValueFactory valueFactory = connection.getValueFactory();
            IRI newProjectIri = projectIri(newProjectName, valueFactory);
            IRI newProjectPropertyGraph = projectPropertyGraphCtx(newProjectName, valueFactory);

            connection.begin();
            if (isRename) {
                moveProjectPropertyGraph(connection, currentProjectName, newProjectName);
                connection.remove(newProjectIri, RDFS.LABEL, null, newProjectPropertyGraph);
                connection.add(newProjectIri, RDFS.LABEL, valueFactory.createLiteral(newProjectName), newProjectPropertyGraph);
            }
            connection.remove(newProjectIri, DCTERMS.MODIFIED, null, newProjectPropertyGraph);
            connection.add(newProjectIri, DCTERMS.MODIFIED, InternalDataBookkeeping.nowLiteral(), newProjectPropertyGraph);
            if (newDescription != null) {
                connection.remove(newProjectIri, DCTERMS.DESCRIPTION, null, newProjectPropertyGraph);
                connection.add(newProjectIri, DCTERMS.DESCRIPTION, valueFactory.createLiteral(newDescription), newProjectPropertyGraph);
            }
            connection.commit();
            readProjectProperties(repository, newProjectName, updatedProject);
        } finally {
            if (isRenamedProjectOpen) {
                ProjectContext.setOpenProject(repository, newProjectName);
            } else {
                repository.shutDown();
            }
        }
        if (isRenamedProjectOpen) applicationEventPublisher.publishEvent(new ProjectOpenedEvent(newProjectName));
        return updatedProject;
    }

    /**
     * Moves every statement of the old name's project property graph into the new name's graph,
     * the old project subject becoming the new one.
     */
    private void moveProjectPropertyGraph(RepositoryConnection connection, String currentProjectName, String newProjectName) {
        ValueFactory valueFactory = connection.getValueFactory();
        IRI currentProjectIri = projectIri(currentProjectName, valueFactory);
        IRI newProjectIri = projectIri(newProjectName, valueFactory);
        IRI currentProjectPropertyGraph = projectPropertyGraphCtx(currentProjectName, valueFactory);
        IRI newProjectPropertyGraph = projectPropertyGraphCtx(newProjectName, valueFactory);
        List<org.eclipse.rdf4j.model.Statement> statements = new ArrayList<>();
        try (var statementsOfGraph = connection.getStatements(null, null, null, false, currentProjectPropertyGraph)) {
            statementsOfGraph.forEach(statements::add);
        }
        for (var statement : statements) {
            var newSubject = statement.getSubject().equals(currentProjectIri) ? newProjectIri : statement.getSubject();
            var newObject = statement.getObject().equals(currentProjectIri) ? newProjectIri : statement.getObject();
            connection.add(newSubject, statement.getPredicate(), newObject, newProjectPropertyGraph);
        }
        connection.clear(currentProjectPropertyGraph);
    }

    /**
     * Repairs a project renamed before the rename moved its project property graph. Each such rename
     * left the graph of a former name behind; the one of the name the project was created with holds
     * its IRI prefix (and creation date). When the graph of the current name has no prefix and exactly
     * one former graph has one, its properties are copied (those already set under the current name
     * win), then every former graph is cleared. Without it the project cannot mint entity IRIs.
     */
    private void recoverProjectPropertyGraphLostByRename(String projectName) {
        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueFactory valueFactory = connection.getValueFactory();
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName, valueFactory);
            if (connection.hasStatement(projectIri(projectName, valueFactory), pPrefix(), null, false, projectPropertyGraph)) return;

            String projectPropertyGraphIriStart = RdfNamespaces.APP_NAMESPACE + "/projects#";
            List<String> formerNames = new ArrayList<>();
            try (var graphIris = connection.getContextIDs()) {
                for (var graphIri : graphIris) {
                    String graphIriText = graphIri.stringValue();
                    if (graphIriText.startsWith(projectPropertyGraphIriStart) && graphIriText.endsWith("/metadata")) {
                        String graphProjectName = graphIriText.substring(projectPropertyGraphIriStart.length(), graphIriText.length() - "/metadata".length());
                        if (!graphProjectName.equals(projectName)) formerNames.add(graphProjectName);
                    }
                }
            }
            List<String> formerNamesWithPrefix = formerNames.stream()
                    .filter(formerName -> connection.hasStatement(projectIri(formerName, valueFactory), pPrefix(), null, false,
                            projectPropertyGraphCtx(formerName, valueFactory)))
                    .toList();
            if (formerNamesWithPrefix.size() != 1) return;
            String originalName = formerNamesWithPrefix.get(0);

            connection.begin();
            // statements already written under the new name (dates, description) win
            Set<IRI> predicatesAlreadySet = new HashSet<>();
            try (var currentStatements = connection.getStatements(projectIri(projectName, valueFactory), null, null, false, projectPropertyGraph)) {
                currentStatements.forEach(statement -> predicatesAlreadySet.add(statement.getPredicate()));
            }
            List<org.eclipse.rdf4j.model.Statement> formerStatements = new ArrayList<>();
            try (var formerStatementsResult = connection.getStatements(null, null, null, false, projectPropertyGraphCtx(originalName, valueFactory))) {
                formerStatementsResult.forEach(formerStatements::add);
            }
            IRI formerProjectIri = projectIri(originalName, valueFactory);
            IRI projectIri = projectIri(projectName, valueFactory);
            for (var statement : formerStatements) {
                boolean isAboutProject = statement.getSubject().equals(formerProjectIri);
                if (isAboutProject && (predicatesAlreadySet.contains(statement.getPredicate()) || statement.getPredicate().equals(RDFS.LABEL))) continue;
                connection.add(isAboutProject ? projectIri : statement.getSubject(), statement.getPredicate(), statement.getObject(), projectPropertyGraph);
            }
            for (String formerName : formerNames) connection.clear(projectPropertyGraphCtx(formerName, valueFactory));
            connection.commit();
        }
    }

    public ProjectDto getOpenProject() {
        ProjectDto openProject = new ProjectDto();
        openProject.isOpen = ProjectContext.isProjectOpen();

        if (!openProject.isOpen) {
            return openProject; // isOpen false, every other field null
        }

        String projectName = ProjectContext.getOpenProjectName();
        openProject.name = projectName;

        try (RepositoryConnection connection = ProjectContext.getOpenProjectRepository().getConnection()) {
            ValueFactory valueFactory = connection.getValueFactory();
            IRI projectIri = projectIri(projectName,valueFactory);
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName,valueFactory);

            // read description
            try (var statements = connection.getStatements(projectIri, DCTERMS.DESCRIPTION, null, projectPropertyGraph)) {
                openProject.description = statements.hasNext() ? statements.next().getObject().stringValue() : null;
            }

            try (var statements = connection.getStatements(projectIri, DCTERMS.CREATED, null, projectPropertyGraph)) {
                openProject.createdAt = statements.hasNext() ? statements.next().getObject().stringValue() : null;
            }

            try (var statements = connection.getStatements(projectIri, DCTERMS.MODIFIED, null, projectPropertyGraph)) {
                openProject.modifiedAt = statements.hasNext() ? statements.next().getObject().stringValue() : null;
            }

            try (var statements = connection.getStatements(projectIri, pPrefix(), null, projectPropertyGraph)) {
                openProject.iriPrefix = statements.hasNext() ? statements.next().getObject().stringValue() : null;
            }
        }

        return openProject;
    }

    public void closeProject() {
        ProjectContext.closeOpenProject();
    }

    /**
     * Every project: name, dates, description, prefix, and whether it is the open one.
     */
    public List<ProjectDto> listProjects() {
        File projectsDirectory = applicationConfigurationDirectory.projectsDirectory().toFile();

        if (!projectsDirectory.exists() || !projectsDirectory.isDirectory()) {
            return List.of();
        }

        File[] projectDirectories = projectsDirectory.listFiles(file ->
                file.isDirectory() && new File(file, "store").isDirectory()
        );

        if (projectDirectories == null) return List.of();

        List<ProjectDto> result = new ArrayList<>();

        for (File projectDirectory : projectDirectories) {
            String projectName = projectDirectory.getName();
            ProjectDto project = new ProjectDto();
            project.name = projectName;
            project.isOpen = projectName.equals(ProjectContext.getOpenProjectName());

            // ── The open project: read from its open repository
            if (projectName.equals(ProjectContext.getOpenProjectName())) {
                project.isOpen = true;
                readProjectProperties(ProjectContext.getOpenProjectRepository(), projectName, project);
            } else {
                // ── Otherwise, open its NativeStore for the time of the read
                File storeDirectory = new File(projectDirectory, "store");
                NativeStore nativeStore = new NativeStore(storeDirectory);
                Repository closedProjectRepository = new SailRepository(nativeStore);
                try {
                    closedProjectRepository.init();
                    readProjectProperties(closedProjectRepository, projectName, project);
                } catch (Exception e) {
                    // Unreadable store: listed with the directory's date, and marked
                    project.description = null;
                    project.createdAt = null;
                    project.modifiedAt = java.time.Instant.ofEpochMilli(projectDirectory.lastModified()).toString();
                    project.iriPrefix = null;
                    project.isUnreadable = true;

                } finally {
                    closedProjectRepository.shutDown();
                }
            }

            result.add(project);
        }

        result.sort(Comparator.comparing(project -> project.name));
        return result;
    }

    // ── Reads the project properties from a repository (open or temporary) ─────────
    private void readProjectProperties(Repository repository, String projectName, ProjectDto project) {
        try (RepositoryConnection connection = repository.getConnection()) {
            ValueFactory valueFactory = connection.getValueFactory();
            IRI projectIri = projectIri(projectName,valueFactory);
            IRI projectPropertyGraph = projectPropertyGraphCtx(projectName,valueFactory);

            project.description = readFirstObjectAsString(connection, projectIri, DCTERMS.DESCRIPTION, projectPropertyGraph);
            project.createdAt = readFirstObjectAsString(connection, projectIri, DCTERMS.CREATED, projectPropertyGraph);
            project.modifiedAt = readFirstObjectAsString(connection, projectIri, DCTERMS.MODIFIED, projectPropertyGraph);
            project.iriPrefix = readFirstObjectAsString(connection, projectIri, pPrefix(), projectPropertyGraph);

        }
    }

    // ── The object of the first matching statement as a string (null when none) ────
    private String readFirstObjectAsString(RepositoryConnection connection, IRI subject, IRI predicate, IRI projectPropertyGraph) {
        try (var result = connection.getStatements(subject, predicate, null, projectPropertyGraph)) {
            if (result.hasNext()) {
                return result.next().getObject().stringValue();
            }
        }
        return null;
    }
}
