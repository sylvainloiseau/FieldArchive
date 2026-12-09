package fr.cnrs.lacito.fieldarchive.dtos;

/** Whether an agent can be used now, and why not. */
public class AgentStatusDto {
    public String agentId;
    public String label;
    public String model;
    public boolean isAvailable;
    public boolean isFree;
    /** null when the agent needs no key or has none. */
    public ApiKeySource apiKeySource;
    public String unavailabilityReason;
}
