package fr.cnrs.lacito.fieldarchive.services.matching.profile;

import java.util.ArrayList;
import fr.cnrs.lacito.fieldarchive.dtos.matching.EntityNodeDto;
import fr.cnrs.lacito.fieldarchive.services.matching.EntityNode;
import fr.cnrs.lacito.fieldarchive.services.matching.config.MatchingConcept;
import fr.cnrs.lacito.fieldarchive.services.matching.scoring.ComparableValue;
import org.eclipse.rdf4j.model.Value;

import java.util.*;

/** An entity as seen in one data source: its types, label and values, read from that graph only. */
public final class EntityProfile {

    private final EntityNode node;
    private final Set<String> typeIris = new LinkedHashSet<>();
    private final Map<String, List<Value>> valuesByPredicate = new LinkedHashMap<>();
    private String name;
    /** Resolved values per concept, filled lazily by {@link ValueResolver}. */
    final Map<MatchingConcept, List<ComparableValue>> comparableValuesByConcept = new IdentityHashMap<>();

    public EntityProfile(EntityNode node) {
        this.node = node;
    }

    public EntityNode node() {
        return node;
    }

    public String iri() {
        return node.iri();
    }

    public Set<String> typeIris() {
        return typeIris;
    }

    public boolean isUntyped() {
        return typeIris.isEmpty();
    }

    public String name() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public void addValue(String predicateIri, Value value) {
        List<Value> valuesOfPredicate = valuesByPredicate.computeIfAbsent(predicateIri, absentPredicateIri -> new ArrayList<>());
        if (!valuesOfPredicate.contains(value)) valuesOfPredicate.add(value);
    }

    public List<Value> valuesOf(String predicateIri) {
        return valuesByPredicate.getOrDefault(predicateIri, List.of());
    }

    /** The values of every predicate of the concept, in configuration order, without duplicates. */
    public List<Value> valuesOf(MatchingConcept concept) {
        List<Value> values = new ArrayList<>();
        for (String predicateIri : concept.predicateIris()) {
            for (Value value : valuesOf(predicateIri)) if (!values.contains(value)) values.add(value);
        }
        return values;
    }

    public boolean hasAnyValue() {
        return !valuesByPredicate.isEmpty();
    }

    /** A snapshot of this entity for a link record: data source, IRI, name and types. */
    public EntityNodeDto toNodeSnapshot() {
        EntityNodeDto nodeSnapshot = new EntityNodeDto(node.dataSourceShortName(), iri());
        nodeSnapshot.displayName = name;
        nodeSnapshot.typeIris = new ArrayList<>(typeIris);
        return nodeSnapshot;
    }

    /** Label if known, else the IRI. */
    public String nameOrIri() {
        return name != null ? name : node.iri();
    }
}
