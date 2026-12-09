package fr.cnrs.lacito.fieldarchive.dtos.matching;

import java.util.ArrayList;
import java.util.List;

/** A stored link plus the flags computed when it is read. */
public class MatchLinkDto extends MatchLink {
    /** PROPOSED only: one of its entities already has a counterpart, or accepting would break an invariant. */
    public boolean isSuperseded;
    public boolean isOrphanA;
    public boolean isOrphanB;
    /** Confirmed links only: the two entities share no type group. */
    public boolean hasTypeMismatch;
    /** The link is part of a reported conflict. */
    public boolean isInConflict;
    /** INFERRED only: the path, step by step. */
    public List<InferenceStepDto> inferenceSteps = new ArrayList<>();

    /** A step of the path of an inferred link: a confirmed link, or the same IRI in two sources. */
    public enum InferenceStepKind { LINK, IDENTICAL }

    public static class InferenceStepDto {
        public InferenceStepKind kind;
        public String linkId;
        public MatchStatus status;
        public EntityNodeDto from;
        public EntityNodeDto to;
    }
}
