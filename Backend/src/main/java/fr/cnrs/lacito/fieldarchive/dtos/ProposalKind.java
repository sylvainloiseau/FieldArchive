package fr.cnrs.lacito.fieldarchive.dtos;

/** What an agent proposes for a question: a query, an update, a clarification request, or nothing (built-in agent only). */
public enum ProposalKind {
    SELECT, UPDATE, CLARIFY, UNSUPPORTED
}
