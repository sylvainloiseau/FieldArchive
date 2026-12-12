package fr.cnrs.lacito.fieldarchive.services.question.agent;

import fr.cnrs.lacito.fieldarchive.dtos.AgentStatusDto;

/** Everything the agent drop-down lists: the three LLM providers and the built-in agent. */
public interface Agent {
    String id();       // claude | openai | local | builtin
    String label();
    String model();
    AgentStatusDto status();
}
