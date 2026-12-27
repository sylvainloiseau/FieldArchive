package fr.cnrs.lacito.fieldarchive.dtos;

import com.fasterxml.jackson.annotation.JsonProperty;

import java.util.List;

/** The definition of a property in an ontology, for one of its domains (one per (property, domain) pair). */
public class OntologyPropertyDto {
    private String iri;
    private String localName;
    private String label;

    private PropertyKind kind;

    /** The domain class this definition applies to. */
    private String domainIri;
    private String domainLocalName;

    /** Object properties: the range types (several with owl:unionOf). */
    private List<RangeTypeDto> rangeTypes;

    /** Data properties. */
    private DatatypeCategory datatypeCategory;
    /** e.g. xsd:string */
    private String datatypeIri;
    /** "*" for rdf:langString. */
    private String language;

    private CardinalityDto cardinality;
    /** Declared {@code owl:SymmetricProperty}: {@code A P B} means {@code B P A}. A property of the property, the same for every domain. */
    private boolean isSymmetric;
    /** The {@code owl:inverseOf} of the property in its ontology file, either way; null when none. The same for every domain. */
    private String inversePropertyIri;
    /** The label of the inverse when it has no definition of its own ({@code borrowedProperties} of configuration.json); null when none. */
    private String inverseLabel;
    /** A borrowed property that the entity editor shows without letting it be changed; the backend ignores it in the entity requests. */
    private boolean isReadOnly;
    /**
     * A borrowed property shown in the tab of the ontology that borrows it on the entities of its domains only, since it
     * has other uses ({@code rdf:value}): on any other entity it is a property of an unknown ontology. The same for every domain.
     */
    private boolean isShownForDomainsOnly;

    public String getIri() { return iri; }
    public void setIri(String iri) { this.iri = iri; }
    public String getLocalName() { return localName; }
    public void setLocalName(String localName) { this.localName = localName; }
    public String getLabel() { return label; }
    public void setLabel(String label) { this.label = label; }
    public PropertyKind getKind() { return kind; }
    public void setKind(PropertyKind kind) { this.kind = kind; }
    public String getDomainIri() { return domainIri; }
    public void setDomainIri(String domainIri) { this.domainIri = domainIri; }
    public String getDomainLocalName() { return domainLocalName; }
    public void setDomainLocalName(String domainLocalName) { this.domainLocalName = domainLocalName; }
    public List<RangeTypeDto> getRangeTypes() { return rangeTypes; }
    public void setRangeTypes(List<RangeTypeDto> rangeTypes) { this.rangeTypes = rangeTypes; }
    public DatatypeCategory getDatatypeCategory() { return datatypeCategory; }
    public void setDatatypeCategory(DatatypeCategory datatypeCategory) { this.datatypeCategory = datatypeCategory; }
    public String getDatatypeIri() { return datatypeIri; }
    public void setDatatypeIri(String datatypeIri) { this.datatypeIri = datatypeIri; }
    public String getLanguage() { return language; }
    public void setLanguage(String language) { this.language = language; }
    @JsonProperty("isSymmetric")
    public boolean isSymmetric() { return isSymmetric; }
    public void setSymmetric(boolean isSymmetric) { this.isSymmetric = isSymmetric; }
    public String getInversePropertyIri() { return inversePropertyIri; }
    public void setInversePropertyIri(String inversePropertyIri) { this.inversePropertyIri = inversePropertyIri; }
    public String getInverseLabel() { return inverseLabel; }
    public void setInverseLabel(String inverseLabel) { this.inverseLabel = inverseLabel; }
    @JsonProperty("isReadOnly")
    public boolean isReadOnly() { return isReadOnly; }
    public void setReadOnly(boolean isReadOnly) { this.isReadOnly = isReadOnly; }
    @JsonProperty("isShownForDomainsOnly")
    public boolean isShownForDomainsOnly() { return isShownForDomainsOnly; }
    public void setShownForDomainsOnly(boolean isShownForDomainsOnly) { this.isShownForDomainsOnly = isShownForDomainsOnly; }
    public CardinalityDto getCardinality() { return cardinality; }
    public void setCardinality(CardinalityDto cardinality) { this.cardinality = cardinality; }
}
