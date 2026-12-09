package fr.cnrs.lacito.fieldarchive.dtos.matching;

/** A configuration as returned by the API, with where it comes from and its validation. */
public class MatchingConfigurationEnvelopeDto {
    public MatchingConfigurationDto configuration;
    public ConfigurationOrigin origin;
    public String configurationHash;
    public ValidationReportDto validation;
}
