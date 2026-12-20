package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;

/**
 * A saved query, as answered by {@code /sparql/saved-queries} and as written to {@code saved_sparql_queries.json}
 * (an earlier name of a field must stay readable with {@code @JsonAlias}, see StoredShapesCompatibilityTest).
 * Timestamps are ISO-8601 UTC strings; the run statistics are null / 0 before the first run.
 */
public record SavedQueryDto(String id, String name, String description, String sparql, SparqlOperation operation,
                            List<QueryPlaceholderDto> placeholders, String createdAt, String modifiedAt,
                            String firstRunAt, String lastRunAt, int runCount, String demoQueryId) {}
