package fr.cnrs.lacito.fieldarchive.dtos;

/** A project, as listed ({@code GET /projects}) or as the open one ({@code GET /projects/current}). */
public class ProjectDto {
    /** null when no project is open ({@code GET /projects/current}). */
    public String name;
    public String description;
    /** ISO date or datetime. */
    public String createdAt;
    /** ISO datetime. */
    public String modifiedAt;
    public boolean isOpen;
    /** The prefix of the IRIs minted for the project's new entities; null when the store is unreadable. */
    public String iriPrefix;
    /** True when the project's store could not be read (the project is listed, but cannot be opened). */
    public boolean isUnreadable;
}
