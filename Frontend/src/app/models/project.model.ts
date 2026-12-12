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
  /** The prefix of the IRIs minted for the project's new entities; null when the store is unreadable. */
  iriPrefix: string | null;
  /** True when the project's store could not be read: listed, but it cannot be opened. */
  isUnreadable: boolean;
}

/** Body of POST /projects/open. */
export interface OpenProjectRequest {
  projectName: string;
}

/** Body of POST /projects (create). */
export interface CreateProjectRequest {
  projectName: string;
  description?: string;
  iriPrefix: string;
}

/** Body of PUT /projects/{currentProjectName}. */
export interface UpdateProjectRequest {
  newProjectName: string;
  description: string;
}
