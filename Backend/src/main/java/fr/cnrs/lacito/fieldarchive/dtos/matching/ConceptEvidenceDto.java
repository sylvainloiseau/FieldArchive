package fr.cnrs.lacito.fieldarchive.dtos.matching;

import com.fasterxml.jackson.annotation.JsonAlias;

/**
 * How one concept contributed to a pair's score: the best pair of values and their score. Also stored
 * in {@code data_matching.json} (the evidence of a link): the {@code @JsonAlias} reads the earlier name.
 */
public class ConceptEvidenceDto {
    @JsonAlias("concept")
    public String conceptName;
    public String comparator;
    public double weight;
    public double score;
    public String valueA;
    public String valueB;
}
