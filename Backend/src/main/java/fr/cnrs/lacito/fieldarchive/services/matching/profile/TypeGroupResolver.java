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
     * @param typeIriAndSubtypeIris a type → the type plus its transitive subclasses
     *                           ({@code OntologyService::typeIriAndSubtypeIris})
     */
    public TypeGroupResolver(CompiledMatchingConfiguration configuration, Function<String, Set<String>> typeIriAndSubtypeIris) {
        this.configuration = configuration;
        for (TypeGroup typeGroup : configuration.typeGroups()) {
            Set<String> expandedTypeIris = new LinkedHashSet<>();
            for (String typeIri : typeGroup.equivalentTypeIris()) {
                if (configuration.defaults().includeSubclasses()) expandedTypeIris.addAll(typeIriAndSubtypeIris.apply(typeIri));
                else expandedTypeIris.add(typeIri);
            }
            expandedTypeIrisOf.put(typeGroup, expandedTypeIris);
        }
    }

    public Set<String> expandedTypeIrisOf(TypeGroup typeGroup) {
        return expandedTypeIrisOf.getOrDefault(typeGroup, Set.of());
    }

    /** Every group the types belong to, in configuration order. */
    public List<TypeGroup> typeGroupsOf(Set<String> typeIris) {
        if (typeIris.isEmpty()) return List.of();
        return typeGroupsByTypeIris.computeIfAbsent(Set.copyOf(typeIris), typeIriSet -> {
            List<TypeGroup> typeGroups = new ArrayList<>();
            for (TypeGroup typeGroup : configuration.typeGroups()) {
                Set<String> expandedTypeIris = expandedTypeIrisOf.get(typeGroup);
                for (String typeIri : typeIriSet) {
                    if (expandedTypeIris.contains(typeIri)) {
                        typeGroups.add(typeGroup);
                        break;
                    }
                }
            }
            return typeGroups;
        });
    }

    /** The minimal groups of {@link #groupsOf} for the order "G1 ⊑ G2 iff expanded(G1) ⊆ expanded(G2)". */
    public List<TypeGroup> primaryTypeGroupsOf(Set<String> typeIris) {
        if (typeIris.isEmpty()) return List.of();
        return primaryTypeGroupsByTypeIris.computeIfAbsent(Set.copyOf(typeIris), typeIriSet -> {
            List<TypeGroup> typeGroups = typeGroupsOf(typeIriSet);
            List<TypeGroup> primaryTypeGroups = new ArrayList<>();
            for (TypeGroup typeGroup : typeGroups) {
                boolean hasStrictlySmaller = false;
                for (TypeGroup otherTypeGroup : typeGroups) {
                    if (otherTypeGroup != typeGroup && isStrictlyNarrower(otherTypeGroup, typeGroup)) {
                        hasStrictlySmaller = true;
                        break;
                    }
                }
                if (!hasStrictlySmaller) primaryTypeGroups.add(typeGroup);
            }
            return primaryTypeGroups;
        });
    }

    /** The group under which two entities are compared, or empty when they are not comparable. */
    public Optional<TypeGroup> comparisonTypeGroupOf(Set<String> typeIrisA, Set<String> typeIrisB) {
        boolean isAUntyped = typeIrisA.isEmpty(), isBUntyped = typeIrisB.isEmpty();
        if (isAUntyped && isBUntyped) return Optional.empty();
        if (isAUntyped || isBUntyped) {
            if (!configuration.defaults().compareUntypedEntities()) return Optional.empty();
            return mostSpecificTypeGroup(primaryTypeGroupsOf(isAUntyped ? typeIrisB : typeIrisA));
        }
        List<TypeGroup> typeGroupsOfB = typeGroupsOf(typeIrisB);
        Set<TypeGroup> primaryTypeGroups = new HashSet<>(primaryTypeGroupsOf(typeIrisA));
        primaryTypeGroups.addAll(primaryTypeGroupsOf(typeIrisB));
        List<TypeGroup> candidateTypeGroups = new ArrayList<>();
        for (TypeGroup typeGroup : typeGroupsOf(typeIrisA)) {
            if (typeGroupsOfB.contains(typeGroup) && primaryTypeGroups.contains(typeGroup)) candidateTypeGroups.add(typeGroup);
        }
        return mostSpecificTypeGroup(candidateTypeGroups);
    }

    /** Fewest expanded types first, then configuration order. */
    public Optional<TypeGroup> mostSpecificTypeGroup(Collection<TypeGroup> typeGroups) {
        return typeGroups.stream().min(Comparator
                .comparingInt((TypeGroup typeGroup) -> expandedTypeIrisOf(typeGroup).size())
                .thenComparingInt(TypeGroup::configurationOrder));
    }

    private boolean isStrictlyNarrower(TypeGroup narrow, TypeGroup wide) {
        Set<String> narrowTypeIris = expandedTypeIrisOf(narrow), wideTypeIris = expandedTypeIrisOf(wide);
        return wideTypeIris.containsAll(narrowTypeIris) && wideTypeIris.size() > narrowTypeIris.size();
    }
}
