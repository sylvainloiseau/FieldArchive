package fr.cnrs.lacito.fieldarchive.dtos;

import com.fasterxml.jackson.annotation.JsonAlias;

/** An entity whose IRI appears in the SPARQL of a question history entry, with its name. */
public class MentionedEntityDto {
    public String iri;
    /** Its name when the question was run; stored in the question history (earlier name: label). */
    @JsonAlias("label")
    public String displayName;

    public MentionedEntityDto() {}

    public MentionedEntityDto(String iri, String displayName) { this.iri = iri; this.displayName = displayName; }
}
