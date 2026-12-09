// src/app/models/project.model.ts

/** A project, as listed (GET /projects) or as the open one (GET /projects/current). */
export interface ProjectDto {
  /** null from GET /projects/current when no project is open. */
  name: string | null;
  description: string | null;
  /** ISO date or datetime. */
  createdAt: string | null;
  /** ISO datetime. */
  modifiedAt: string | null;
  isOpen: boolean;
  /** The prefix of the IRIs minted for the project's new entities. */
  iriPrefix: string;
}

/** Body of POST /projects (create) and POST /projects/open. */
export interface OpenOrCreateProjectRequest {
  projectName: string;
  isStoredOnDisk?: boolean;
  description?: string;
  iriPrefix: string;
}

/** Body of PUT /projects/{currentProjectName}. */
export interface UpdateProjectRequest {
  newProjectName: string;
  description: string;
}
