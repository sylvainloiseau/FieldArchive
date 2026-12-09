package fr.cnrs.lacito.fieldarchive.dtos;

/** One rdf:type of an entity, with the data source that states it. */
public class EntityTypeDto {
    public String iri;
    /** "internal" | "external" */
    public String dataSourceKind;
    /** The short name of the data source stating the type, e.g. "internal". */
    public String dataSourceShortName;
}
