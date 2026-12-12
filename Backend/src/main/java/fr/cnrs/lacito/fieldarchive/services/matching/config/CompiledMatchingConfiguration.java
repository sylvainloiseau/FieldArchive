package fr.cnrs.lacito.fieldarchive.services.matching.config;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingConfigurationDto;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

/**
 * The effective matching configuration used by the algorithm, compiled from a valid
 * {@link MatchingConfigurationDto} by {@link MatchingConfigurationLoader#compile}.
 */
public record CompiledMatchingConfiguration(MatchingDefaults defaults,
                                    List<TypeGroup> typeGroups,
                                    String configurationHash,
                                    MatchingConfigurationDto configurationDto) {

    public Optional<TypeGroup> typeGroup(String typeGroupId) {
        return typeGroups.stream().filter(typeGroup -> typeGroup.id().equals(typeGroupId)).findFirst();
    }

    /** Every predicate of every concept, in configuration order. */
    public Set<String> allPredicateIris() {
        Set<String> predicateIris = new LinkedHashSet<>();
        for (TypeGroup typeGroup : typeGroups) {
            for (MatchingConcept concept : typeGroup.concepts()) predicateIris.addAll(concept.predicateIris());
        }
        return predicateIris;
    }
}
