// The application preferences (GET / PUT /preferences, backend ApplicationPreferencesDto): settings of the
// application, not of a project.

export interface ApplicationPreferences {
  /** The most entities a drop-down of the entity editor lists; beyond it the term picker is used instead. */
  maximumDropDownSize: number;
}

/** Body of PUT /preferences: a field left out keeps its current value. */
export interface UpdateApplicationPreferencesRequest {
  maximumDropDownSize?: number;
}
