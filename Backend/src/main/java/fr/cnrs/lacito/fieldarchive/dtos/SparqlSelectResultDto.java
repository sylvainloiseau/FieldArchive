package fr.cnrs.lacito.fieldarchive.dtos;

import java.util.List;
import java.util.Map;

/**
 * The answer of {@code POST /sparql/select}: the projection's variable names, the rows (variable name → cell,
 * a variable without value in a row being absent), whether the rows were cut at the row cap, and the run time.
 */
public record SparqlSelectResultDto(List<String> columnNames, List<Map<String, SparqlResultCellDto>> rows,
                                    boolean isTruncated, long durationInMilliseconds) {}
