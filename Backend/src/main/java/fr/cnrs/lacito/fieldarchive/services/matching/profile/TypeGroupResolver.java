package fr.cnrs.lacito.fieldarchive.services.matching.profile;

import fr.cnrs.lacito.fieldarchive.services.matching.config.CompiledMatchingConfiguration;
import fr.cnrs.lacito.fieldarchive.services.matching.config.TypeGroup;

import java.util.*;
import java.util.function.Function;

/**
 * Decides which type groups an entity belongs to, and under which group (if any) two entities
 * are compared.
 *
 * <ul>
 *   <li>An entity belongs to every group whose types, expanded with their subclasses, intersect
 *       its own types.</li>
 *   <li>Its <em>primary</em> groups are the most specific of those: a {@code rico:Person} is in
 *       Person and Agent, its primary group is Person.</li>
 *   <li>Two entities are compared under the most specific shared group that is primary for at
 *       least one of them: Person vs Person → Person; Person vs a plain Agent → Agent; Person vs
 *       Organization → not compared, although both are agents.</li>
 * </ul>
 */
public final class TypeGroupResolver {

    private final CompiledMatchingConfiguration configuration;
    private final Map<TypeGroup, Set<String>> expandedTypeIrisOf = new LinkedHashMap<>();
    private final Map<Set<String>, List<TypeGroup>> typeGroupsByTypeIris = new HashMap<>();
    private final Map<Set<String>, List<TypeGroup>> primaryTypeGroupsByTypeIris = new HashMap<>();

    /**
     * @param expandWithSubtypes a type → the type plus its transitive subclasses
     *                           ({@code OntologyService::expandWithSubtypes})
     */
    public TypeGroupResolver(CompiledMatchingConfiguration configuration, Function<String, Set<String>> expandWithSubtypes) {
        this.configuration = configuration;
        for (TypeGroup g : configuration.typeGroups()) {
            Set<String> types = new LinkedHashSet<>();
            for (String t : g.equivalentTypeIris()) {
                if (configuration.defaults().includeSubclasses()) types.addAll(expandWithSubtypes.apply(t));
                else types.add(t);
            }
            expandedTypeIrisOf.put(g, types);
        }
    }

    public Set<String> expandedTypeIrisOf(TypeGroup g) {
        return expandedTypeIrisOf.getOrDefault(g, Set.of());
    }

    /** Every group the types belong to, in configuration order. */
    public List<TypeGroup> typeGroupsOf(Set<String> types) {
        if (types.isEmpty()) return List.of();
        return typeGroupsByTypeIris.computeIfAbsent(Set.copyOf(types), ts -> {
            List<TypeGroup> out = new ArrayList<>();
            for (TypeGroup g : configuration.typeGroups()) {
                Set<String> expanded = expandedTypeIrisOf.get(g);
                for (String t : ts) {
                    if (expanded.contains(t)) {
                        out.add(g);
                        break;
                    }
                }
            }
            return out;
        });
    }

    /** The minimal groups of {@link #groupsOf} for the order "G1 ⊑ G2 iff expanded(G1) ⊆ expanded(G2)". */
    public List<TypeGroup> primaryTypeGroupsOf(Set<String> types) {
        if (types.isEmpty()) return List.of();
        return primaryTypeGroupsByTypeIris.computeIfAbsent(Set.copyOf(types), ts -> {
            List<TypeGroup> groups = typeGroupsOf(ts);
            List<TypeGroup> out = new ArrayList<>();
            for (TypeGroup g : groups) {
                boolean hasStrictlySmaller = false;
                for (TypeGroup h : groups) {
                    if (h != g && isStrictlyNarrower(h, g)) {
                        hasStrictlySmaller = true;
                        break;
                    }
                }
                if (!hasStrictlySmaller) out.add(g);
            }
            return out;
        });
    }

    /** The group under which two entities are compared, or empty when they are not comparable. */
    public Optional<TypeGroup> comparisonTypeGroupOf(Set<String> typesA, Set<String> typesB) {
        boolean untypedA = typesA.isEmpty(), untypedB = typesB.isEmpty();
        if (untypedA && untypedB) return Optional.empty();
        if (untypedA || untypedB) {
            if (!configuration.defaults().compareUntypedEntities()) return Optional.empty();
            return mostSpecificTypeGroup(primaryTypeGroupsOf(untypedA ? typesB : typesA));
        }
        List<TypeGroup> groupsB = typeGroupsOf(typesB);
        Set<TypeGroup> primaries = new HashSet<>(primaryTypeGroupsOf(typesA));
        primaries.addAll(primaryTypeGroupsOf(typesB));
        List<TypeGroup> candidates = new ArrayList<>();
        for (TypeGroup g : typeGroupsOf(typesA)) {
            if (groupsB.contains(g) && primaries.contains(g)) candidates.add(g);
        }
        return mostSpecificTypeGroup(candidates);
    }

    /** Fewest expanded types first, then configuration order. */
    public Optional<TypeGroup> mostSpecificTypeGroup(Collection<TypeGroup> groups) {
        return groups.stream().min(Comparator
                .comparingInt((TypeGroup g) -> expandedTypeIrisOf(g).size())
                .thenComparingInt(TypeGroup::configurationOrder));
    }

    private boolean isStrictlyNarrower(TypeGroup narrow, TypeGroup wide) {
        Set<String> n = expandedTypeIrisOf(narrow), w = expandedTypeIrisOf(wide);
        return w.containsAll(n) && w.size() > n.size();
    }
}
