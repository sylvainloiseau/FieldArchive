package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/** One row of the entity list: what {@code GET /entities} answers for each entity. */
public class EntitySummaryDto {
    public String iri;
    /** The entity's display name (RdfEntityService.displayNameOf). */
    public String displayName;
    /** INTERNAL when the entity has statements in the internal data source, else EXTERNAL. */
    public DataSourceKind dataSourceKind;
    public boolean isEditable;
    public String createdAt;
    public String modifiedAt;
    /** The requested types that this entity has. */
    public List<String> matchedTypeIris;
}
