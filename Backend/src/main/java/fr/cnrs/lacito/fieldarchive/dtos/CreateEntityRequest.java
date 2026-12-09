package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** Body of {@code POST /entities}: the new entity is always created in the internal data source. */
public class CreateEntityRequest {
    public List<EntityTypeDto> types = new ArrayList<>();
    public List<EntityPropertyDto> properties = new ArrayList<>();
}
