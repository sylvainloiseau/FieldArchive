package fr.cnrs.lacito.fieldarchive.services.matching.candidate;

import fr.cnrs.lacito.fieldarchive.services.matching.config.ComparatorKind;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConcept;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.EntityProfile;
import fr.cnrs.lacito.fieldarchive.services.matching.profile.ValueResolver;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.ComparableValue;
import fr.cnrs.lacito.fieldarchive.utils.StringSimilarity;
import fr.cnrs.lacito.fieldarchive.utils.TextNormalizer;

import java.util.*;

/**
 * Index of one side's profiles by blocking keys, so that a profile is only compared with the
 * profiles sharing at least one key. Keys come from the group's concepts flagged
 * {@code blocking}: name tokens (≥ 3 characters) and their first 4 characters, normalised
 * exact values, years. A profile without any key is compared with every profile (nothing is
 * lost silently).
 */
public final class BlockingIndex {

    private static final Set<ComparatorKind> BLOCKABLE_COMPARATOR_KINDS = EnumSet.of(ComparatorKind.NAME, ComparatorKind.STRING,
            ComparatorKind.EXACT, ComparatorKind.DATE, ComparatorKind.AUTO);
    private static final int MAX_YEAR_KEYS = 10;

    private final TypeGroup typeGroup;
    private final ValueResolver valueResolver;
    private final List<EntityProfile> allProfiles;
    private final List<EntityProfile> profilesWithoutBlockingKey = new ArrayList<>();
    private final Map<String, List<EntityProfile>> profilesByBlockingKey = new HashMap<>();

    private BlockingIndex(TypeGroup typeGroup, ValueResolver valueResolver, List<EntityProfile> profiles) {
        this.typeGroup = typeGroup;
        this.valueResolver = valueResolver;
        this.allProfiles = profiles;
        for (EntityProfile profile : profiles) {
            Set<String> blockingKeys = blockingKeysOf(profile);
            if (blockingKeys.isEmpty()) profilesWithoutBlockingKey.add(profile);
            for (String blockingKey : blockingKeys) profilesByBlockingKey.computeIfAbsent(blockingKey, absentKey -> new ArrayList<>()).add(profile);
        }
    }

    public static boolean isApplicableTo(TypeGroup typeGroup) {
        return typeGroup.concepts().stream().anyMatch(concept -> concept.isBlocking() && BLOCKABLE_COMPARATOR_KINDS.contains(concept.comparator()));
    }

    public static BlockingIndex build(TypeGroup typeGroup, ValueResolver valueResolver, List<EntityProfile> profiles) {
        return new BlockingIndex(typeGroup, valueResolver, profiles);
    }

    public Collection<EntityProfile> candidatesFor(EntityProfile profile) {
        Set<String> blockingKeys = blockingKeysOf(profile);
        if (blockingKeys.isEmpty()) return allProfiles;
        Set<EntityProfile> candidates = new LinkedHashSet<>();
        for (String blockingKey : blockingKeys) candidates.addAll(profilesByBlockingKey.getOrDefault(blockingKey, List.of()));
        candidates.addAll(profilesWithoutBlockingKey);
        return candidates;
    }

    Set<String> blockingKeysOf(EntityProfile profile) {
        Set<String> blockingKeys = new HashSet<>();
        for (MatchingConcept concept : typeGroup.concepts()) {
            if (!concept.isBlocking() || !BLOCKABLE_COMPARATOR_KINDS.contains(concept.comparator())) continue;
            for (ComparableValue comparableValue : valueResolver.comparableValuesOf(profile, concept)) {
                if (concept.comparator() == ComparatorKind.EXACT && comparableValue.text() != null) {
                    String normalizedExactValue = StringSimilarity.normalizeForMatching(comparableValue.text());
                    if (!normalizedExactValue.isEmpty()) blockingKeys.add("e:" + normalizedExactValue);
                } else if (comparableValue.date() != null) {
                    int firstYear = comparableValue.date().start().getYear(), lastYear = Math.min(comparableValue.date().end().getYear(), firstYear + MAX_YEAR_KEYS);
                    for (int year = firstYear; year <= lastYear; year++) blockingKeys.add("y:" + year);
                } else if (comparableValue.text() != null) {
                    for (String token : TextNormalizer.foldedTokens(comparableValue.text())) {
                        if (token.length() < 3) continue;
                        blockingKeys.add("t:" + token);
                        blockingKeys.add("p:" + token.substring(0, Math.min(4, token.length())));
                    }
                }
            }
        }
        return blockingKeys;
    }
}
