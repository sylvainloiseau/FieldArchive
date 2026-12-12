package fr.cnrs.lacito.fieldarchive.core;

import org.eclipse.rdf4j.repository.Repository;

/** The open project: the single project whose store is open (see the glossary, *Open project*). */
public final class ProjectContext {
    private static Repository openProjectRepository;
    private static String openProjectName;

    private ProjectContext() {}

    public static void setOpenProject(Repository repository, String projectName) {
        openProjectRepository = repository;
        openProjectName = projectName;
    }

    public static Repository getOpenProjectRepository() {
        return openProjectRepository;
    }

    public static String getOpenProjectName() {
        return openProjectName;
    }

    public static boolean isProjectOpen() {
        return openProjectRepository != null;
    }

    public static void closeOpenProject() {
        if (openProjectRepository != null) {
            openProjectRepository.shutDown();
        }
        openProjectRepository = null;
        openProjectName = null;
    }
}
