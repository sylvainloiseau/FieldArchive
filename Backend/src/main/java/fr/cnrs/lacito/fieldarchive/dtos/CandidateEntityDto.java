package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** An entity found by a label search (search_entities tool, the candidates of a CLARIFY round). */
public class CandidateEntityDto {
    public String iri;
    public String label;
    public List<String> typeIris = new ArrayList<>();
    /** "internal" | "external" */
    public String dataSourceKind;
    public String dataSourceShortName;
    public double labelMatchScore;
}
