package fr.cnrs.lacito.fieldarchive.controllers;

import fr.cnrs.lacito.fieldarchive.dtos.ImportResultDto;
import fr.cnrs.lacito.fieldarchive.dtos.OpenOrCreateProjectRequest;
import fr.cnrs.lacito.fieldarchive.dtos.ProjectDto;
import fr.cnrs.lacito.fieldarchive.dtos.UpdateProjectRequest;
import fr.cnrs.lacito.fieldarchive.exception.BadRequestException;
import fr.cnrs.lacito.fieldarchive.exception.NotFoundException;
import fr.cnrs.lacito.fieldarchive.exception.ServerErrorException;
import fr.cnrs.lacito.fieldarchive.exception.ImportException;
import fr.cnrs.lacito.fieldarchive.services.BackupService;
import fr.cnrs.lacito.fieldarchive.services.InternalDataSourceTurtleService;
import fr.cnrs.lacito.fieldarchive.services.ProjectService;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.io.FileNotFoundException;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;

@RestController
@RequestMapping("/projects")
public class ProjectController {

    private final ProjectService projectService;
    private final InternalDataSourceTurtleService internalDataSourceTurtleService;
    private final BackupService backupService;

    public ProjectController(ProjectService projectService, InternalDataSourceTurtleService internalDataSourceTurtleService, BackupService backupService) {
        this.projectService = projectService;
        this.internalDataSourceTurtleService = internalDataSourceTurtleService;
        this.backupService = backupService;
    }

    /** Every project, with its metadata and whether it is the open one. */
    @GetMapping
    public List<ProjectDto> listProjectsWithDetails() {
        return projectService.listProjectsWithDetails();
    }

    /** Creates a project and opens it. */
    @PostMapping
    public ProjectDto createProject(@RequestBody OpenOrCreateProjectRequest request) {
        return projectService.createProject(request.projectName, request.description, request.iriPrefix);
    }

    @PostMapping("/open")
    public ProjectDto openProject(@RequestBody OpenOrCreateProjectRequest request) {
        return projectService.openProject(request.projectName, request.description, request.iriPrefix);
    }

    @PostMapping("/close")
    public ResponseEntity<Void> closeProject() {
        projectService.closeProject();
        return ResponseEntity.noContent().build();
    }

    /** The open project; {@code isOpen} is false (and every other field null) when none is open. */
    @GetMapping("/current")
    public ProjectDto getCurrentProject() {
        return projectService.readCurrentProject();
    }

    /** Renames a project and sets its description. */
    @PutMapping("/{currentProjectName}")
    public ProjectDto updateProject(@PathVariable String currentProjectName,
                                    @RequestBody UpdateProjectRequest request) {
        try {
            projectService.updateProject(currentProjectName, request.newProjectName, request.description);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        } catch (IOException e) {
            throw new ServerErrorException("Internal error while updating project", e);
        }
        return projectService.listProjectsWithDetails().stream()
                .filter(project -> project.name.equals(request.newProjectName))
                .findFirst()
                .orElse(null);
    }

    @DeleteMapping("/{projectName}")
    public ResponseEntity<Void> deleteProject(@PathVariable String projectName) {
        try {
            projectService.deleteProject(projectName);
        } catch (IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        } catch (FileNotFoundException e) {
            throw new NotFoundException(e.getMessage());
        } catch (IOException e) {
            throw new ServerErrorException("Error deleting project", e);
        }
        return ResponseEntity.noContent().build();
    }

    /** Imports an RDF (Turtle) file into the internal data source of the open project. */
    @PostMapping(value = "/current/internal-source/import", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ImportResultDto importRdfFileIntoInternalSource(@RequestParam("file") MultipartFile rdfFile) {
        try (InputStream rdfStream = rdfFile.getInputStream()) {
            String baseIri = projectService.readCurrentProject().iriPrefix;
            return internalDataSourceTurtleService.importTurtleIntoInternalDataSource(rdfStream, baseIri);
        } catch (ImportException e) {
            throw new BadRequestException(e.getMessage());
        } catch (IOException e) {
            throw new ServerErrorException("Error while reading file.", e);
        }
    }

    /** Writes the internal data source of the open project as Turtle. */
    @GetMapping(value = "/current/internal-source/export", produces = "text/turtle")
    public void exportInternalSourceAsTurtle(HttpServletResponse response) throws IOException {
        response.setContentType("text/turtle");
        response.setHeader("Content-Disposition", "attachment; filename=\"internal-data.ttl\"");
        internalDataSourceTurtleService.writeInternalDataSourceAsTurtle(response.getOutputStream());
    }

    /** Writes a backup zip of the open project. */
    @GetMapping(value = "/current/backup", produces = "application/zip")
    public void exportProjectBackupZip(HttpServletResponse response) throws IOException {
        response.setContentType("application/zip");
        response.setHeader("Content-Disposition", "attachment; filename=\"project-backup.zip\"");
        backupService.writeBackupZip(response.getOutputStream());
    }

    /** Restores a backup zip as a project, which becomes the open one. */
    @PostMapping(value = "/backups", consumes = MediaType.MULTIPART_FORM_DATA_VALUE)
    public ProjectDto importProjectBackupZip(@RequestParam("file") MultipartFile backupZipFile) {
        try (InputStream backupStream = backupZipFile.getInputStream()) {
            backupService.restoreBackupZip(backupStream);
            return projectService.readCurrentProject();
        } catch (ImportException | IllegalArgumentException e) {
            throw new BadRequestException(e.getMessage());
        } catch (IOException e) {
            throw new ServerErrorException("Error while reading file.", e);
        }
    }
}
