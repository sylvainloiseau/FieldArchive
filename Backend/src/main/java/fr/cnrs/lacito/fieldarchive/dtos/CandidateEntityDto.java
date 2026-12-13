package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** An entity found by a label search (search_entities tool, the candidates of a CLARIFY round). */
public class CandidateEntityDto {
    public String iri;
    /** Its display name. */
    public String displayName;
    public List<String> typeIris = new ArrayList<>();
    public DataSourceKind dataSourceKind;
    public String dataSourceShortName;
    public double nameMatchScore;
}
