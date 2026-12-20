package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/** A demo query: a sample query shipped with the application ({@code resources/sparql/demo-queries.json}). */
public record DemoQueryDto(String id, String name, String description, SparqlOperation operation,
                           List<QueryPlaceholderDto> placeholders, String sparql) {}
