package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.ArrayList;
import java.util.List;

/** Sent with a SPARQL run that comes from a question in natural language, so that it is recorded in the history. */
public class QuestionContextDto {
    public String question;
    public List<QuestionClarificationDto> clarifications = new ArrayList<>();
    public String generatedSparql;
    public String targetEntityIri;
    public List<String> createdEntityIris = new ArrayList<>();
    public String agentId;
    public String model;
}
