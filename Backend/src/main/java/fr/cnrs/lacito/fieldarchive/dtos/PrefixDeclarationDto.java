package fr.cnrs.lacito.fieldarchive.dtos;

/**
 * A prefix the SPARQL page can declare: the standard and configured ones, and those generated for the namespaces
 * met in the project's data.
 *
 * @param isUsedInProject whether a type or a predicate of the project's data sources is in this namespace
 */
public record PrefixDeclarationDto(String prefix, String namespaceIri, boolean isUsedInProject) {}
