package fr.cnrs.lacito.fieldarchive.services.matching.candidate;

import fr.cnrs.lacito.fieldarchive.dtos.matching.MatchingRunSummaryDto;
import fr.cnrs.lacito.fieldarchive.services.matching.config.CompiledMatchingConfiguration;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.EntityProfile;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.EntityProfiles;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.TypeGroupResolver;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.ValueResolver;

import java.util.*;
import java.util.function.Consumer;

/**
 * Enumerates the pairs to score for a pair of data sources: entities already matched in the
 * other source are skipped, pairs are generated inside each type group (with blocking keys on
 * large groups), and a pair is emitted once, under the group chosen by
 * {@link TypeGroupResolver#sharedGroup}, unless an exclusion applies. Counts go to the summary.
 */
public final class CandidateGenerator {

    private final CompiledMatchingConfiguration configuration;
    private final TypeGroupResolver typeGroupResolver;
    private final ValueResolver valueResolver;

    public CandidateGenerator(CompiledMatchingConfiguration configuration, TypeGroupResolver typeGroupResolver, ValueResolver valueResolver) {
        this.configuration = configuration;
        this.typeGroupResolver = typeGroupResolver;
        this.valueResolver = valueResolver;
    }

    public void generateCandidatePairs(EntityProfiles profilesOfSourceA, EntityProfiles profilesOfSourceB, MatchingExclusions exclusions,
                                       MatchingRunSummaryDto runSummary, Consumer<CandidatePair> candidatePairConsumer) {
        List<EntityProfile> eligibleProfilesOfA = eligibleProfiles(profilesOfSourceA, profilesOfSourceB.dataSourceShortName(), exclusions, runSummary, true);
        List<EntityProfile> eligibleProfilesOfB = eligibleProfiles(profilesOfSourceB, profilesOfSourceA.dataSourceShortName(), exclusions, runSummary, false);

        Map<TypeGroup, List<EntityProfile>> eligibleProfilesOfBByTypeGroup = new LinkedHashMap<>();
        for (EntityProfile profileB : eligibleProfilesOfB) {
            for (TypeGroup typeGroup : typeGroupResolver.typeGroupsOf(profileB.typeIris())) eligibleProfilesOfBByTypeGroup.computeIfAbsent(typeGroup, absentTypeGroup -> new ArrayList<>()).add(profileB);
        }

        for (TypeGroup typeGroup : configuration.typeGroups()) {
            List<EntityProfile> profilesOfAInTypeGroup = new ArrayList<>();
            for (EntityProfile profileA : eligibleProfilesOfA) if (typeGroupResolver.typeGroupsOf(profileA.typeIris()).contains(typeGroup)) profilesOfAInTypeGroup.add(profileA);
            List<EntityProfile> profilesOfBInTypeGroup = eligibleProfilesOfBByTypeGroup.getOrDefault(typeGroup, List.of());
            if (profilesOfAInTypeGroup.isEmpty() || profilesOfBInTypeGroup.isEmpty()) continue;
            runSummary.possiblePairCount += (long) profilesOfAInTypeGroup.size() * profilesOfBInTypeGroup.size();
            boolean isBlockingUsed = BlockingIndex.isApplicableTo(typeGroup)
                    && (long) profilesOfAInTypeGroup.size() * profilesOfBInTypeGroup.size() > configuration.defaults().blockingMinimumPairCount();
            BlockingIndex blockingIndex = isBlockingUsed ? BlockingIndex.build(typeGroup, valueResolver, profilesOfBInTypeGroup) : null;
            for (EntityProfile profileA : profilesOfAInTypeGroup) {
                for (EntityProfile profileB : isBlockingUsed ? blockingIndex.candidatesFor(profileA) : profilesOfBInTypeGroup) {
                    Optional<TypeGroup> comparisonTypeGroup = typeGroupResolver.comparisonTypeGroupOf(profileA.typeIris(), profileB.typeIris());
                    if (comparisonTypeGroup.isEmpty() || comparisonTypeGroup.get() != typeGroup) continue;   // emitted under another group
                    emitUnlessExcluded(profileA, profileB, typeGroup, exclusions, runSummary, candidatePairConsumer);
                }
            }
        }

        if (configuration.defaults().compareUntypedEntities()) {
            for (EntityProfile profileA : eligibleProfilesOfA) {
                if (!profileA.isUntyped()) continue;
                for (EntityProfile profileB : eligibleProfilesOfB) {
                    if (profileB.isUntyped()) continue;
                    runSummary.possiblePairCount++;
                    typeGroupResolver.comparisonTypeGroupOf(profileA.typeIris(), profileB.typeIris()).ifPresent(typeGroup -> emitUnlessExcluded(profileA, profileB, typeGroup, exclusions, runSummary, candidatePairConsumer));
                }
            }
            for (EntityProfile profileB : eligibleProfilesOfB) {
                if (!profileB.isUntyped()) continue;
                for (EntityProfile profileA : eligibleProfilesOfA) {
                    if (profileA.isUntyped()) continue;
                    runSummary.possiblePairCount++;
                    typeGroupResolver.comparisonTypeGroupOf(profileA.typeIris(), profileB.typeIris()).ifPresent(typeGroup -> emitUnlessExcluded(profileA, profileB, typeGroup, exclusions, runSummary, candidatePairConsumer));
                }
            }
        }
    }

    private void emitUnlessExcluded(EntityProfile profileA, EntityProfile profileB, TypeGroup typeGroup, MatchingExclusions exclusions,
                      MatchingRunSummaryDto runSummary, Consumer<CandidatePair> candidatePairConsumer) {
        Optional<MatchingExclusions.ExclusionReason> exclusionReason = exclusions.exclusionReasonFor(profileA, profileB);
        if (exclusionReason.isPresent()) {
            switch (exclusionReason.get()) {
                case REJECTED -> runSummary.excludedRejectedCount++;
                case INVARIANT -> runSummary.excludedInvariantCount++;
                default -> { }
            }
            return;
        }
        runSummary.comparedPairCount++;
        candidatePairConsumer.accept(new CandidatePair(profileA, profileB, typeGroup));
    }

    private List<EntityProfile> eligibleProfiles(EntityProfiles profiles, String otherDataSourceShortName, MatchingExclusions exclusions,
                                         MatchingRunSummaryDto runSummary, boolean isSourceA) {
        List<EntityProfile> eligible = new ArrayList<>();
        for (EntityProfile profile : profiles.allProfiles()) {
            if (profile.isUntyped()) {
                if (isSourceA) runSummary.untypedEntityCountA++; else runSummary.untypedEntityCountB++;
                if (!configuration.defaults().compareUntypedEntities()) continue;
            } else if (typeGroupResolver.typeGroupsOf(profile.typeIris()).isEmpty()) {
                if (isSourceA) runSummary.notInAnyTypeGroupCountA++; else runSummary.notInAnyTypeGroupCountB++;
                continue;
            }
            if (exclusions.hasCounterpartIn(profile, otherDataSourceShortName)) {
                if (isSourceA) runSummary.alreadyMatchedEntityCountA++; else runSummary.alreadyMatchedEntityCountB++;
                continue;
            }
            eligible.add(profile);
        }
        return eligible;
    }
}
