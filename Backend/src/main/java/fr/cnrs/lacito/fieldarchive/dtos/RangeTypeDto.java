package fr.cnrs.lacito.fieldarchive.dtos;

/** One type in the range of an object property. */
public class RangeTypeDto {
    private String iri;
    private String localName;

    public RangeTypeDto() {
    }

    public RangeTypeDto(String iri, String localName) {
        this.iri = iri;
        this.localName = localName;
    }

    public String getIri() { return iri; }
    public void setIri(String iri) { this.iri = iri; }
    public String getLocalName() { return localName; }
    public void setLocalName(String localName) { this.localName = localName; }
}
