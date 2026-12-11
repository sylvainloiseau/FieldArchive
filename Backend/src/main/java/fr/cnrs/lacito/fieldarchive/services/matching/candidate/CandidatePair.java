package fr.cnrs.lacito.fieldarchive.services.matching.candidate;

import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.EntityProfile;

/** Two profiles to score, {@code a} from the first source of the pair, under {@code group}. */
public record CandidatePair(EntityProfile profileA, EntityProfile profileB, TypeGroup typeGroup) {

}
