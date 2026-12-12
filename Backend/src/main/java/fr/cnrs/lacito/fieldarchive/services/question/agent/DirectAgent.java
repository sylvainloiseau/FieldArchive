package fr.cnrs.lacito.fieldarchive.services.question.agent;

import fr.cnrs.lacito.fieldarchive.dtos.QuestionClarificationDto;

import java.util.List;

/** An agent that answers without the LLM loop (the built-in, pattern-based agent). */
public interface DirectAgent extends Agent {

    /** The same answer shape an LLM gives, plus the route used (for the "lookups" trace). */
    record DirectAgentAnswer(AgentAnswer agentAnswer, List<String> lookups, List<String> exampleQuestions) {}

    DirectAgentAnswer translateQuestion(String question, List<QuestionClarificationDto> clarifications);
}
