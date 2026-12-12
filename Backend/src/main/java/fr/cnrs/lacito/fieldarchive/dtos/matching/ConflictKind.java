package fr.cnrs.lacito.fieldarchive.dtos.matching;

/** An inconsistency between the links: two nodes of one data source in a cluster, or a rejected pair inside a cluster. */
public enum ConflictKind {
    SAME_SOURCE_IN_CLUSTER, REJECTED_INSIDE_CLUSTER
}
