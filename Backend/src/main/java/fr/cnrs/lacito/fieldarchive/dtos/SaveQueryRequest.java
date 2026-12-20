package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/** Body of {@code POST /sparql/saved-queries} and {@code PUT /sparql/saved-queries/{savedQueryId}}. */
public record SaveQueryRequest(String name, String description, String sparql, SparqlOperation operation,
                               List<QueryPlaceholderDto> placeholders, String demoQueryId) {}
