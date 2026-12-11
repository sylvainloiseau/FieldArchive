package fr.cnrs.lacito.fieldarchive.services.matching.scoring;

import fr.cnrs.lacito.fieldarchive.dtos.matching.ConceptEvidenceDto;
import fr.cnrs.lacito.fieldarchive.services.matching.candidate.CandidatePair;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;

import java.util.List;

/** The score of a candidate pair and the evidence it is made of. */
public record PairScore(CandidatePair pair,
                        TypeGroup group,
                        double score,
                        double comparedWeight,
                        List<ConceptEvidenceDto> evidence,
                        boolean requiredConceptsCovered) {

    public enum PairScoreOutcome { PROPOSABLE, INSUFFICIENT_EVIDENCE, BELOW_THRESHOLD }

    public PairScoreOutcome outcome() {
        if (!requiredConceptsCovered || comparedWeight < group.minimumComparedWeight() || comparedWeight == 0) {
            return PairScoreOutcome.INSUFFICIENT_EVIDENCE;
        }
        return score >= group.threshold() ? PairScoreOutcome.PROPOSABLE : PairScoreOutcome.BELOW_THRESHOLD;
    }

    public boolean isProposable() {
        return outcome() == PairScoreOutcome.PROPOSABLE;
    }
}
