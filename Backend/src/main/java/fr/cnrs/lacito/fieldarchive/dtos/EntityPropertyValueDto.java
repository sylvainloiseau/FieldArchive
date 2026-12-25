package fr.cnrs.lacito.fieldarchive.dtos;

/** One value of an entity property. */
public class EntityPropertyValueDto {
    /** LITERAL, IRI or OTHER (a blank node), set on every value read; in a request, null takes its property's kind. */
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
    /** The short name of the data source stating the value, e.g. "myproject_internal", "lameta"; null if unresolved. */
    public String dataSourceShortName;
}
