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

    public void generateCandidatePairs(EntityProfiles first, EntityProfiles second, MatchingExclusions exclusions,
                                       MatchingRunSummaryDto summary, Consumer<CandidatePair> sink) {
        List<EntityProfile> eligibleA = eligibleProfiles(first, second.dataSourceShortName(), exclusions, summary, true);
        List<EntityProfile> eligibleB = eligibleProfiles(second, first.dataSourceShortName(), exclusions, summary, false);

        Map<TypeGroup, List<EntityProfile>> byGroupB = new LinkedHashMap<>();
        for (EntityProfile b : eligibleB) {
            for (TypeGroup g : typeGroupResolver.typeGroupsOf(b.typeIris())) byGroupB.computeIfAbsent(g, k -> new ArrayList<>()).add(b);
        }

        for (TypeGroup g : configuration.typeGroups()) {
            List<EntityProfile> groupA = new ArrayList<>();
            for (EntityProfile a : eligibleA) if (typeGroupResolver.typeGroupsOf(a.typeIris()).contains(g)) groupA.add(a);
            List<EntityProfile> groupB = byGroupB.getOrDefault(g, List.of());
            if (groupA.isEmpty() || groupB.isEmpty()) continue;
            summary.possiblePairCount += (long) groupA.size() * groupB.size();
            boolean blocking = BlockingIndex.isApplicableTo(g)
                    && (long) groupA.size() * groupB.size() > configuration.defaults().blockingMinimumPairCount();
            BlockingIndex index = blocking ? BlockingIndex.build(g, valueResolver, groupB) : null;
            for (EntityProfile a : groupA) {
                for (EntityProfile b : blocking ? index.candidatesFor(a) : groupB) {
                    Optional<TypeGroup> shared = typeGroupResolver.comparisonTypeGroupOf(a.typeIris(), b.typeIris());
                    if (shared.isEmpty() || shared.get() != g) continue;   // emitted under another group
                    emitUnlessExcluded(a, b, g, exclusions, summary, sink);
                }
            }
        }

        if (configuration.defaults().compareUntypedEntities()) {
            for (EntityProfile a : eligibleA) {
                if (!a.isUntyped()) continue;
                for (EntityProfile b : eligibleB) {
                    if (b.isUntyped()) continue;
                    summary.possiblePairCount++;
                    typeGroupResolver.comparisonTypeGroupOf(a.typeIris(), b.typeIris()).ifPresent(g -> emitUnlessExcluded(a, b, g, exclusions, summary, sink));
                }
            }
            for (EntityProfile b : eligibleB) {
                if (!b.isUntyped()) continue;
                for (EntityProfile a : eligibleA) {
                    if (a.isUntyped()) continue;
                    summary.possiblePairCount++;
                    typeGroupResolver.comparisonTypeGroupOf(a.typeIris(), b.typeIris()).ifPresent(g -> emitUnlessExcluded(a, b, g, exclusions, summary, sink));
                }
            }
        }
    }

    private void emitUnlessExcluded(EntityProfile a, EntityProfile b, TypeGroup g, MatchingExclusions exclusions,
                      MatchingRunSummaryDto summary, Consumer<CandidatePair> sink) {
        Optional<MatchingExclusions.ExclusionReason> reason = exclusions.exclusionReasonFor(a, b);
        if (reason.isPresent()) {
            switch (reason.get()) {
                case REJECTED -> summary.excludedRejectedCount++;
                case INVARIANT -> summary.excludedInvariantCount++;
                default -> { }
            }
            return;
        }
        summary.comparedPairCount++;
        sink.accept(new CandidatePair(a, b, g));
    }

    private List<EntityProfile> eligibleProfiles(EntityProfiles profiles, String otherSource, MatchingExclusions exclusions,
                                         MatchingRunSummaryDto summary, boolean isA) {
        List<EntityProfile> out = new ArrayList<>();
        for (EntityProfile p : profiles.allProfiles()) {
            if (p.isUntyped()) {
                if (isA) summary.untypedA++; else summary.untypedB++;
                if (!configuration.defaults().compareUntypedEntities()) continue;
            } else if (typeGroupResolver.typeGroupsOf(p.typeIris()).isEmpty()) {
                if (isA) summary.notInAnyGroupA++; else summary.notInAnyGroupB++;
                continue;
            }
            if (exclusions.hasCounterpartIn(p, otherSource)) {
                if (isA) summary.excludedMatchedA++; else summary.excludedMatchedB++;
                continue;
            }
            out.add(p);
        }
        return out;
    }
}
