package fr.cnrs.lacito.fieldarchive.dtos;

/** Body of {@code POST /projects} and {@code POST /projects/open}. */
public class OpenOrCreateProjectRequest {
    /** e.g. "archive_2025" */
    public String projectName;
    /** false for an in-memory project (never used by the UI). */
    public boolean isStoredOnDisk = true;
    public String description;
    /** The prefix of the IRIs minted for the project's new entities. */
    public String iriPrefix;
}
