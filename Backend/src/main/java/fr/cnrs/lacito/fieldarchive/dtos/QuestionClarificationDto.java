package fr.cnrs.lacito.fieldarchive.dtos;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * An answer the user gave to a CLARIFY round (which entity, or which encoding). Also stored in the
 * question history: the {@code @JsonAlias} read the names written by earlier versions.
 */
public class QuestionClarificationDto {
    /** ENTITY | ENCODING */
    public ClarificationKind kind;
    /** ENTITY only. */
    public String entityIri;
    /** ENCODING only: the id of the EncodingOptionDto picked. */
    @JsonAlias("optionId")
    public String encodingOptionId;
    /** Human-readable decision passed back to the agent. */
    public String statement;
}
