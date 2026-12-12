package fr.cnrs.lacito.fieldarchive.dtos;

/** Body of {@code POST /projects}. */
public class CreateProjectRequest {
    /** e.g. "archive_2025" */
    public String projectName;
    public String description;
    /** The prefix of the IRIs minted for the project's new entities. */
    public String iriPrefix;
}
