package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/**
 * Body of {@code PUT /entities/by-iri}: the complete list of the entity's internal properties
 * and types, which replace its statements in the internal data source.
 */
public class ReplaceInternalPartOfEntityRequest {
    public List<EntityPropertyDto> properties = new ArrayList<>();
    public List<String> typeIris = new ArrayList<>();
}
