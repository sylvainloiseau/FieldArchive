package fr.cnrs.lacito.fieldarchive.dtos;

/** An entity whose IRI appears in the SPARQL of a question history entry, with its name. */
public class MentionedEntityDto {
    public String iri;
    public String label;

    public MentionedEntityDto() {}

    public MentionedEntityDto(String iri, String label) { this.iri = iri; this.label = label; }
}
