package fr.cnrs.lacito.fieldarchive.services;

import fr.cnrs.lacito.fieldarchive.core.ProjectContext;
import fr.cnrs.lacito.fieldarchive.core.RdfContexts;
import fr.cnrs.lacito.fieldarchive.core.RdfNamespaces;
import fr.cnrs.lacito.fieldarchive.dtos.CreateInternalDataSourceRequest;
import fr.cnrs.lacito.fieldarchive.dtos.ProjectDto;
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

    public ProjectDto createProject(String name, String description, String prefix) {

        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Project's name should not be empty !");
        }

        // 1) Fermer un projet déjà ouvert
        ProjectContext.close();

        // 2) Créer / ouvrir le store
        Repository repo = createRepository(name);
        repo.init();
        ProjectContext.set(repo, name);

        try {
            // 3) Écrire (ou mettre à jour) les métadonnées RDF du projet
            upsertProjectMetadata(name, description, prefix);

            // 4) Charger automatiquement RiC-O dans le projet
            builtinOntologyService.ensureRicoLoaded();

            CreateInternalDataSourceRequest dataSourceCreationRequest = new CreateInternalDataSourceRequest(name+"_internal",name+" internal DataSource ","");
            this.dsService.createInternalDataSource(dataSourceCreationRequest);
            events.publishEvent(new ProjectOpenedEvent(name));

            // 5) Retour DTO
            return readCurrentProject();
        }

        catch (RuntimeException e) {
            ProjectContext.close();
            throw e;
        }

    }

    /**
     * Ouvre (ou crée) le repository RDF4J du projet et écrit les métadonnées du projet en RDF.
     */
    public ProjectDto openProject(String name, String description, String prefix) {
        if (name == null || name.isBlank()) {
            throw new IllegalArgumentException("Project's name should not be empty !");
        }

        // 1) Fermer un projet déjà ouvert
        ProjectContext.close();

        // 2) Créer / ouvrir le store
        Repository repo = createRepository(name);
        repo.init();
        ProjectContext.set(repo, name);

        try {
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

    public void updateProject(String oldName, String newName, String newDescription) throws IOException {
        if (oldName == null || oldName.isBlank() ||
                newName == null || newName.isBlank()) {
            throw new IllegalArgumentException("Project names must not be empty");
        }

        boolean rename = !oldName.equals(newName);

        // ─────────────────────────────────────────────
        // 1) Rename folder on disk
        // ─────────────────────────────────────────────
        Path oldPath = projectsDirectory.getPublicPath().resolve(oldName);
        Path newPath = projectsDirectory.getPublicPath().resolve(newName);

        if (!Files.exists(oldPath)) {
            throw new FileNotFoundException("Old project not found");
        }

        if (rename && Files.exists(newPath)) {
            throw new IllegalArgumentException("Target project already exists");
        }

        if(rename) {
            Files.move(oldPath, newPath);
        }
        // ─────────────────────────────────────────────
        // 2) Re-open repository from new location
        // ─────────────────────────────────────────────
        ProjectContext.close();

        String activeName = rename ? newName : oldName;
        Repository repo = createRepository(activeName);
        repo.init();
        ProjectContext.set(repo, newName);

        try (RepositoryConnection conn = repo.getConnection()) {
            ValueFactory vf = conn.getValueFactory();

            IRI oldProject = projectSubjectIri(oldName,vf);
            IRI newProject = projectSubjectIri(newName,vf);
            IRI projectPropertyGraph = projectPropertyGraphCtx(newName,vf);

            conn.begin();

            // ─────────────────────────────────────────────
            // 3) Copy ALL triples from old → new
            // ─────────────────────────────────────────────
            if (rename) {
                try (var st = conn.getStatements(oldProject, null, null, projectPropertyGraph)) {
                    while (st.hasNext()) {
                        var stmt = st.next();
                        conn.add(newProject, stmt.getPredicate(), stmt.getObject(), projectPropertyGraph);
                    }
                }

                // ─────────────────────────────────────────────
                // 4) Delete old triples
                // ─────────────────────────────────────────────
                conn.remove(oldProject, null, null, projectPropertyGraph);


                // ─────────────────────────────────────────────
                // 5) Update label + modified
                // ─────────────────────────────────────────────
                conn.remove(newProject, RDFS.LABEL, null, projectPropertyGraph);
                conn.add(newProject, RDFS.LABEL, vf.createLiteral(newName), projectPropertyGraph);
            }
            String now = OffsetDateTime.now().format(DateTimeFormatter.ISO_OFFSET_DATE_TIME);

            conn.remove(newProject, DCTERMS.MODIFIED, null, projectPropertyGraph);
            conn.add(newProject, DCTERMS.MODIFIED, vf.createLiteral(now), projectPropertyGraph);

            if (newDescription != null) {
                conn.remove(newProject, DCTERMS.DESCRIPTION, null, projectPropertyGraph);
                conn.add(newProject, DCTERMS.DESCRIPTION, vf.createLiteral(newDescription), projectPropertyGraph);
            }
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
