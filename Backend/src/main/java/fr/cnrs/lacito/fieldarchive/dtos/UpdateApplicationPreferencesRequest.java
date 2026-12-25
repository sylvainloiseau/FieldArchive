package fr.cnrs.lacito.fieldarchive.dtos;

/** Body of {@code PUT /preferences}: the preferences to change; a null field keeps its current value. */
public record UpdateApplicationPreferencesRequest(Integer maximumDropDownSize) {}
