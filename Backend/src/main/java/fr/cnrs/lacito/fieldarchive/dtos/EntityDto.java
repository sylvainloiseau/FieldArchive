package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** One entity, its statements read in every data source and merged. */
public class EntityDto {
    public String iri;
    public List<EntityTypeDto> types = new ArrayList<>();
    /** "internal" | "external" */
    public String dataSourceKind;
    /** true when the entity has statements in the internal data source. */
    public boolean isEditable;
    public List<EntityPropertyDto> properties = new ArrayList<>();
    /** Same entity in other data sources, from the data matching (read-only). */
    public List<SameAsDto> sameAs = new ArrayList<>();
}
