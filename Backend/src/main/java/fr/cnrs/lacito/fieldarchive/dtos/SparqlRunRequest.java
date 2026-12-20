package fr.cnrs.lacito.fieldarchive.dtos;

/** Body of {@code POST /sparql/select} and {@code POST /sparql/update}. */
public class SparqlRunRequest {
    public String sparql;
    /** Present only when the SPARQL comes from a question in natural language. */
    public QuestionContextDto questionContext;
    /** The name field of the SPARQL page: the run counts for the saved query of that name, if any. */
    public String savedQueryName;
}
