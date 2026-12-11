package fr.cnrs.lacito.fieldarchive.dtos.matching;

/** The result of comparing two entities on demand: the outcomes of a score, or no shared type group. */
public enum PairComparisonOutcome {
    PROPOSABLE, INSUFFICIENT_EVIDENCE, BELOW_THRESHOLD, NO_SHARED_GROUP
}
