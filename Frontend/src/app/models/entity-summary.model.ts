import { DataSourceKind } from './entity.model';

/** One row of the entity list: what GET /entities answers for each entity (backend EntitySummaryDto). */
export interface EntitySummary {
  iri: string;
  /** The entity's display name: its name, else a fallback (backend RdfEntityService.displayNameOf). */
  displayName: string;
  /** INTERNAL when the entity has statements in the internal data source. */
  dataSourceKind: DataSourceKind;
  isEditable: boolean;
  createdAt: string | null;
  modifiedAt: string | null;
  /** The requested types that this entity has (absent for the untyped entities). */
  matchedTypeIris?: string[];
}
