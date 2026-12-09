package fr.cnrs.lacito.fieldarchive.dtos;

/** One value of an entity property. */
public class EntityPropertyValueDto {
    public ValueKind valueKind;
    /** The literal, or the IRI of the linked entity. */
    public String value;
    /** valueKind IRI only: the name of the linked entity ("" when it has none). */
    public String linkedEntityName;
    /** Literals only, optional, e.g. "xsd:string" (may be a CURIE). */
    public String datatype;
    /** Literals only, optional, e.g. "fr". */
    public String languageTag;
    public DataSourceKind dataSourceKind;
    /** e.g. "internal", "test"; null if unresolved. */
    public String dataSourceShortName;
}
