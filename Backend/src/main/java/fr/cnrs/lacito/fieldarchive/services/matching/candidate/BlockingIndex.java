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
        for (EntityProfile p : profiles) {
            Set<String> keys = blockingKeysOf(p);
            if (keys.isEmpty()) profilesWithoutBlockingKey.add(p);
            for (String k : keys) profilesByBlockingKey.computeIfAbsent(k, x -> new ArrayList<>()).add(p);
        }
    }

    public static boolean isApplicableTo(TypeGroup typeGroup) {
        return typeGroup.concepts().stream().anyMatch(c -> c.isBlocking() && BLOCKABLE_COMPARATOR_KINDS.contains(c.comparator()));
    }

    public static BlockingIndex build(TypeGroup typeGroup, ValueResolver valueResolver, List<EntityProfile> profiles) {
        return new BlockingIndex(typeGroup, valueResolver, profiles);
    }

    public Collection<EntityProfile> candidatesFor(EntityProfile p) {
        Set<String> keys = blockingKeysOf(p);
        if (keys.isEmpty()) return allProfiles;
        Set<EntityProfile> out = new LinkedHashSet<>();
        for (String k : keys) out.addAll(profilesByBlockingKey.getOrDefault(k, List.of()));
        out.addAll(profilesWithoutBlockingKey);
        return out;
    }

    Set<String> blockingKeysOf(EntityProfile p) {
        Set<String> keys = new HashSet<>();
        for (MatchingConcept c : typeGroup.concepts()) {
            if (!c.isBlocking() || !BLOCKABLE_COMPARATOR_KINDS.contains(c.comparator())) continue;
            for (ComparableValue v : valueResolver.resolve(p, c)) {
                if (c.comparator() == ComparatorKind.EXACT && v.text() != null) {
                    String n = StringSimilarity.normalizeForMatching(v.text());
                    if (!n.isEmpty()) keys.add("e:" + n);
                } else if (v.date() != null) {
                    int from = v.date().start().getYear(), to = Math.min(v.date().end().getYear(), from + MAX_YEAR_KEYS);
                    for (int y = from; y <= to; y++) keys.add("y:" + y);
                } else if (v.text() != null) {
                    for (String token : TextNormalizer.foldedTokens(v.text())) {
                        if (token.length() < 3) continue;
                        keys.add("t:" + token);
                        keys.add("p:" + token.substring(0, Math.min(4, token.length())));
                    }
                }
            }
        }
        return keys;
    }
}
