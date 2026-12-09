package fr.cnrs.lacito.fieldarchive.dtos;

/** Whether an agent can be used now, and why not. */
public class AgentStatusDto {
    public String agentId;
    public String label;
    public String model;
    public boolean isAvailable;
    public boolean isFree;
    /** "environment" | "settings" | null */
    public String apiKeySource;
    public String unavailabilityReason;
}
