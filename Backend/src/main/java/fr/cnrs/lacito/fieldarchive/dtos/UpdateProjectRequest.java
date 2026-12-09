package fr.cnrs.lacito.fieldarchive.dtos;

/** Body of {@code PUT /projects/{currentProjectName}}: renames the project and sets its description. */
public class UpdateProjectRequest {
    public String newProjectName;
    public String description;
}
